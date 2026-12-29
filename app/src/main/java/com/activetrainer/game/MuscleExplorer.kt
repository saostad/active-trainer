package com.activetrainer.game

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.withClip
import com.activetrainer.game.figure.*
import com.activetrainer.game.motion.PartyCanvas
import com.activetrainer.game.motion.Point
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.*
import java.time.DayOfWeek
import java.time.LocalDate

/** One stage and one set of hit areas for touch, TV and the tracked hand. */
internal class MuscleExplorer(private val engine: GameEngine) {
    private enum class Tab(private val en: String, private val fa: String) {
        MOVES("Explore", "حرکات"), LOAD("Activity", "فعالیت"), BUILD("My workout", "تمرین من"), WEEK("My week", "هفتهٔ من");
        val title get() = tr(en, fa)
    }
    private data class Target(val rect: RectF, val select: () -> Unit)
    private val targets = mutableListOf<Target>()
    private val shapes = PartyCanvas()
    private val paragraph = Studio.Paragraph(36f)
    private val note = Studio.Paragraph(30f)
    private val service get() = engine.trainer
    private val profile get() = service?.repository?.activeProfile
    private val history get() = service?.repository?.activeSessions?.value.orEmpty()
    private var tab by mutableStateOf(Tab.MOVES)
    private var selected by mutableStateOf<GuidedMove?>(null)
    private var picking by mutableStateOf(false)
    var book by mutableStateOf(false)
    var openPlanned = false
        private set
    private var zoom = false
    var query by mutableStateOf("")
        private set
    val searching get() = tab == Tab.MOVES && selected == null && !picking && !book
    var group by mutableStateOf<MuscleGroup?>(null)
        private set
    private var filter = FocusFilter.ALL
    private var yaw = 0f
    private var page = 0
    private var lastPage = 0
    private var started = 0L
    private var window = ActivityWindow.WEEK
    private var day = LocalDate.now().dayOfWeek
    private var choices by mutableStateOf<WorkoutChoices?>(null)
    val planChoices get() = choices
    val planDay get() = day
    private var error by mutableStateOf<String?>(null)
    val saveError get() = error
    private var basis: List<Any?>? = null
    private var counts = emptyMap<MuscleGroup, Int>()
    private var results = emptyList<GuidedMove>()
    private var built: BuiltWorkout? = null
    private var compatible = emptySet<MuscleGroup>()
    private var mapVisible = false

    fun clear() {
        choices = null
        selected = null
        tab = Tab.MOVES
        book = false
        openPlanned = false
        zoom = false
        group = null
        filter = FocusFilter.ALL
        page = 0
        yaw = 0f
        picking = false
        query = ""
        error = null
        basis = null
        targets.clear()
        counts = emptyMap()
        built = null
        results = emptyList()
    }

    fun open() {
        clear()
        val user = profile ?: return
        day = LocalDate.now().dayOfWeek
        if (!user.heartCare) {
            try {
                choices = WorkoutChoices.of(user)
            } catch (e: IllegalArgumentException) {
                invalidSettings(e)
            } catch (e: NoSuchElementException) {
                invalidSettings(e)
            }
        }
    }

    private fun invalidSettings(e: Exception) {
        error = tr("Cannot read the plan. Reset workout choices.", "برنامه خوانده نشد. انتخاب‌های تمرین را بازنشانی کن.")
        engine.notices.error("workout-choices", requireNotNull(error), "trainer", "read workout choices", e)
    }

    fun update(next: WorkoutChoices) {
        val user = profile ?: return
        val trainer = service ?: return
        error = trainer.saveChoices(user.id, next)
        if (error == null) {
            choices = next
            engine.notices.clear("workout-choices")
            basis = null
        }
    }

    private fun go(next: Tab) {
        selected = null
        picking = false
        page = 0
        tab = next
        if (next == Tab.WEEK) {
            val days = choices?.days.orEmpty()
            val today = LocalDate.now().dayOfWeek
            day = (0L until DayOfWeek.entries.size.toLong()).map(today::plus).firstOrNull { it in days } ?: today
        }
    }

    fun openWeek() = go(Tab.WEEK)

    fun back(): Boolean {
        when {
            book -> book = false
            selected != null -> selected = null
            picking -> picking = false
            tab != Tab.MOVES -> go(Tab.MOVES)
            else -> return false
        }
        engine.explorerInteraction()
        return true
    }

    fun search(value: String) {
        query = value
        page = 0
        engine.explorerInteraction()
    }

    private fun chooseMuscle(m: MuscleGroup?) {
        group = m
        yaw = if (m?.shownOnFront == false) 180f else 0f
        picking = false
        page = 0
    }

    fun targetAt(p: Point): Int? {
        val index = targets.indexOfFirst { it.rect.contains(p.x, p.y) }
        if (index >= 0) return index
        if (!mapVisible || !BODY.contains(p.x, p.y)) return null
        return DemoFigure.pickMuscle(p.x, p.y, Studio.RADIUS)?.let { targets.size + it.ordinal }
    }

    fun activate(id: Int) {
        engine.explorerInteraction()
        if (id in targets.indices) targets[id].select()
        else MuscleGroup.entries.getOrNull(id - targets.size)?.let(::chooseMuscle)
    }

    fun tap(x: Float, y: Float) = targetAt(Point(x, y))?.let(::activate)
    fun swipe(x: Float, dx: Float) {
        engine.explorerInteraction()
        if (mapVisible && x < BODY.right) yaw = (yaw + dx * 180f / BODY.width()).mod(360f)
        else page = (page + if (dx < 0f) 1 else -1).coerceIn(0, lastPage)
    }

    private fun button(c: Canvas, x: Float, y: Float, w: Float, label: String, on: Boolean = false,
                       h: Float = 90f, color: Int = Studio.TEXT, action: () -> Unit) {
        val focus = engine.gridPointer.cell == targets.size
        targets += Target(RectF(x, y, x + w, y + h), action)
        Studio.roundRect(c, x, y, x + w, y + h, Studio.RADIUS_SMALL, if (on) Studio.ACCENT else Studio.SURFACE_RAISED)
        if (focus) Studio.outline(c, x, y, x + w, y + h, Studio.RADIUS_SMALL, Studio.CALM, 5f)
        val size = Studio.fit(label, w - 26f, 34f, 21f)
        Studio.text(c, label, x + w / 2, y + h / 2 + size * 0.34f, size, if (on) Studio.ON_ACCENT else color,
            Studio.Weight.SEMIBOLD, Paint.Align.CENTER, shadow = false, maxWidth = w - 24f)
    }

    private fun center(c: Canvas, value: String, x: Float, y: Float, width: Float, color: Int = Studio.TEXT, size: Float = 38f) {
        Studio.text(c, value, x, y, Studio.fit(value, width, size), color, Studio.Weight.SEMIBOLD, Paint.Align.CENTER, maxWidth = width)
    }

    private fun refresh() {
        val today = LocalDate.now()
        val newBasis = listOf(profile, history, engine.settings, today, choices, day, tab, group, filter, window, query, AppLocale.current)
        if (basis == newBasis) return
        basis = newBasis
        when (tab) {
            Tab.MOVES -> {
                val sessions = engine.sessions
                val person = profile
                results = MuscleLibrary.guided.filter { m ->
                    (filter == FocusFilter.ALL || filter in m.filters) && (group == null || group in m.groups) &&
                        m.available(person, sessions) && (query.isBlank() ||
                            ForgivingSearch.matches("${m.title} ${m.key.substringAfter(':')} ${m.kind.title}", query))
                }.sortedByDescending { move -> move.muscles.primary.any { it.group == group } }
            }
            Tab.LOAD -> counts = window.counts(history, today)
            Tab.WEEK, Tab.BUILD -> built = profile?.let { user ->
                choices?.let {
                    compatible = WorkoutBuilder.targets(user, it, history, engine.settings, System.currentTimeMillis())
                    service?.buildWorkout(user, it, day, engine.settings)
                }
            }
        }
    }

    fun draw(c: Canvas) {
        targets.clear()
        mapVisible = false
        refresh()
        c.drawColor(Studio.BACKDROP)
        button(c, 36f, 24f, 220f, tr("‹ Back", "بازگشت ›")) { engine.goBackInMenu() }
        Tab.entries.forEachIndexed { i, t ->
            button(c, 276f + i * 311f, 24f, 293f, t.title, t == tab && selected == null) { go(t) }
        }
        button(c, 1520f, 24f, 362f, tr("Library · phone", "کتابخانه · گوشی"), color = Studio.CALM) { openPlanned = false; book = true }
        Studio.roundRect(c, 36f, 144f, 808f, 1048f, Studio.RADIUS, Studio.SURFACE_SOLID)
        val item = selected
        when {
            item != null -> detail(c, item)
            picking -> muscles(c)
            tab == Tab.MOVES -> {
                body(c)
                moves(c)
            }
            profile == null -> {
                center(c, tr("Choose a profile to use this page.", "برای این بخش پروفایل انتخاب کن."), 960f, 485f, 1380f)
                button(c, 650f, 570f, 620f, tr("Profiles", "پروفایل‌ها"), true) { engine.showPeople() }
            }
            tab == Tab.LOAD -> {
                body(c)
                activity(c)
            }
            else -> planner(c)
        }
        engine.gridPointer.cursor?.let {
            Studio.dot(c, it.x, it.y, 16f, Studio.TEXT)
            Studio.ring(c, it.x, it.y, 29f, 8f, engine.gridPointer.progress, Studio.ACCENT)
        }
    }

    private fun body(c: Canvas) {
        val m = group
        val heat = tab == Tab.LOAD
        val muscles = if (heat) ExerciseMuscles(MuscleGroup.entries.map { MuscleTarget(it) },
            palette = MuscleGroup.entries.associateWith { volumeColor(counts[it] ?: 0) })
        else ExerciseMuscles(m?.let { listOf(MuscleTarget(it)) }.orEmpty())
        button(c, 66f, 166f, 712f, (m?.title ?: tr("All muscles", "همهٔ عضلات")) + "  ▾", color = Studio.ACCENT) { picking = true }
        c.withClip(BODY) {
            val lower = m != null && m in LOWER
            val height = if (zoom) BODY.height() * 1.5f else BODY.height()
            val bottom = BODY.bottom + if (lower) 0f else height - BODY.height()
            mapVisible = DemoFigure.drawMap(this, BODY.centerX(), bottom, height, yaw, muscles)
            if (!mapVisible) MuscleDiagram.draw(this, muscles, BODY.left, BODY.top, BODY.right, BODY.bottom)
        }
        if (mapVisible) {
            button(c, 66f, 938f, 174f, tr("Front", "جلو"), yaw == 0f) { yaw = 0f }
            button(c, 246f, 938f, 174f, tr("Side", "پهلو"), yaw == 90f) { yaw = 90f }
            button(c, 426f, 938f, 174f, tr("Back", "پشت"), yaw == 180f) { yaw = 180f }
            button(c, 606f, 938f, 174f, if (zoom) "−" else "+", zoom) { zoom = !zoom }
        }
    }

    private fun muscles(c: Canvas) {
        val prefs = choices
        val multi = tab == Tab.BUILD && prefs != null
        center(c, tr("Target muscles", "عضلات هدف"), 413f, 231f, 692f, Studio.ACCENT)
        button(c, 844f, 156f, 486f, tr("All muscles", "همهٔ عضلات")) {
            if (multi) update(requireNotNull(prefs).copy(focus = emptySet(), swaps = emptyMap())) else chooseMuscle(null)
        }
        button(c, 1354f, 156f, 526f, tr("Done", "تمام"), true) { picking = false }
        val offered = if (multi) MuscleGroup.entries.filter { it in compatible || it in requireNotNull(prefs).focus } else MuscleGroup.entries
        offered.forEachIndexed { i, muscle ->
            val active = if (multi) muscle in requireNotNull(prefs).focus else group == muscle
            button(c, 62f + (i % 3) * 612f, 286f + (i / 3) * 108f, 590f, muscle.title, active) {
                if (multi) {
                    update(prefs.copy(focus = if (active) prefs.focus - muscle else prefs.focus + muscle, swaps = emptyMap()))
                } else chooseMuscle(muscle)
            }
        }
    }

    private fun pages(c: Canvas, size: Int, perPage: Int): Int {
        lastPage = (size - 1).coerceAtLeast(0) / perPage
        page = page.coerceIn(0, lastPage)
        if (page > 0) button(c, 842f, 948f, 228f, "‹") { page-- }
        center(c, "${page+1} / ${lastPage+1}   ·   $size", 1358f, 1007f, 532f, Studio.TEXT_MUTED, 33f)
        if (page < lastPage) button(c, 1654f, 948f, 228f, "›") { page++ }
        return page * perPage
    }

    private fun preview(move: GuidedMove) {
        selected = move
        started = SystemClock.uptimeMillis()
    }

    private fun moves(c: Canvas) {
        center(c, query.ifBlank { tr("Guided exercises", "حرکات با مربی") }, 1362f, 210f, 1000f)
        FocusFilter.entries.forEachIndexed { i, option ->
            button(c, 842f + i * 149f, 264f, 140f, option.title, filter == option, 84f) {
                filter = option
                page = 0
            }
        }
        val start = pages(c, results.size, MOVE_ROWS)
        results.drop(start).take(MOVE_ROWS).forEachIndexed { i, m ->
            val y = 374f + i * 110f
            button(c, 842f, y, 1040f, m.title, h = 98f) { preview(m) }
        }
        if (results.isEmpty()) center(c, tr("No match. Try All or another muscle.", "نتیجه‌ای نیست. همه یا عضلهٔ دیگری را انتخاب کن."), 1360f, 650f, 1000f)
    }

    private fun detail(c: Canvas, move: GuidedMove) {
        val ms = SystemClock.uptimeMillis() - started
        val frame = move.frame(ms, engine.settings)
        if (frame.hands != null && frame.handDemo == null) {
            frame.copy(hands = null).preview(c, shapes, 422f, 160f, 760f, 550f, 0f)
            frame.preview(c, shapes, 422f, 717f, 730f, 307f, 0f)
        } else frame.preview(c, shapes, 422f, 185f, 760f, 820f, 0f)
        center(c, move.title, 1362f, 254f, 1010f, Studio.ACCENT, 54f)
        center(c, move.kind.title, 1362f, 332f, 990f, Studio.TEXT_MUTED, 34f)
        paragraph.draw(c, move.cue(), 876f, 390f, 980, Studio.TEXT, maxLines = 4)
        note.draw(c, move.muscles.primaryNames(), 876f, 668f, 978, Studio.ACCENT, maxLines = 2)
        center(c, move.muscles.secondaryNames(), 1362f, 843f, 996f, Studio.TEXT_MUTED, 30f)
        button(c, 842f, 915f, 1040f, tr("Practice with camera", "تمرین با دوربین"), true, 116f) { engine.practiceMove(move) }
    }

    private fun volumeColor(sets: Int) = when {
        sets == 0 -> Studio.TEXT_FAINT
        sets == 1 -> Studio.WARN
        sets >= engine.settings.muscleHighSets -> Studio.ALERT
        else -> Studio.GOOD
    }

    private fun activity(c: Canvas) {
        ActivityWindow.entries.forEachIndexed { i, w ->
            button(c, 842f + i * 350f, 152f, 338f, w.title, w == window) { window = w; page = 0 }
        }
        val high = engine.settings.muscleHighSets
        val legend = listOf(0 to "0", 1 to "1", 2 to if (high == 3) "2" else "2–${high-1}", high to "$high+")
        legend.forEachIndexed { i, pair ->
            Studio.dot(c, 877f + i * 242f, 309f, 14f, volumeColor(pair.first))
            center(c, pair.second + tr(if (pair.first == 1) " set" else " sets", " ست"), 982f + i * 242f, 321f, 175f, Studio.TEXT, 29f)
        }
        val rows = MuscleGroup.entries.sortedWith(compareByDescending<MuscleGroup> { it == group }.thenByDescending { counts[it] ?: 0 })
        val start = pages(c, rows.size, MOVE_ROWS)
        rows.drop(start).take(MOVE_ROWS).forEachIndexed { i, m ->
            val sets = counts[m] ?: 0
            button(c, 842f, 370f + i * 110f, 1040f, "${m.title}   ·   $sets", color = volumeColor(sets)) {
                chooseMuscle(m)
                filter = FocusFilter.ALL
                query = ""
                go(Tab.MOVES)
            }
        }
    }

    private fun planner(c: Canvas) {
        val user = profile ?: return
        val pref = choices
        if (pref == null || user.heartCare) {
            center(c, error ?: tr("Use your heart programme from Home.", "برنامهٔ قلب را از صفحهٔ اصلی شروع کن."), 960f, 520f, 1420f)
            if (user.heartCare) button(c, 640f, 624f, 640f, tr("Home", "خانه"), true) { engine.showHome() }
            else button(c, 640f, 624f, 640f, tr("Reset choices", "بازنشانی"), true) { update(WorkoutChoices.of(user.copy(workoutPreferences = emptyMap()))) }
            return
        }
        if (tab == Tab.WEEK) week(c, pref) else options(c, pref)
        val result = built
        val steps = result?.workout?.steps.orEmpty()
        val count = pref.manual[day].orEmpty().size
        val headline = if (tab == Tab.WEEK && day !in pref.days) day.title()
            else tr("${pref.minutes} min · ${steps.size} intervals", "${pref.minutes} دقیقه · ${steps.size} نوبت")
        if (count > 0 && error == null) {
            center(c, headline, 1165f, 214f, 625f)
            button(c, 1500f, 152f, 380f, tr("$count manual · phone", "$count دستی · گوشی"), color = Studio.CALM) {
                openPlanned = true
                book = true
            }
        } else center(c, error ?: headline, 1360f, 214f, 1020f, if (error == null) Studio.TEXT else Studio.ALERT)
        if (tab == Tab.WEEK && day !in pref.days) {
            center(c, tr("Rest day", "روز استراحت"), 1360f, 533f, 960f, Studio.CALM)
            return
        }
        if (result == null) {
            center(c, tr("No compatible workout. Change the filters.", "تمرین سازگار پیدا نشد. فیلترها را تغییر بده."), 1360f, 550f, 1010f)
            return
        }
        val start = pages(c, steps.size, PLAN_ROWS)
        steps.drop(start).take(PLAN_ROWS).forEachIndexed { i, step ->
            val y = 268f + i * 109f
            val ex = step.exercise
            val options = result.alternatives.getValue(step.index)
            val move = requireNotNull(MuscleLibrary.forLog(ex.id))
            val seconds = (step.mode as PlannedStepMode.TimedWork).workSeconds
            val label = "${step.index+1}  ·  ${ex.title}  ·  $seconds" + tr("s", " ث")
            button(c, 842f, y, 788f, label, color = step.section.accentColor) { preview(move) }
            if (options.isNotEmpty()) button(c, 1650f, y, 230f, tr("Swap", "تعویض")) {
                val sorted = (options + ex).sortedBy { it.id }
                val next = sorted[(sorted.indexOf(ex) + 1).mod(sorted.size)]
                update(pref.copy(swaps = pref.swaps + (pref.slot(day, step.index) to next.id)))
            }
        }
        button(c, 842f, 826f, 1040f, tr("Start guided workout", "شروع تمرین با مربی"), true) {
            val active = profile ?: return@button
            if (active.id != user.id || active.heartCare) return@button
            service?.buildWorkout(active, pref, day, engine.settings)?.workout?.let(engine::startPersonalSession)
        }
    }

    private fun options(c: Canvas, pref: WorkoutChoices) {
        fun edit(next: WorkoutChoices) {
            page = 0
            update(next.copy(swaps = emptyMap()))
        }
        center(c, tr("Target muscles", "عضلات هدف"), 422f, 202f, 688f, Studio.TEXT_MUTED, 30f)
        button(c, 62f, 234f, 720f, pref.focus.joinToString(" · ") { it.title }.ifEmpty { tr("Full body", "کل بدن") }, color = Studio.ACCENT) {
            picking = true
        }
        ProfileValidator.ALLOWED_DURATIONS.forEachIndexed { i, minutes ->
            button(c, 62f + i * 182f, 354f, 170f, "$minutes" + tr(" min", " دقیقه"), minutes == pref.minutes) { edit(pref.copy(minutes = minutes)) }
        }
        button(c, 62f, 484f, 720f, tr("Level", "سطح") + "   ·   " + pref.level.label) { edit(pref.copy(level = pref.level.next())) }
        button(c, 62f, 596f, 720f, tr("Goal", "هدف") + "   ·   " + pref.goal.title) { edit(pref.copy(goal = pref.goal.next())) }
        button(c, 62f, 708f, 720f, tr("Gear", "وسایل") + "   ·   " + pref.gear.title) { edit(pref.copy(gear = pref.gear.next())) }
        button(c, 62f, 820f, 720f, pref.position.title) { edit(pref.copy(position = pref.position.next())) }
        if (pref.gear in setOf(Gear.GYM, Gear.DUMBBELLS)) {
            button(c, 62f, 934f, 720f, tr("Add manual lifts on phone", "افزودن وزنهٔ دستی روی گوشی"), color = Studio.CALM) { openPlanned = false; book = true }
        }
    }

    private fun week(c: Canvas, pref: WorkoutChoices) {
        val first = TrainingProgress.firstDayOfWeek()
        DayOfWeek.entries.indices.forEach { i ->
            val d = first.plus(i.toLong())
            val y = 167f + i * 108f
            val active = d in pref.days
            button(c, 64f, y, 438f, d.title(), on = day == d) { day = d; page = 0 }
            button(c, 518f, y, 260f, if (active) tr("Training", "تمرین") else tr("Rest", "استراحت"),
                color = if (active) Studio.GOOD else Studio.TEXT_MUTED) {
                if (!active || pref.days.size > 1) {
                    day = d
                    page = 0
                    update(pref.copy(days = if (active) pref.days - d else pref.days + d))
                } else error = tr("Keep at least one training day.", "حداقل یک روز تمرین انتخاب کن.")
            }
        }
        button(c, 64f, 934f, 716f, if (pref.scheduled) tr("On Home ✓", "فعال در خانه ✓") else tr("Use on Home", "فعال کردن در خانه"), pref.scheduled) {
            update(pref.copy(scheduled = !pref.scheduled))
        }
    }

    private inline fun <reified E : Enum<E>> E.next() = enumValues<E>().let { it[(ordinal + 1).mod(it.size)] }

    companion object {
        private val LOWER = setOf(MuscleGroup.GLUTES, MuscleGroup.QUADS, MuscleGroup.HAMSTRINGS, MuscleGroup.CALVES,
            MuscleGroup.OUTER_HIPS, MuscleGroup.HIP_FLEXORS, MuscleGroup.INNER_THIGHS)
        private val BODY = RectF(45f, 267f, 802f, 914f)
        private const val MOVE_ROWS = 5
        private const val PLAN_ROWS = 5
        val example = ExerciseMuscles.of(MuscleGroup.SHOULDERS, MuscleGroup.QUADS, MuscleGroup.UPPER_BACK)
    }
}
