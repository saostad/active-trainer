package com.activetrainer.trainer

import com.activetrainer.game.motion.CircuitCount
import com.activetrainer.game.motion.CircuitMove
import com.activetrainer.i18n.tr

/** High-level role of an exercise inside a structured workout. */
enum class ExerciseRole { WARM_UP, PRIMARY_STRENGTH, CARDIO, CORE, MOBILITY, COOL_DOWN }

/** Muscle/system group tracked across recent sessions to avoid overloading the same area on back-to-back days. */
enum class RecoveryGroup { UPPER_PUSH, LOWER_BODY, CORE, CARDIO, MOBILITY }

/** Canonical metadata wrapper over executable [CircuitMove] definitions for safe personalized planning. */
internal data class CatalogExercise(
    val id: String,
    val move: CircuitMove,
    val role: ExerciseRole,
    val recoveryGroup: RecoveryGroup,
    /** 1 = very gentle / beginner-accessible, 5 = demanding. */
    val difficulty: Int,
    val isFloor: Boolean,
    val isJumping: Boolean,
    /** Strict contraindications: never assign when the user has any of these limitations. */
    val contraindications: Set<PhysicalLimitation> = emptySet(),
    /** Soft cautions: allowed at reduced volume if needed, with a gentle coaching note. */
    val cautions: Set<PhysicalLimitation> = emptySet(),
    /** Explicit safe fallback exercise ID if filtered out by limitations. */
    val safeSubstituteId: String? = null,
    /** Progression ladder membership, when this move belongs to a numeric goal track. */
    val ladderTrack: GoalTrack? = null,
    val ladderTier: Int? = null,
    /** Clean per-set reps (or hold seconds) required to graduate to the next ladder tier. */
    val graduationThreshold: Int = 12,
    val defaultReps: Int = 8,
    val defaultHoldSeconds: Int = 25,
) {
    val title: String get() = move.title
    val isHold: Boolean get() = move.count == CircuitCount.HOLD
    val isRepBased: Boolean get() = move.count == CircuitCount.REPS

    fun isSafeFor(limitations: Set<PhysicalLimitation>): Boolean = blockingLimitations(limitations).isEmpty()

    fun blockingLimitations(limitations: Set<PhysicalLimitation>): Set<PhysicalLimitation> {
        val out = LinkedHashSet<PhysicalLimitation>()
        if (isFloor && PhysicalLimitation.NO_FLOOR in limitations) out += PhysicalLimitation.NO_FLOOR
        if (isJumping && PhysicalLimitation.NO_JUMPING in limitations) out += PhysicalLimitation.NO_JUMPING
        for (c in contraindications) if (c in limitations) out += c
        if (PhysicalLimitation.HEART in limitations && id !in ExerciseCatalog.heartSafe) out += PhysicalLimitation.HEART
        if (PhysicalLimitation.HIGH_BLOOD_PRESSURE in limitations && id in ExerciseCatalog.straining) out += PhysicalLimitation.HIGH_BLOOD_PRESSURE
        if (PhysicalLimitation.POOR_BALANCE in limitations && id in ExerciseCatalog.onOneLeg) out += PhysicalLimitation.POOR_BALANCE
        return out
    }
}

/** One safety substitution performed while composing a user's workout, surfaced transparently to the user. */
data class SafetySubstitution(
    val originalId: String,
    val originalTitle: String,
    val replacementId: String,
    val replacementTitle: String,
    val reasons: Set<PhysicalLimitation>,
) {
    val summary: String
        get() {
            val why = reasons.joinToString(tr(", ", "، ")) { it.shortLabel }
            return tr(
                "$originalTitle → $replacementTitle ($why)",
                "$originalTitle ← $replacementTitle ($why)",
            )
        }
}

/**
 * Unified exercise catalog and progression ladders used by the Personal Trainer planner,
 * baseline assessment, and rep-target session engine.
 */
internal object ExerciseCatalog {
    /** Standing, unhurried moves without a long hold: all that a heart patient is ever given. */
    val heartSafe = setOf(
        "march", "side_steps", "arms_open", "open_arms", "hamstring_curls", "half_squat", "cross_reach", "knees_to_hands", "wall_push_up",
    )

    /** Long hard holds, a hanging head and burpees drive the blood pressure up. */
    val straining = setOf("knee_plank", "core_plank", "plank_toe_in_out", "slow_burpee", "push_up", "jumping_jack", "forward_fold")

    /** Moves that stay on one leg for a while, or are quick on the feet. */
    val onOneLeg = setOf(
        "hamstring_curls", "knees_to_hands", "standing_knee_to_elbow", "cross_knee_to_elbow", "squat_knee_to_elbow", "squat_calf_raise",
        "jumping_jack", "slow_burpee",
    )

    val all: List<CatalogExercise> = listOf(
        // ---- Push-Up Progression Ladder (4 tiers) ----
        CatalogExercise(
            id = "wall_push_up",
            move = CircuitMove.WALL_PUSH_UP,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.UPPER_PUSH,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            contraindications = emptySet(),
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN, PhysicalLimitation.WRIST_PAIN),
            safeSubstituteId = "arms_open",
            ladderTrack = GoalTrack.PUSH_UPS,
            ladderTier = 0,
            graduationThreshold = 15,
            defaultReps = 6,
        ),
        CatalogExercise(
            id = "incline_push_up",
            move = CircuitMove.INCLINE_PUSH_UP,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.UPPER_PUSH,
            difficulty = 2,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.WRIST_PAIN),
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN),
            safeSubstituteId = "wall_push_up",
            ladderTrack = GoalTrack.PUSH_UPS,
            ladderTier = 1,
            graduationThreshold = 12,
            defaultReps = 5,
        ),
        CatalogExercise(
            id = "knee_push_up",
            move = CircuitMove.KNEE_PUSH_UP,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.UPPER_PUSH,
            difficulty = 3,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.WRIST_PAIN, PhysicalLimitation.KNEE_PAIN, PhysicalLimitation.NO_FLOOR),
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN, PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "incline_push_up",
            ladderTrack = GoalTrack.PUSH_UPS,
            ladderTier = 2,
            graduationThreshold = 12,
            defaultReps = 5,
        ),
        CatalogExercise(
            id = "push_up",
            move = CircuitMove.PUSH_UP,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.UPPER_PUSH,
            difficulty = 4,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.WRIST_PAIN, PhysicalLimitation.NO_FLOOR),
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN, PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "incline_push_up",
            ladderTrack = GoalTrack.PUSH_UPS,
            ladderTier = 3,
            graduationThreshold = 100,
            defaultReps = 3,
        ),

        // ---- Squat Progression Ladder (4 tiers) ----
        CatalogExercise(
            id = "half_squat",
            move = CircuitMove.HALF_SQUAT,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.LOWER_BODY,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            contraindications = emptySet(),
            cautions = setOf(PhysicalLimitation.KNEE_PAIN),
            safeSubstituteId = "march",
            ladderTrack = GoalTrack.SQUATS,
            ladderTier = 0,
            graduationThreshold = 15,
            defaultReps = 8,
        ),
        CatalogExercise(
            id = "bodyweight_squat",
            move = CircuitMove.BODYWEIGHT_SQUAT,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.LOWER_BODY,
            difficulty = 2,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.KNEE_PAIN),
            cautions = setOf(PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "half_squat",
            ladderTrack = GoalTrack.SQUATS,
            ladderTier = 1,
            graduationThreshold = 20,
            defaultReps = 10,
        ),
        CatalogExercise(
            id = "squat_calf_raise",
            move = CircuitMove.SQUAT_CALF_RAISE,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.LOWER_BODY,
            difficulty = 3,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.KNEE_PAIN),
            cautions = setOf(PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "half_squat",
            ladderTrack = GoalTrack.SQUATS,
            ladderTier = 2,
            graduationThreshold = 25,
            defaultReps = 10,
        ),
        CatalogExercise(
            id = "squat_knee_to_elbow",
            move = CircuitMove.SQUAT_KNEE_TO_ELBOW,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.LOWER_BODY,
            difficulty = 4,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.KNEE_PAIN, PhysicalLimitation.NECK_PAIN),
            safeSubstituteId = "bodyweight_squat",
            ladderTrack = GoalTrack.SQUATS,
            ladderTier = 3,
            graduationThreshold = 100,
            defaultReps = 10,
        ),

        // ---- Plank Progression Ladder (3 tiers) ----
        CatalogExercise(
            id = "knee_plank",
            move = CircuitMove.KNEE_PLANK,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.CORE,
            difficulty = 1,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR, PhysicalLimitation.KNEE_PAIN),
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN, PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "standing_knee_to_elbow",
            ladderTrack = GoalTrack.PLANK,
            ladderTier = 0,
            graduationThreshold = 40,
            defaultHoldSeconds = 20,
        ),
        CatalogExercise(
            id = "core_plank",
            move = CircuitMove.CORE_PLANK,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.CORE,
            difficulty = 3,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR),
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN, PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "standing_knee_to_elbow",
            ladderTrack = GoalTrack.PLANK,
            ladderTier = 1,
            graduationThreshold = 90,
            defaultHoldSeconds = 25,
        ),
        CatalogExercise(
            id = "plank_toe_in_out",
            move = CircuitMove.PLANK_TOE_IN_OUT,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.CORE,
            difficulty = 4,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR, PhysicalLimitation.WRIST_PAIN, PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "core_plank",
            ladderTrack = GoalTrack.PLANK,
            ladderTier = 2,
            graduationThreshold = 120,
            defaultReps = 10,
            defaultHoldSeconds = 40,
        ),

        // ---- Warm-Up & Mobility ----
        CatalogExercise(
            id = "march",
            move = CircuitMove.MARCH,
            role = ExerciseRole.WARM_UP,
            recoveryGroup = RecoveryGroup.CARDIO,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            defaultReps = 16,
        ),
        CatalogExercise(
            id = "arms_open",
            move = CircuitMove.ARMS_OPEN,
            role = ExerciseRole.WARM_UP,
            recoveryGroup = RecoveryGroup.MOBILITY,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            defaultReps = 10,
        ),
        CatalogExercise(
            id = "knees_to_hands",
            move = CircuitMove.KNEES_TO_HANDS,
            role = ExerciseRole.WARM_UP,
            recoveryGroup = RecoveryGroup.CARDIO,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN),
            safeSubstituteId = "march",
            defaultReps = 12,
        ),
        CatalogExercise(
            id = "dip_and_reach",
            move = CircuitMove.DIP_AND_REACH,
            role = ExerciseRole.WARM_UP,
            recoveryGroup = RecoveryGroup.MOBILITY,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.SHOULDER_PAIN),
            safeSubstituteId = "arms_open",
            defaultReps = 10,
        ),
        CatalogExercise(
            id = "side_steps",
            move = CircuitMove.SIDE_STEPS,
            role = ExerciseRole.WARM_UP,
            recoveryGroup = RecoveryGroup.CARDIO,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            defaultReps = 14,
        ),
        CatalogExercise(
            id = "cross_reach",
            move = CircuitMove.CROSS_REACH,
            role = ExerciseRole.WARM_UP,
            recoveryGroup = RecoveryGroup.MOBILITY,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN, PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "march",
            defaultReps = 12,
        ),

        // ---- Cardio & Conditioning ----
        CatalogExercise(
            id = "jumping_jack",
            move = CircuitMove.JUMPING_JACK,
            role = ExerciseRole.CARDIO,
            recoveryGroup = RecoveryGroup.CARDIO,
            difficulty = 3,
            isFloor = false,
            isJumping = true,
            contraindications = setOf(PhysicalLimitation.KNEE_PAIN, PhysicalLimitation.NO_JUMPING, PhysicalLimitation.SHOULDER_PAIN),
            safeSubstituteId = "stars",
            defaultReps = 15,
        ),
        CatalogExercise(
            id = "stars",
            move = CircuitMove.STARS,
            role = ExerciseRole.CARDIO,
            recoveryGroup = RecoveryGroup.CARDIO,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN),
            safeSubstituteId = "side_steps",
            defaultReps = 12,
        ),
        CatalogExercise(
            id = "straight_punches",
            move = CircuitMove.STRAIGHT_PUNCHES,
            role = ExerciseRole.CARDIO,
            recoveryGroup = RecoveryGroup.CARDIO,
            difficulty = 2,
            isFloor = false,
            isJumping = false,
            cautions = setOf(PhysicalLimitation.SHOULDER_PAIN),
            safeSubstituteId = "march",
            defaultReps = 16,
        ),
        CatalogExercise(
            id = "hamstring_curls",
            move = CircuitMove.HAMSTRING_CURLS,
            role = ExerciseRole.CARDIO,
            recoveryGroup = RecoveryGroup.LOWER_BODY,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            defaultReps = 14,
        ),
        CatalogExercise(
            id = "slow_burpee",
            move = CircuitMove.SLOW_BURPEE,
            role = ExerciseRole.CARDIO,
            recoveryGroup = RecoveryGroup.CARDIO,
            difficulty = 4,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR, PhysicalLimitation.WRIST_PAIN, PhysicalLimitation.LOWER_BACK_PAIN, PhysicalLimitation.KNEE_PAIN),
            safeSubstituteId = "stars",
            defaultReps = 6,
        ),

        // ---- Core & Back/Knee Care ----
        CatalogExercise(
            id = "standing_knee_to_elbow",
            move = CircuitMove.STANDING_KNEE_TO_ELBOW,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.CORE,
            difficulty = 2,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NECK_PAIN),
            safeSubstituteId = "knees_to_hands",
            defaultReps = 12,
        ),
        CatalogExercise(
            id = "cross_knee_to_elbow",
            move = CircuitMove.CROSS_KNEE_TO_ELBOW,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.CORE,
            difficulty = 2,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NECK_PAIN, PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "knees_to_hands",
            defaultReps = 12,
        ),
        CatalogExercise(
            id = "hip_bridge",
            move = CircuitMove.HIP_BRIDGE,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.LOWER_BODY,
            difficulty = 1,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR),
            safeSubstituteId = "half_squat",
            defaultReps = 10,
        ),
        CatalogExercise(
            id = "bird_dog",
            move = CircuitMove.BIRD_DOG,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.CORE,
            difficulty = 2,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR, PhysicalLimitation.KNEE_PAIN, PhysicalLimitation.WRIST_PAIN),
            safeSubstituteId = "standing_knee_to_elbow",
            defaultReps = 8,
        ),
        CatalogExercise(
            id = "tabletop_toe_tap",
            move = CircuitMove.TABLETOP_TOE_TAP,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.CORE,
            difficulty = 2,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR),
            safeSubstituteId = "march",
            defaultReps = 10,
        ),
        CatalogExercise(
            id = "donkey_kick",
            move = CircuitMove.DONKEY_KICK,
            role = ExerciseRole.PRIMARY_STRENGTH,
            recoveryGroup = RecoveryGroup.LOWER_BODY,
            difficulty = 2,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR, PhysicalLimitation.KNEE_PAIN, PhysicalLimitation.WRIST_PAIN),
            safeSubstituteId = "hamstring_curls",
            defaultReps = 10,
        ),
        CatalogExercise(
            id = "back_extension_pull",
            move = CircuitMove.BACK_EXTENSION_PULL,
            role = ExerciseRole.CORE,
            recoveryGroup = RecoveryGroup.CORE,
            difficulty = 2,
            isFloor = true,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.NO_FLOOR, PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "arms_open",
            defaultReps = 8,
        ),

        // ---- Cool-Down Stretches ----
        CatalogExercise(
            id = "open_arms",
            move = CircuitMove.OPEN_ARMS,
            role = ExerciseRole.COOL_DOWN,
            recoveryGroup = RecoveryGroup.MOBILITY,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            defaultReps = 6,
            defaultHoldSeconds = 20,
        ),
        CatalogExercise(
            id = "lift_up",
            move = CircuitMove.LIFT_UP,
            role = ExerciseRole.COOL_DOWN,
            recoveryGroup = RecoveryGroup.MOBILITY,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.SHOULDER_PAIN),
            safeSubstituteId = "open_arms",
            defaultHoldSeconds = 20,
        ),
        CatalogExercise(
            id = "forward_fold",
            move = CircuitMove.FORWARD_FOLD,
            role = ExerciseRole.COOL_DOWN,
            recoveryGroup = RecoveryGroup.MOBILITY,
            difficulty = 1,
            isFloor = false,
            isJumping = false,
            contraindications = setOf(PhysicalLimitation.LOWER_BACK_PAIN),
            safeSubstituteId = "open_arms",
            defaultHoldSeconds = 20,
        ),
    )

    private val byId: Map<String, CatalogExercise> = all.associateBy { it.id }

    fun get(id: String): CatalogExercise? = byId[id]

    fun ladder(track: GoalTrack): List<CatalogExercise> =
        all.filter { it.ladderTrack == track }.sortedBy { it.ladderTier ?: 0 }

    /**
     * Resolves [exercise] to itself if safe for [limitations], or walks its [CatalogExercise.safeSubstituteId] chain
     * until a safe alternative is found, recording a transparent [SafetySubstitution] when swapped.
     */
    fun resolveSafe(
        exercise: CatalogExercise,
        limitations: Set<PhysicalLimitation>,
    ): Pair<CatalogExercise, SafetySubstitution?> {
        if (exercise.isSafeFor(limitations)) return exercise to null
        val reasons = exercise.blockingLimitations(limitations)
        val visited = HashSet<String>()
        var cursor: CatalogExercise? = exercise
        while (cursor != null && visited.add(cursor.id)) {
            val next = cursor.safeSubstituteId?.let(::get) ?: break
            if (next.isSafeFor(limitations)) {
                return next to SafetySubstitution(
                    originalId = exercise.id,
                    originalTitle = exercise.title,
                    replacementId = next.id,
                    replacementTitle = next.title,
                    reasons = reasons,
                )
            }
            cursor = next
        }
        // Final guaranteed-safe standing fallback (March or Open Arms).
        val fallback = if (exercise.role == ExerciseRole.COOL_DOWN || exercise.role == ExerciseRole.MOBILITY) {
            byId.getValue("open_arms")
        } else {
            byId.getValue("march")
        }
        return fallback to SafetySubstitution(
            originalId = exercise.id,
            originalTitle = exercise.title,
            replacementId = fallback.id,
            replacementTitle = fallback.title,
            reasons = reasons,
        )
    }

    /** Highest ladder tier index allowed for [track] given [limitations] (or null if track has no ladder). */
    fun highestSafeTier(track: GoalTrack, limitations: Set<PhysicalLimitation>): Int? {
        val steps = ladder(track)
        if (steps.isEmpty()) return null
        return steps.indices.lastOrNull { steps[it].isSafeFor(limitations) } ?: 0
    }

    /** Safe exercise on [track]'s progression ladder nearest to [desiredTier]. */
    fun resolveLadderExercise(
        track: GoalTrack,
        desiredTier: Int,
        limitations: Set<PhysicalLimitation>,
    ): Pair<CatalogExercise, SafetySubstitution?>? {
        val steps = ladder(track)
        if (steps.isEmpty()) return null
        val clamped = desiredTier.coerceIn(0, steps.lastIndex)
        val target = steps[clamped]
        if (target.isSafeFor(limitations)) return target to null
        // Try stepping down the ladder first so the user stays on their chosen goal track safely.
        for (i in clamped - 1 downTo 0) {
            if (steps[i].isSafeFor(limitations)) {
                return steps[i] to SafetySubstitution(
                    originalId = target.id,
                    originalTitle = target.title,
                    replacementId = steps[i].id,
                    replacementTitle = steps[i].title,
                    reasons = target.blockingLimitations(limitations),
                )
            }
        }
        // If a lower rung is blocked (e.g. Knee Plank for knee pain), try the nearest safe higher rung (e.g. Forearm Plank).
        for (i in clamped + 1..steps.lastIndex) {
            if (steps[i].isSafeFor(limitations)) {
                return steps[i] to SafetySubstitution(
                    originalId = target.id,
                    originalTitle = target.title,
                    replacementId = steps[i].id,
                    replacementTitle = steps[i].title,
                    reasons = target.blockingLimitations(limitations),
                )
            }
        }
        return resolveSafe(target, limitations)
    }
}
