package com.activetrainer.trainer

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import com.activetrainer.game.GameKind
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.tr
import java.time.YearMonth
import java.time.format.DateTimeParseException

/** Storage abstraction for personal-trainer profiles, goals, and workout history. */
interface TrainerPersistence {
    fun loadAllProfiles(): List<UserProfile>
    fun upsertProfile(profile: UserProfile): Boolean
    fun deleteProfile(profileId: String): Boolean
    fun loadSessions(profileId: String): List<WorkoutSessionRecord>
    fun insertSession(record: WorkoutSessionRecord): Boolean
    fun updateSessionFeedback(
        sessionId: String,
        rpe: SessionRpe,
        painAreas: Set<PhysicalLimitation>,
        adaptationNoteEn: String,
        adaptationNoteFa: String,
    ): Boolean
    fun updateSessionPain(sessionId: String, before: Int?, after: Int?): Boolean
    fun loadActiveProfileId(): String?
    fun saveActiveProfileId(profileId: String?): Boolean

    /** How often each family of moves was explained in full to a person; the guest's [profileId] is empty. */
    fun loadExplained(profileId: String): Map<String, Int>
    fun saveExplained(profileId: String, family: String, times: Int): Boolean
}

/** Fast, isolated in-memory persistence for unit tests. */
class InMemoryTrainerPersistence : TrainerPersistence {
    private val profiles = LinkedHashMap<String, UserProfile>()
    private val sessions = ArrayList<WorkoutSessionRecord>()
    private var activeId: String? = null
    private val explained = HashMap<String, MutableMap<String, Int>>()

    override fun loadExplained(profileId: String): Map<String, Int> = explained[profileId].orEmpty().toMap()

    override fun saveExplained(profileId: String, family: String, times: Int): Boolean {
        explained.getOrPut(profileId) { HashMap() }[family] = times
        return true
    }

    override fun updateSessionPain(sessionId: String, before: Int?, after: Int?): Boolean {
        val idx = sessions.indexOfFirst { it.id == sessionId }
        if (idx < 0) return false
        sessions[idx] = sessions[idx].copy(painBefore = before, painAfter = after)
        return true
    }

    override fun loadAllProfiles(): List<UserProfile> =
        profiles.values.sortedByDescending { it.lastActiveAtMs }

    override fun upsertProfile(profile: UserProfile): Boolean {
        profiles[profile.id] = profile
        return true
    }

    override fun deleteProfile(profileId: String): Boolean {
        profiles.remove(profileId)
        sessions.removeAll { it.profileId == profileId }
        explained.remove(profileId)
        if (activeId == profileId) activeId = null
        return true
    }

    override fun loadSessions(profileId: String): List<WorkoutSessionRecord> =
        sessions.filter { it.profileId == profileId }.sortedByDescending { it.completedAtMs }

    override fun insertSession(record: WorkoutSessionRecord): Boolean {
        sessions.removeAll { it.id == record.id }
        sessions.add(record)
        return true
    }

    override fun updateSessionFeedback(
        sessionId: String,
        rpe: SessionRpe,
        painAreas: Set<PhysicalLimitation>,
        adaptationNoteEn: String,
        adaptationNoteFa: String,
    ): Boolean {
        val idx = sessions.indexOfFirst { it.id == sessionId }
        if (idx < 0) return false
        sessions[idx] = sessions[idx].copy(
            rpe = rpe,
            painAreas = painAreas,
            adaptationNoteEn = adaptationNoteEn,
            adaptationNoteFa = adaptationNoteFa,
        )
        return true
    }

    override fun loadActiveProfileId(): String? = activeId

    override fun saveActiveProfileId(profileId: String?): Boolean {
        activeId = profileId
        return true
    }
}

/** Pure-Kotlin CSV codec for enum sets stored in SQLite columns (avoids Android org.json stubs in JVM tests). */
internal object EnumSetCodec {
    fun <E : Enum<E>> encode(values: Set<E>): String = values.joinToString(",") { it.name }

    inline fun <reified E : Enum<E>> decode(
        raw: String?,
        onUnknown: (String) -> Unit = {},
    ): Set<E> {
        if (raw.isNullOrBlank()) return emptySet()
        val out = LinkedHashSet<E>()
        for (token in raw.split(',')) {
            val trimmed = token.trim()
            if (trimmed.isEmpty()) continue
            val match = enumValues<E>().firstOrNull { it.name == trimmed }
            if (match != null) out += match else onUnknown(trimmed)
        }
        return out
    }
}

/** The settings a person chose, as `key=value` lines in one column. */
internal object StyleCodec {
    fun encode(style: Map<String, String>): String? =
        style.entries.joinToString("\n") { "${it.key}=${it.value}" }.ifEmpty { null }

    fun decode(raw: String?): Map<String, String> = raw.orEmpty().lines().filter { '=' in it }
        .associate { it.substringBefore('=') to it.substringAfter('=') }
}

/** The changes to the database since its first version, each applied once, in place. */
internal object TrainerSchema {
    fun upgrade(from: Int, to: Int, execute: (String) -> Unit) {
        for (version in from + 1..to) steps.getValue(version).forEach(execute)
    }

    private val steps = mapOf(
        2 to listOf(
            "ALTER TABLE sessions ADD COLUMN pain_before INTEGER",
            "ALTER TABLE sessions ADD COLUMN pain_after INTEGER",
            "ALTER TABLE sessions ADD COLUMN game_kind TEXT",
            "CREATE TABLE coach_explained (profile_id TEXT NOT NULL, family TEXT NOT NULL, times INTEGER NOT NULL, PRIMARY KEY (profile_id, family))",
        ),
        3 to listOf(
            "ALTER TABLE profiles ADD COLUMN photo TEXT",
            "ALTER TABLE profiles ADD COLUMN style TEXT",
            "ALTER TABLE profiles ADD COLUMN heart_surgery TEXT",
            "ALTER TABLE profiles ADD COLUMN doctor_approved INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE profiles ADD COLUMN heart_level INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE profiles ADD COLUMN emergency_phone TEXT",
        ),
        4 to listOf(
            "ALTER TABLE profiles ADD COLUMN workout_preferences TEXT",
            "ALTER TABLE exercise_logs ADD COLUMN load_kg REAL",
            "ALTER TABLE exercise_logs ADD COLUMN reference_muscles TEXT",
        ),
    )
}

/** Durable on-device SQLite persistence for profiles, goals, and per-set workout history. */
class SqliteTrainerPersistence(
    context: Context,
    private val notices: NoticeCenter,
    dbName: String = DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DB_VERSION), TrainerPersistence {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE profiles (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                avatar_color INTEGER NOT NULL,
                birth_year INTEGER,
                sex TEXT NOT NULL,
                height_cm INTEGER,
                weight_kg REAL,
                fitness_level TEXT NOT NULL,
                limitations TEXT NOT NULL,
                preferred_minutes INTEGER NOT NULL,
                days_per_week INTEGER NOT NULL,
                baseline_done INTEGER NOT NULL,
                created_at_ms INTEGER NOT NULL,
                last_active_at_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE goals (
                id TEXT PRIMARY KEY,
                profile_id TEXT NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
                track TEXT NOT NULL,
                target_value INTEGER NOT NULL,
                current_ladder_step INTEGER NOT NULL,
                current_capacity INTEGER NOT NULL,
                best_achieved INTEGER NOT NULL,
                best_standard_achieved INTEGER NOT NULL,
                baseline_completed INTEGER NOT NULL,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_goals_profile ON goals(profile_id)")
        db.execSQL(
            """
            CREATE TABLE sessions (
                id TEXT PRIMARY KEY,
                profile_id TEXT NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
                started_at_ms INTEGER NOT NULL,
                completed_at_ms INTEGER NOT NULL,
                session_title TEXT NOT NULL,
                mode TEXT NOT NULL,
                total_reps INTEGER NOT NULL,
                good_form_percent INTEGER,
                duration_ms INTEGER NOT NULL,
                rpe TEXT,
                pain_areas TEXT NOT NULL,
                adaptation_note_en TEXT NOT NULL,
                adaptation_note_fa TEXT NOT NULL,
                provenance_source TEXT NOT NULL,
                provenance_engine TEXT NOT NULL,
                provenance_generated_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_sessions_profile_date ON sessions(profile_id, completed_at_ms DESC)")
        db.execSQL(
            """
            CREATE TABLE exercise_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                exercise_id TEXT NOT NULL,
                goal_track TEXT,
                ladder_step INTEGER,
                set_index INTEGER NOT NULL,
                target_reps INTEGER NOT NULL,
                completed_reps INTEGER NOT NULL,
                target_hold_seconds INTEGER NOT NULL,
                completed_hold_seconds INTEGER NOT NULL,
                good_form_reps INTEGER NOT NULL,
                judged_reps INTEGER NOT NULL,
                duration_ms INTEGER NOT NULL,
                stopped_early INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_exercise_logs_session ON exercise_logs(session_id)")
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)")
        TrainerSchema.upgrade(1, DB_VERSION, db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        TrainerSchema.upgrade(oldVersion, newVersion, db::execSQL)

    override fun loadExplained(profileId: String): Map<String, Int> = try {
        readableDatabase.query("coach_explained", arrayOf("family", "times"), "profile_id = ?", arrayOf(profileId), null, null, null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) }
        }
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not read which moves you already know, so the coach explains them again.",
                "خواندن اینکه کدام حرکت‌ها را بلدی ممکن نشد؛ مربی دوباره توضیح می‌دهد."),
            area = "trainer-db",
            detail = "loadExplained failed",
            throwable = e,
        )
        emptyMap()
    }

    override fun saveExplained(profileId: String, family: String, times: Int): Boolean = try {
        val cv = ContentValues().apply {
            put("profile_id", profileId)
            put("family", family)
            put("times", times)
        }
        writableDatabase.insertWithOnConflict("coach_explained", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        true
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not remember that this move was explained.", "ثبت توضیح این حرکت ممکن نشد."),
            area = "trainer-db",
            detail = "saveExplained failed",
            throwable = e,
            context = mapOf("family" to family),
        )
        false
    }

    override fun updateSessionPain(sessionId: String, before: Int?, after: Int?): Boolean = try {
        val cv = ContentValues().apply {
            put("pain_before", before)
            put("pain_after", after)
        }
        writableDatabase.update("sessions", cv, "id = ?", arrayOf(sessionId)) > 0
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not save your pain score.", "ذخیره امتیاز درد ممکن نشد."),
            area = "trainer-db",
            detail = "updateSessionPain failed",
            throwable = e,
            context = mapOf("sessionId" to sessionId),
        )
        false
    }

    private fun invalidWorkout(user: UserProfile, e: Exception): UserProfile {
        notices.fallback("invalid-workout", tr("Unreadable workout. Using the regular coach. Review My week.",
            "برنامه خوانده نشد. مربی معمولی فعال است. هفتهٔ من را بررسی کن."),
            "trainer-db", "read weekly plan", e.javaClass.simpleName, "regular coach")
        return user.copy(workoutPreferences = emptyMap())
    }

    override fun loadAllProfiles(): List<UserProfile> = try {
        val db = readableDatabase
        val goalsByProfile = LinkedHashMap<String, MutableList<PersonalGoal>>()
        db.query("goals", null, null, null, null, null, "created_at_ms ASC").use { c ->
            while (c.moveToNext()) {
                val trackName = c.getString(c.getColumnIndexOrThrow("track"))
                val track = GoalTrack.entries.firstOrNull { it.name == trackName }
                if (track == null) {
                    notices.fallback(
                        key = "trainer-goal-$trackName",
                        userMessage = tr(
                            "A saved goal ($trackName) was unrecognized and skipped.",
                            "یک هدف ذخیره‌شده ($trackName) قابل شناسایی نبود و نادیده گرفته شد.",
                        ),
                        area = "trainer-db",
                        attempted = "load goal track",
                        reason = "unknown enum $trackName",
                        fallback = "skip goal row",
                    )
                    continue
                }
                val profileId = c.getString(c.getColumnIndexOrThrow("profile_id"))
                goalsByProfile.getOrPut(profileId) { ArrayList() } += PersonalGoal(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    track = track,
                    targetValue = c.getInt(c.getColumnIndexOrThrow("target_value")),
                    currentLadderStep = c.getInt(c.getColumnIndexOrThrow("current_ladder_step")),
                    currentCapacity = c.getInt(c.getColumnIndexOrThrow("current_capacity")),
                    bestAchieved = c.getInt(c.getColumnIndexOrThrow("best_achieved")),
                    bestStandardAchieved = c.getInt(c.getColumnIndexOrThrow("best_standard_achieved")),
                    baselineCompleted = c.getInt(c.getColumnIndexOrThrow("baseline_completed")) != 0,
                    createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
                    updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms")),
                )
            }
        }
        val list = ArrayList<UserProfile>()
        db.query("profiles", null, null, null, null, null, "last_active_at_ms DESC").use { c ->
            while (c.moveToNext()) {
                val id = c.getString(c.getColumnIndexOrThrow("id"))
                val sexRaw = c.getString(c.getColumnIndexOrThrow("sex"))
                val levelRaw = c.getString(c.getColumnIndexOrThrow("fitness_level"))
                val limRaw = c.getString(c.getColumnIndexOrThrow("limitations"))
                val sex = BiologicalSex.entries.firstOrNull { it.name == sexRaw } ?: BiologicalSex.UNSPECIFIED
                val level = FitnessLevel.entries.firstOrNull { it.name == levelRaw } ?: FitnessLevel.BEGINNER
                val limitations = EnumSetCodec.decode<PhysicalLimitation>(limRaw) { unknown ->
                    notices.fallback(
                        key = "trainer-lim-$unknown",
                        userMessage = tr(
                            "An unrecognized limitation ($unknown) was skipped.",
                            "یک محدودیت ناشناخته ($unknown) نادیده گرفته شد.",
                        ),
                        area = "trainer-db",
                        attempted = "decode limitations",
                        reason = "unknown enum $unknown",
                        fallback = "ignore unknown token",
                    )
                }
                val birthIdx = c.getColumnIndexOrThrow("birth_year")
                val heightIdx = c.getColumnIndexOrThrow("height_cm")
                val weightIdx = c.getColumnIndexOrThrow("weight_kg")
                val surgeryRaw = c.getString(c.getColumnIndexOrThrow("heart_surgery"))
                val surgery = surgeryRaw?.let { raw ->
                    try {
                        YearMonth.parse(raw)
                    } catch (e: DateTimeParseException) {
                        notices.fallback(
                            key = "trainer-heart-surgery",
                            userMessage = tr(
                                "The saved month of a heart surgery was unreadable. Please enter it again in the profile.",
                                "ماه عمل قلب خوانا نبود. لطفاً دوباره در پروفایل واردش کنید.",
                            ),
                            area = "trainer-db",
                            attempted = "parse heart_surgery",
                            reason = e.message ?: "not a month",
                            fallback = "treat the surgery as recent",
                        )
                        null
                    }
                }
                val goals = goalsByProfile[id].orEmpty().ifEmpty { listOf(PersonalGoal(track = GoalTrack.GENERAL_FITNESS)) }
                val loaded = UserProfile(
                    id = id,
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    avatarColor = c.getInt(c.getColumnIndexOrThrow("avatar_color")),
                    birthYear = if (c.isNull(birthIdx)) null else c.getInt(birthIdx),
                    sex = sex,
                    heightCm = if (c.isNull(heightIdx)) null else c.getInt(heightIdx),
                    weightKg = if (c.isNull(weightIdx)) null else c.getFloat(weightIdx),
                    fitnessLevel = level,
                    limitations = limitations,
                    goals = goals,
                    preferredMinutes = c.getInt(c.getColumnIndexOrThrow("preferred_minutes")),
                    daysPerWeek = c.getInt(c.getColumnIndexOrThrow("days_per_week")),
                    baselineDone = c.getInt(c.getColumnIndexOrThrow("baseline_done")) != 0,
                    createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
                    lastActiveAtMs = c.getLong(c.getColumnIndexOrThrow("last_active_at_ms")),
                    photo = c.getString(c.getColumnIndexOrThrow("photo")),
                    workoutPreferences = StyleCodec.decode(c.getString(c.getColumnIndexOrThrow("workout_preferences"))),
                    style = StyleCodec.decode(c.getString(c.getColumnIndexOrThrow("style"))),
                    heartSurgery = surgery,
                    doctorApproved = c.getInt(c.getColumnIndexOrThrow("doctor_approved")) != 0,
                    heartLevel = c.getInt(c.getColumnIndexOrThrow("heart_level")),
                    emergencyPhone = c.getString(c.getColumnIndexOrThrow("emergency_phone")),
                )
                list += try {
                    WorkoutChoices.of(loaded)
                    loaded
                } catch (e: IllegalArgumentException) {
                    invalidWorkout(loaded, e)
                } catch (e: NoSuchElementException) {
                    invalidWorkout(loaded, e)
                }
            }
        }
        notices.clear(KEY_DB_ERROR)
        list
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not read saved profiles from storage.", "خواندن پروفایل‌های ذخیره‌شده ممکن نشد."),
            area = "trainer-db",
            detail = "loadAllProfiles failed",
            throwable = e,
        )
        emptyList()
    }

    override fun upsertProfile(profile: UserProfile): Boolean = try {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("id", profile.id)
                put("name", profile.name.trim())
                put("avatar_color", profile.avatarColor)
                if (profile.birthYear != null) put("birth_year", profile.birthYear) else putNull("birth_year")
                put("sex", profile.sex.name)
                if (profile.heightCm != null) put("height_cm", profile.heightCm) else putNull("height_cm")
                if (profile.weightKg != null) put("weight_kg", profile.weightKg) else putNull("weight_kg")
                put("fitness_level", profile.fitnessLevel.name)
                put("limitations", EnumSetCodec.encode(profile.limitations))
                put("preferred_minutes", profile.preferredMinutes)
                put("days_per_week", profile.daysPerWeek)
                put("baseline_done", if (profile.baselineDone) 1 else 0)
                put("created_at_ms", profile.createdAtMs)
                put("last_active_at_ms", profile.lastActiveAtMs)
                put("photo", profile.photo)
                put("workout_preferences", StyleCodec.encode(profile.workoutPreferences))
                put("style", StyleCodec.encode(profile.style))
                put("heart_surgery", profile.heartSurgery?.toString())
                put("doctor_approved", if (profile.doctorApproved) 1 else 0)
                put("heart_level", profile.heartLevel)
                put("emergency_phone", profile.emergencyPhone)
            }
            val updated = db.update("profiles", values, "id = ?", arrayOf(profile.id))
            if (updated == 0) {
                db.insertOrThrow("profiles", null, values)
            }
            db.delete("goals", "profile_id = ?", arrayOf(profile.id))
            for (g in profile.goals) {
                val gv = ContentValues().apply {
                    put("id", g.id)
                    put("profile_id", profile.id)
                    put("track", g.track.name)
                    put("target_value", g.targetValue)
                    put("current_ladder_step", g.currentLadderStep)
                    put("current_capacity", g.currentCapacity)
                    put("best_achieved", g.bestAchieved)
                    put("best_standard_achieved", g.bestStandardAchieved)
                    put("baseline_completed", if (g.baselineCompleted) 1 else 0)
                    put("created_at_ms", g.createdAtMs)
                    put("updated_at_ms", g.updatedAtMs)
                }
                db.insertWithOnConflict("goals", null, gv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notices.clear(KEY_DB_ERROR)
        true
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not save profile changes.", "ذخیره تغییرات پروفایل ممکن نشد."),
            area = "trainer-db",
            detail = "upsertProfile failed",
            throwable = e,
            context = mapOf("profileId" to profile.id),
        )
        false
    }

    override fun deleteProfile(profileId: String): Boolean = try {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("profiles", "id = ?", arrayOf(profileId))
            db.delete("coach_explained", "profile_id = ?", arrayOf(profileId))
            if (loadActiveProfileIdInternal(db) == profileId) {
                db.delete("meta", "key = ?", arrayOf(META_ACTIVE_PROFILE))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notices.clear(KEY_DB_ERROR)
        true
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not delete profile.", "حذف پروفایل ممکن نشد."),
            area = "trainer-db",
            detail = "deleteProfile failed",
            throwable = e,
            context = mapOf("profileId" to profileId),
        )
        false
    }

    override fun loadSessions(profileId: String): List<WorkoutSessionRecord> = try {
        val db = readableDatabase
        val logsBySession = LinkedHashMap<String, MutableList<ExerciseLogEntry>>()
        db.rawQuery(
            """
            SELECT e.* FROM exercise_logs e
            INNER JOIN sessions s ON s.id = e.session_id
            WHERE s.profile_id = ?
            ORDER BY e.id ASC
            """.trimIndent(),
            arrayOf(profileId),
        ).use { c ->
            while (c.moveToNext()) {
                val sid = c.getString(c.getColumnIndexOrThrow("session_id"))
                val trackIdx = c.getColumnIndexOrThrow("goal_track")
                val stepIdx = c.getColumnIndexOrThrow("ladder_step")
                val track = if (c.isNull(trackIdx)) null else GoalTrack.entries.firstOrNull { it.name == c.getString(trackIdx) }
                logsBySession.getOrPut(sid) { ArrayList() } += ExerciseLogEntry(
                    exerciseId = c.getString(c.getColumnIndexOrThrow("exercise_id")),
                    goalTrack = track,
                    ladderStep = if (c.isNull(stepIdx)) null else c.getInt(stepIdx),
                    setIndex = c.getInt(c.getColumnIndexOrThrow("set_index")),
                    targetReps = c.getInt(c.getColumnIndexOrThrow("target_reps")),
                    completedReps = c.getInt(c.getColumnIndexOrThrow("completed_reps")),
                    targetHoldSeconds = c.getInt(c.getColumnIndexOrThrow("target_hold_seconds")),
                    completedHoldSeconds = c.getInt(c.getColumnIndexOrThrow("completed_hold_seconds")),
                    goodFormReps = c.getInt(c.getColumnIndexOrThrow("good_form_reps")),
                    judgedReps = c.getInt(c.getColumnIndexOrThrow("judged_reps")),
                    durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms")),
                    loadKg = c.getColumnIndexOrThrow("load_kg").let { if (c.isNull(it)) null else c.getFloat(it) },
                    referenceMuscles = c.getString(c.getColumnIndexOrThrow("reference_muscles")),
                    stoppedEarly = c.getInt(c.getColumnIndexOrThrow("stopped_early")) != 0,
                )
            }
        }
        val out = ArrayList<WorkoutSessionRecord>()
        db.query("sessions", null, "profile_id = ?", arrayOf(profileId), null, null, "completed_at_ms DESC").use { c ->
            while (c.moveToNext()) {
                val id = c.getString(c.getColumnIndexOrThrow("id"))
                val modeRaw = c.getString(c.getColumnIndexOrThrow("mode"))
                val rpeIdx = c.getColumnIndexOrThrow("rpe")
                val formIdx = c.getColumnIndexOrThrow("good_form_percent")
                val srcRaw = c.getString(c.getColumnIndexOrThrow("provenance_source"))
                out += WorkoutSessionRecord(
                    id = id,
                    profileId = profileId,
                    startedAtMs = c.getLong(c.getColumnIndexOrThrow("started_at_ms")),
                    completedAtMs = c.getLong(c.getColumnIndexOrThrow("completed_at_ms")),
                    sessionTitle = c.getString(c.getColumnIndexOrThrow("session_title")),
                    mode = TrainerSessionMode.entries.firstOrNull { it.name == modeRaw } ?: TrainerSessionMode.DAILY_PLAN,
                    totalReps = c.getInt(c.getColumnIndexOrThrow("total_reps")),
                    goodFormPercent = if (c.isNull(formIdx)) null else c.getInt(formIdx),
                    durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms")),
                    rpe = if (c.isNull(rpeIdx)) null else SessionRpe.entries.firstOrNull { it.name == c.getString(rpeIdx) },
                    painAreas = EnumSetCodec.decode(c.getString(c.getColumnIndexOrThrow("pain_areas"))),
                    adaptationNoteEn = c.getString(c.getColumnIndexOrThrow("adaptation_note_en")),
                    adaptationNoteFa = c.getString(c.getColumnIndexOrThrow("adaptation_note_fa")),
                    provenance = PlanProvenance(
                        source = PlanSource.entries.firstOrNull { it.name == srcRaw } ?: PlanSource.OFFLINE_COACH,
                        engineId = c.getString(c.getColumnIndexOrThrow("provenance_engine")),
                        generatedAtMs = c.getLong(c.getColumnIndexOrThrow("provenance_generated_ms")),
                    ),
                    exercises = logsBySession[id].orEmpty(),
                    painBefore = c.getColumnIndexOrThrow("pain_before").let { if (c.isNull(it)) null else c.getInt(it) },
                    painAfter = c.getColumnIndexOrThrow("pain_after").let { if (c.isNull(it)) null else c.getInt(it) },
                    gameKind = c.getString(c.getColumnIndexOrThrow("game_kind"))?.let { kind -> GameKind.entries.firstOrNull { it.name == kind } },
                )
            }
        }
        out
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not load workout history.", "بارگذاری تاریخچه تمرین‌ها ممکن نشد."),
            area = "trainer-db",
            detail = "loadSessions failed",
            throwable = e,
            context = mapOf("profileId" to profileId),
        )
        emptyList()
    }

    override fun insertSession(record: WorkoutSessionRecord): Boolean = try {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val sv = ContentValues().apply {
                put("id", record.id)
                put("profile_id", record.profileId)
                put("started_at_ms", record.startedAtMs)
                put("completed_at_ms", record.completedAtMs)
                put("session_title", record.sessionTitle)
                put("mode", record.mode.name)
                put("total_reps", record.totalReps)
                if (record.goodFormPercent != null) put("good_form_percent", record.goodFormPercent) else putNull("good_form_percent")
                put("duration_ms", record.durationMs)
                if (record.rpe != null) put("rpe", record.rpe.name) else putNull("rpe")
                put("pain_areas", EnumSetCodec.encode(record.painAreas))
                put("adaptation_note_en", record.adaptationNoteEn)
                put("adaptation_note_fa", record.adaptationNoteFa)
                put("provenance_source", record.provenance.source.name)
                put("provenance_engine", record.provenance.engineId)
                put("provenance_generated_ms", record.provenance.generatedAtMs)
                put("pain_before", record.painBefore)
                put("pain_after", record.painAfter)
                put("game_kind", record.gameKind?.name)
            }
            val updated = db.update("sessions", sv, "id = ?", arrayOf(record.id))
            if (updated == 0) {
                db.insertOrThrow("sessions", null, sv)
            }
            db.delete("exercise_logs", "session_id = ?", arrayOf(record.id))
            for (ex in record.exercises) {
                val ev = ContentValues().apply {
                    put("session_id", record.id)
                    put("exercise_id", ex.exerciseId)
                    if (ex.goalTrack != null) put("goal_track", ex.goalTrack.name) else putNull("goal_track")
                    if (ex.ladderStep != null) put("ladder_step", ex.ladderStep) else putNull("ladder_step")
                    put("set_index", ex.setIndex)
                    put("target_reps", ex.targetReps)
                    put("completed_reps", ex.completedReps)
                    put("target_hold_seconds", ex.targetHoldSeconds)
                    put("completed_hold_seconds", ex.completedHoldSeconds)
                    put("good_form_reps", ex.goodFormReps)
                    put("judged_reps", ex.judgedReps)
                    put("duration_ms", ex.durationMs)
                    put("load_kg", ex.loadKg)
                    put("reference_muscles", ex.referenceMuscles)
                    put("stopped_early", if (ex.stoppedEarly) 1 else 0)
                }
                db.insertOrThrow("exercise_logs", null, ev)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notices.clear(KEY_DB_ERROR)
        true
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not save workout history.", "ذخیره سابقه تمرین ممکن نشد."),
            area = "trainer-db",
            detail = "insertSession failed",
            throwable = e,
            context = mapOf("sessionId" to record.id, "profileId" to record.profileId),
        )
        false
    }

    override fun updateSessionFeedback(
        sessionId: String,
        rpe: SessionRpe,
        painAreas: Set<PhysicalLimitation>,
        adaptationNoteEn: String,
        adaptationNoteFa: String,
    ): Boolean = try {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("rpe", rpe.name)
            put("pain_areas", EnumSetCodec.encode(painAreas))
            put("adaptation_note_en", adaptationNoteEn)
            put("adaptation_note_fa", adaptationNoteFa)
        }
        val rows = db.update("sessions", values, "id = ?", arrayOf(sessionId))
        rows > 0
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not save session feedback.", "ذخیره بازخورد تمرین ممکن نشد."),
            area = "trainer-db",
            detail = "updateSessionFeedback failed",
            throwable = e,
            context = mapOf("sessionId" to sessionId),
        )
        false
    }

    override fun loadActiveProfileId(): String? = try {
        loadActiveProfileIdInternal(readableDatabase)
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not read active profile selection.", "خواندن پروفایل فعال ممکن نشد."),
            area = "trainer-db",
            detail = "loadActiveProfileId failed",
            throwable = e,
        )
        null
    }

    private fun loadActiveProfileIdInternal(db: SQLiteDatabase): String? =
        db.query("meta", arrayOf("value"), "key = ?", arrayOf(META_ACTIVE_PROFILE), null, null, null).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    override fun saveActiveProfileId(profileId: String?): Boolean = try {
        val db = writableDatabase
        if (profileId == null) {
            db.delete("meta", "key = ?", arrayOf(META_ACTIVE_PROFILE))
        } else {
            val cv = ContentValues().apply {
                put("key", META_ACTIVE_PROFILE)
                put("value", profileId)
            }
            db.insertWithOnConflict("meta", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
        true
    } catch (e: SQLiteException) {
        notices.error(
            key = KEY_DB_ERROR,
            userMessage = tr("Could not save selected profile.", "ذخیره پروفایل انتخاب‌شده ممکن نشد."),
            area = "trainer-db",
            detail = "saveActiveProfileId failed",
            throwable = e,
        )
        false
    }

    companion object {
        const val DB_NAME = "active_trainer_profiles.db"
        const val DB_VERSION = 4
        private const val META_ACTIVE_PROFILE = "active_profile_id"
        private const val KEY_DB_ERROR = "trainer-db"
    }
}
