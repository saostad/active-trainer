package com.activetrainer.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import com.activetrainer.app
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.motion.CareGuides
import com.activetrainer.game.motion.CircuitPoses
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskReliefGuides
import com.activetrainer.game.motion.HandDemos
import com.activetrainer.game.motion.HandGuides
import com.activetrainer.game.motion.HandStage
import com.activetrainer.game.motion.KneeCareGuides
import com.activetrainer.game.motion.PartyCanvas
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.AdvancedYogaGuides
import com.activetrainer.game.motion.StretchGuides
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.UserProfile
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.SessionRpe
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/** Shared by the phone preview and Android's external-display presentation. */
internal class GameMenuOverlay(private val context: Context? = null) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val cardDescriptions = mutableMapOf<GameKind, Studio.Paragraph>()
    private val explorerDescription = Studio.Paragraph(29f)
    private val detailDescription = Studio.Paragraph(32f, Studio.Weight.REGULAR, 1.3f)
    private val figureShapes = PartyCanvas()
    private val illustrationClip = Path()
    private val handStage = HandStage()
    private val accent = Studio.ACCENT
    private var lastSelected: GameKind? = null
    private var animStartMs = 0L
    private var animDir = 0

    private val imageDst = RectF()
    private val card = RectF()
    private val ring = Path()
    private val ringMeasure = PathMeasure()
    private val ringSegment = Path()
    private val chevron = Path()
    private val gridBackdrop = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, GameSpace.HEIGHT, 0xF20B0D10.toInt(), 0xF80B0D10.toInt(), Shader.TileMode.CLAMP)
    }
    /** Where the grid is drawn, in columns; it eases toward the engine's column so a swipe slides the cards across. */
    private var gridScroll = Float.NaN
    private var gridAnimMs = 0L

    fun draw(canvas: Canvas, engine: GameEngine) {
        if (engine.menuSuspended) {
            drawSettingsNotice(canvas)
            return
        }
        if (engine.exploring) {
            engine.explorer.draw(canvas)
            return
        }
        if (engine.gridActive) {
            drawGrid(canvas, engine)
            drawSong(canvas, engine)
            return
        }
        gridScroll = Float.NaN
        val selected = engine.selectedGame
        val replay = engine.game?.roundFinished == true
        val gestures = engine.menuGestures
        if (engine.game?.isPersonalSession == true) {
            control(canvas, DETAIL_START_CTRL, tr("Done", "تمام"), tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, engine.menuSuspended)
            return
        }
        if (!replay && engine.menuView != MenuView.DETAIL) {
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, gridBackdrop)
            when (engine.menuView) {
                MenuView.READY, MenuView.STOPPED -> drawFeeling(canvas, engine)
                MenuView.UNWELL -> drawUnwell(canvas, engine)
                MenuView.PROGRESS -> drawProgress(canvas, engine)
                else -> drawHome(canvas, engine)
            }
            drawSong(canvas, engine)
            return
        }

        val slideOffsetX = detailSlide(selected, engine.detailSessions)
        if (!replay) {
            drawDetailBackdrop(canvas, engine)
            canvas.withTranslation(slideOffsetX, 0f) { drawGameDetail(this, engine, selected) }
            drawSong(canvas, engine)
        }
        val controller = engine.players.firstOrNull { it.trackId == gestures.playerSlot }?.slot
        val cue = mainMenuStatusCue(engine.players.size, controller, gestures.armed)
        drawStatusLine(canvas, cue, 1050f)
        val startLabel = if (replay) tr("Start again", "شروع مجدد") else tr("Start ›", "شروع ›")
        val three = !replay && selected.withNextLength(engine.settings) != null
        val backLabel = if (engine.backToYoga) tr("‹  Yoga", "یوگا  ›") else tr("‹  All sessions", "همه تمرین‌ها  ›")
        control(canvas, if (three) HOME_SESSIONS else DETAIL_BACK_CTRL, backLabel, tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, engine.menuSuspended)
        control(canvas, if (three) HOME_START else DETAIL_START_CTRL, startLabel, tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, engine.menuSuspended)
        if (three) {
            val length = selected.minutes(engine.settings, engine.coachMemory)?.let(::minutesText).orEmpty()
            control(canvas, HOME_PROGRESS, tr("$length  ›", "‹  $length"), tr("Right arm out: longer or shorter", "دست راست به کنار: مدت دیگر"), MenuGesture.NEXT, gestures, engine.menuSuspended)
        }
    }

    /** The song that plays, in the corner. */
    private fun drawSong(canvas: Canvas, engine: GameEngine) {
        val song = engine.song ?: return
        val rtl = AppLocale.isPersian
        Studio.text(canvas, "♪ $song", if (rtl) 60f else GameSpace.WIDTH - 60f, 56f, 28f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, if (rtl) Paint.Align.LEFT else Paint.Align.RIGHT)
    }

    /** Slides the game page in from the side when the phone flips to the previous or next game. */
    private fun detailSlide(selected: GameKind, games: List<GameKind>): Float {
        val nowMs = SystemClock.uptimeMillis()
        val prevSelected = lastSelected
        if (prevSelected == null) {
            lastSelected = selected
        } else if (prevSelected != selected) {
            animDir = when ((games.indexOf(selected) - games.indexOf(prevSelected)).mod(games.size)) {
                1 -> 1
                games.size - 1 -> -1
                else -> 0
            }
            animStartMs = nowMs
            lastSelected = selected
        }
        val animT = if (animDir == 0 || animStartMs == 0L) {
            1f
        } else {
            ((nowMs - animStartMs).toFloat() / ANIM_DURATION_MS).coerceIn(0f, 1f)
        }
        val ease = 1f - (1f - animT).let { it * it * it }
        val offset = if (animDir == 0 || animT >= 1f) 0f else animDir * (1f - ease) * 340f
        if (animT >= 1f) animDir = 0
        return offset
    }

    internal fun drawSettingsNotice(canvas: Canvas, calibration: Boolean = false) {
        if (!calibration) ArcadeArt.drawGradientBackdrop(canvas, 0xB40B1830.toInt(), 0xC0193A58.toInt())
        val y = if (calibration) 100f else 520f
        ArcadeArt.drawGlassPill(canvas, 600f, y - 65f, 1320f, y + 22f, 24f, 0xFF142740.toInt(), accent, 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("Settings are open on the phone", "تنظیمات روی گوشی باز است"), 960f, y - 8f, 37f, Color.WHITE, outlineWidth = 3f)
    }

    private fun navButton(canvas: Canvas, bounds: RectF, title: String) {
        ArcadeArt.drawGlassPill(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, 16f, 0xFF15243D.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, title, bounds.centerX(), bounds.centerY() + 12f, 32f, Color.WHITE, outlineWidth = 3f)
    }

    // ---- Grid of all games ---------------------------------------------------------------------------------------

    fun cardAtPoint(x: Float, y: Float, engine: GameEngine): MenuCard? =
        MenuGrid.cardAtPoint(if (gridScroll.isNaN()) engine.cardColumn.toFloat() else gridScroll, x, y, engine.cards)

    /** Which cards the grid showed last; other ones do not slide in from where those were. */
    private var gridPage: Any? = null

    /** A page of cards to point at, with what it is about on top and what to do below. */
    private fun drawGrid(canvas: Canvas, engine: GameEngine) {
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, gridBackdrop)
        val cards = engine.cards
        val person = engine.trainer?.repository?.activeProfile
        val title = when {
            engine.pickerActive -> tr("Who is training today?", "امروز چه کسی تمرین می‌کند؟")
            engine.menuView == MenuView.YOGA_LEVELS -> tr("Yoga · Choose your level", "یوگا · سطح خود را انتخاب کنید")
            engine.menuView == MenuView.CHECK_IN -> tr("How was it today?", "تمرین امروز چطور بود؟")
            engine.menuView == MenuView.PAIN_AREA -> tr("Where did it hurt?", "کجا درد گرفت؟")
            person == null || engine.sessions.size == GameKind.entries.size -> tr("Choose a session", "یک جلسه انتخاب کنید")
            else -> tr("Sessions that suit ${person.name}", "جلسه‌های مناسب ${person.name}")
        }
        if (engine.menuView == MenuView.GRID || engine.menuView == MenuView.YOGA_LEVELS || engine.pickerActive) drawHeader(canvas, engine, title)
        else Studio.text(canvas, title, 960f, 160f, 84f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER)

        val page = if (engine.pickerActive) "people" else engine.menuView
        if (page != gridPage) gridScroll = Float.NaN
        gridPage = page
        val target = engine.cardColumn.toFloat()
        val nowMs = SystemClock.uptimeMillis()
        gridScroll = if (gridScroll.isNaN()) target else {
            val dt = (nowMs - gridAnimMs).coerceIn(0L, 100L)
            val eased = gridScroll + (target - gridScroll) * (1f - exp(-dt / SCROLL_EASE_MS))
            if (abs(target - eased) < 0.002f) target else eased
        }
        gridAnimMs = nowMs

        val pointer = engine.gridPointer
        // Show the aim immediately. Arming gates the hold timer, not the child's feedback.
        val activeScrollDir = pointer.scrollDirection
        val focusCell = pointer.cell
        val focusColumn = focusCell?.let { engine.cardColumn + it % MenuGrid.VISIBLE_COLUMNS }
        val focusRow = focusCell?.let { it / MenuGrid.VISIBLE_COLUMNS }
        val focused = focusCell?.let { MenuGrid.cardInCell(engine.cardColumn, it, cards) }
        val firstDrawn = floor(gridScroll).toInt() - 1
        canvas.withSave {
            // Cards slide in and out under the side margins rather than over the arrows.
            clipRect(MenuGrid.LEFT - 30f, 0f, GameSpace.WIDTH - MenuGrid.LEFT + 30f, GameSpace.HEIGHT)
            for (column in firstDrawn..firstDrawn + MenuGrid.VISIBLE_COLUMNS + 1) {
                for (row in 0 until MenuGrid.ROWS) {
                    val shown = MenuGrid.cardAt(column, row, cards) ?: continue
                    if (focused != null && column == focusColumn && row == focusRow) continue
                    MenuGrid.cardRect(column - gridScroll, row, card)
                    drawCard(this, engine, shown, card, focus = false, progress = 0f)
                }
            }
            // The focused card draws last so its grown edge and ring sit above its neighbours.
            if (focused != null && focusColumn != null && focusRow != null) {
                MenuGrid.cardRect(focusColumn - gridScroll, focusRow, card)
                drawCard(this, engine, focused, card, focus = true, progress = pointer.progress)
            }
        }
        val scrolls = MenuGrid.canScroll(cards.size)
        if (scrolls) {
            drawGridArrows(canvas, nowMs, activeScrollDir, if (activeScrollDir != 0) pointer.scrollProgress else 0f)
            drawPageDots(canvas, engine.cardColumn, cards.size)
        }
        drawPointer(canvas, pointer, nowMs)

        val cue = gridStatusCue(engine.players.size, pointer.controller != null, pointer.armed, focused?.title, activeScrollDir, scrolls)
        // With more cards than fit, the page dots take the space under the grid and the status line moves below them.
        drawStatusLine(canvas, cue, if (scrolls) 1044f else 1008f)
    }

    private fun drawCard(canvas: Canvas, engine: GameEngine, shown: MenuCard, bounds: RectF, focus: Boolean, progress: Float) = when (shown) {
        MenuCard.Explorer -> canvas.onCard(bounds, Studio.ACCENT, Studio.HAIRLINE, focus, progress) {
            val rtl = AppLocale.isPersian
            val center = if (rtl) bounds.right - 160f else bounds.left + 160f
            val x = if (rtl) bounds.right - 310f else bounds.left + 310f
            val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            com.activetrainer.game.figure.MuscleDiagram.draw(canvas, MuscleExplorer.example,
                center - 134f, bounds.top + 28f, center + 134f, bounds.bottom - 28f)
            Studio.eyebrow(canvas, tr("Plan & practice", "برنامه و تمرین"), x, bounds.top + 76f, Studio.ACCENT, 22f, align)
            Studio.text(canvas, shown.title, x, bounds.top + 145f, 40f, Studio.TEXT, Studio.Weight.SEMIBOLD, align, maxWidth = 345f)
            explorerDescription.draw(canvas, tr("Custom workout, weekly plan and activity map", "تمرین اختصاصی، برنامهٔ هفتگی و نقشهٔ فعالیت"),
                if (rtl) bounds.left + 24f else x, bounds.top + 180f, 345, Studio.TEXT_MUTED)
        }
        is MenuCard.Session -> drawGridCard(canvas, engine, shown.kind, bounds, focus, progress)
        is MenuCard.YogaGroup -> drawYogaGroupCard(canvas, engine, shown, bounds, focus, progress)
        is MenuCard.Person -> drawPersonCard(canvas, shown.profile, bounds, focus, progress)
        MenuCard.Guest, MenuCard.Back, is MenuCard.Effort, is MenuCard.Area -> drawWordCard(canvas, shown, bounds, focus, progress)
    }

    /** Runs [content] on a card's panel, grown a little under the pointer, with the hold ring around it. */
    private inline fun Canvas.onCard(bounds: RectF, color: Int, border: Int, focus: Boolean, progress: Float, content: () -> Unit) = withSave {
        if (focus) {
            val grow = 1f + FOCUS_GROW * (0.6f + 0.4f * progress)
            scale(grow, grow, bounds.centerX(), bounds.centerY())
        }
        Studio.panel(
            this, bounds.left, bounds.top, bounds.right, bounds.bottom, CARD_CORNER,
            color = if (focus) Studio.SURFACE_RAISED else Studio.SURFACE_SOLID,
            border = if (focus) color else border, borderWidth = if (focus) 3f else 1.5f,
        )
        content()
        if (focus && progress > 0f) drawRing(this, bounds, color, progress)
    }

    private fun drawPersonCard(canvas: Canvas, profile: UserProfile, bounds: RectF, focus: Boolean, progress: Float) {
        canvas.onCard(bounds, profile.avatarColor, Studio.HAIRLINE, focus, progress) {
            val rtl = AppLocale.isPersian
            val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            val radius = if (profile.photo != null) 122f else 80f
            drawPerson(canvas, profile, if (rtl) bounds.right - radius - 40f else bounds.left + radius + 40f, bounds.centerY(), radius)
            val x = if (rtl) bounds.right - radius * 2f - 76f else bounds.left + radius * 2f + 76f
            val width = if (rtl) x - bounds.left - 36f else bounds.right - 36f - x
            Studio.text(canvas, profile.name, x, bounds.top + 138f, Studio.fit(profile.name, width, 58f, 34f), Studio.TEXT, Studio.Weight.SEMIBOLD, align, maxWidth = width)
            val goal = profile.primaryGoal.takeIf { !profile.heartCare }
            val programme = if (goal != null && goal.track.isNumeric) {
                tr("${goal.track.title} · ${goal.currentCapacity}/set → ${goal.targetValue}", "${goal.track.title} · ${AppLocale.num(goal.currentCapacity)} ← ${AppLocale.num(goal.targetValue)}")
            } else {
                goal?.track?.title ?: if (profile.heartCare) tr("Heart programme", "برنامهٔ قلب") else profile.fitnessLevel.label
            }
            Studio.text(canvas, programme, x, bounds.top + 200f, 30f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, align, maxWidth = width)
            val meta = buildList {
                profile.age()?.let { add(tr("$it yrs", "${AppLocale.num(it)} سال")) }
                if (!profile.heartCare) add(profile.fitnessLevel.label)
            }.joinToString(" · ")
            Studio.text(canvas, meta, x, bounds.bottom - 50f, 26f, Studio.TEXT_FAINT, Studio.Weight.REGULAR, align, maxWidth = width)
        }
    }

    /** A card that is only words, large enough to read from across the room. */
    private fun drawWordCard(canvas: Canvas, shown: MenuCard, bounds: RectF, focus: Boolean, progress: Float) {
        val color = when ((shown as? MenuCard.Effort)?.rpe) {
            SessionRpe.TOO_EASY -> Studio.CALM
            SessionRpe.JUST_RIGHT -> Studio.GOOD
            SessionRpe.HARD -> Studio.WARN
            SessionRpe.PAIN -> Studio.ALERT
            null -> if ((shown as? MenuCard.Area)?.area == PhysicalLimitation.HEART) Studio.ALERT else Studio.ACCENT
        }
        canvas.onCard(bounds, color, if (shown == MenuCard.Guest || shown == MenuCard.Back) Studio.HAIRLINE else color, focus, progress) {
            val words = cardWords.getOrPut(shown) { Studio.Paragraph(if (shown.title.length > LONG_TITLE) 46f else 68f, Studio.Weight.SEMIBOLD, 1.15f, 1f) }
            val width = (bounds.width() - 80f).toInt()
            val height = words.layout(shown.title, width, alignment = Layout.Alignment.ALIGN_CENTER).height
            words.draw(canvas, shown.title, bounds.left + 40f, bounds.centerY() - height / 2f, width, Studio.TEXT, alignment = Layout.Alignment.ALIGN_CENTER)
        }
    }

    private val cardWords = mutableMapOf<MenuCard, Studio.Paragraph>()

    private fun drawGridCard(canvas: Canvas, engine: GameEngine, kind: GameKind, bounds: RectF, focus: Boolean, progress: Float) {
        val rtl = AppLocale.isPersian
        canvas.onCard(bounds, Studio.ACCENT, Studio.HAIRLINE, focus, progress) {
            val artW = 250f
            val artL = if (rtl) bounds.right - 16f - artW else bounds.left + 16f
            imageDst.set(artL, bounds.top + 16f, artL + artW, bounds.bottom - 16f - PEOPLE_BADGE - 10f)
            drawIllustration(canvas, kind, imageDst, 18f)
            Studio.peopleBadge(canvas, kind.playerLimit(engine.settings.maxPlayers), artL, imageDst.bottom + 10f, artL + artW, PEOPLE_BADGE)

            val textL = if (rtl) bounds.left + 32f else imageDst.right + 32f
            val textR = if (rtl) imageDst.left - 32f else bounds.right - 32f
            val x = if (rtl) textR else textL
            val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            val width = textR - textL
            val eyebrow = if (engine.menuView == MenuView.YOGA_LEVELS) kind.yogaLevel ?: kind.category else kind.category
            Studio.eyebrow(canvas, eyebrow, x, bounds.top + 62f, Studio.ACCENT, 19f, align)
            Studio.text(canvas, kind.title, x, bounds.top + 114f, Studio.fit(kind.title, width, 42f, 30f), Studio.TEXT, Studio.Weight.SEMIBOLD, align)
            cardDescriptions.getOrPut(kind) { Studio.Paragraph(24f, Studio.Weight.REGULAR, 1.22f) }
                .draw(canvas, kind.description, textL, bounds.top + 140f, width.toInt(), Studio.TEXT_MUTED, maxLines = 3)
            Studio.text(canvas, sessionMeta(engine, kind), x, bounds.bottom - 30f, 22f, Studio.TEXT_FAINT, Studio.Weight.MEDIUM, align, maxWidth = width)
        }
    }

    private val yogaGroupDescription = Studio.Paragraph(24f, Studio.Weight.REGULAR, 1.22f)

    private fun drawYogaGroupCard(canvas: Canvas, engine: GameEngine, group: MenuCard.YogaGroup, bounds: RectF, focus: Boolean, progress: Float) {
        val rtl = AppLocale.isPersian
        val levels = group.levels
        canvas.onCard(bounds, Studio.ACCENT, Studio.HAIRLINE, focus, progress) {
            val artW = 250f
            val artL = if (rtl) bounds.right - 16f - artW else bounds.left + 16f
            imageDst.set(artL, bounds.top + 16f, artL + artW, bounds.bottom - 16f - PEOPLE_BADGE - 10f)
            drawIllustration(canvas, levels.first(), imageDst, 18f)
            val limit = group.playerLimit(engine.settings.maxPlayers)
            Studio.peopleBadge(canvas, limit, artL, imageDst.bottom + 10f, artL + artW, PEOPLE_BADGE)

            val textL = if (rtl) bounds.left + 32f else imageDst.right + 32f
            val textR = if (rtl) imageDst.left - 32f else bounds.right - 32f
            val x = if (rtl) textR else textL
            val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            val width = textR - textL
            Studio.eyebrow(canvas, tr("${levels.size} levels", "${AppLocale.num(levels.size)} سطح"), x, bounds.top + 62f, Studio.ACCENT, 19f, align)
            Studio.text(canvas, group.title, x, bounds.top + 114f, Studio.fit(group.title, width, 42f, 30f), Studio.TEXT, Studio.Weight.SEMIBOLD, align)
            val summary = group.summary
            yogaGroupDescription.draw(canvas, summary, textL, bounds.top + 140f, width.toInt(), Studio.TEXT_MUTED, maxLines = 3)
            val rounds = levels.sumOf { engine.progress.statsFor(it).roundsPlayed }
            val meta = if (rounds > 0) {
                tr("Choose level · Completed $rounds×", "انتخاب سطح · ${AppLocale.num(rounds)} بار انجام شده")
            } else {
                tr("Choose your level", "انتخاب سطح")
            }
            Studio.text(canvas, meta, x, bounds.bottom - 30f, 22f, Studio.TEXT_FAINT, Studio.Weight.MEDIUM, align, maxWidth = width)
        }
    }

    /** The session's length and how often it has been completed, e.g. "15 min · Completed 3×". */
    private fun sessionMeta(engine: GameEngine, kind: GameKind): String {
        val time = engine.menuMinutes(kind)
        val base = if (kind.isYoga) kind.minutes(engine.settings, engine.coachMemory) else null
        val length = when {
            time == null -> tr("Self-paced", "با سرعت خودتان")
            base != null && time > base -> tr("≈ $time min with coaching", "با توضیحات مربی حدود ${AppLocale.num(time)} دقیقه")
            else -> minutesText(time)
        }
        val rounds = engine.progress.statsFor(kind).roundsPlayed
        return if (rounds > 0) tr("$length · Completed $rounds×", "$length · ${AppLocale.num(rounds)} بار انجام شده") else length
    }

    private fun minutesText(minutes: Int) = tr("$minutes min", "${AppLocale.num(minutes)} دقیقه")

    /** The session's illustration. It stands still, so it is drawn once and then shown as a picture, until the coach's look changes. */
    @Suppress("DEPRECATION")
    private fun drawIllustration(canvas: Canvas, kind: GameKind, dst: RectF, corner: Float) {
        if (DemoFigure.loading) {
            paintIllustration(canvas, kind, dst, corner)
            return
        }
        canvas.getMatrix(pictureMatrix)
        // In half steps, so a card that grows a little under the pointer keeps its picture.
        val density = ceil(pictureMatrix.mapRadius(1f) * 2f - 0.01f).coerceIn(1f, 8f) / 2f
        val key = Picture(kind, dst.width(), dst.height(), density, DemoFigure.look)
        val picture = pictures.getOrPut(key) {
            createBitmap(ceil(dst.width() * density).toInt(), ceil(dst.height() * density).toInt()).also { bitmap ->
                val whole = RectF(0f, 0f, dst.width(), dst.height())
                Canvas(bitmap).apply { scale(density, density) }.let { paintIllustration(it, kind, whole, corner) }
            }
        }
        canvas.drawBitmap(picture, null, dst, picturePaint)
    }

    /** What an illustration depends on. */
    private data class Picture(val kind: GameKind, val width: Float, val height: Float, val density: Float, val look: Any)

    private val pictures = object : LinkedHashMap<Picture, Bitmap>(PICTURES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Picture, Bitmap>) = size > PICTURES
    }
    private val pictureMatrix = Matrix()
    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** The demonstration figure in the session's signature pose on a quiet stage. */
    private fun paintIllustration(canvas: Canvas, kind: GameKind, dst: RectF, corner: Float) {
        DemoFigure.shoes = kind.shoes
        Studio.roundRect(canvas, dst.left, dst.top, dst.right, dst.bottom, corner, 0x0DFFFFFF)
        // A whole figure would show the hands too small to tell what the session is about.
        val hands = when (kind) {
            GameKind.HAND_CARE -> HandDemos.of(DeskExercise.SPREAD_AND_CLASP, 0L)
            GameKind.BARBER_HANDS -> HandDemos.of(DeskExercise.HAND_SWAY, 0L)
            else -> null
        }
        if (hands != null && DemoFigure.showsHands) {
            handStage.draw(canvas, hands, hands.holding(0), dst.left, dst.top, dst.right, dst.bottom, 0f, corner)
            return
        }
        paint.color = 0x0DFFFFFF
        val scale = dst.height() / 4.6f
        val cx = dst.centerX()
        val cy = dst.centerY() + scale * 0.1f
        canvas.drawCircle(cx, cy - scale * 0.2f, minOf(dst.width(), dst.height()) * 0.36f, paint)
        Studio.roundRect(canvas, cx - dst.width() * 0.32f, cy + scale * 1.83f, cx + dst.width() * 0.32f, cy + scale * 1.83f + 3f, 1.5f, Studio.HAIRLINE)
        // A lying body is longer than the picture is wide: it shrinks to fit, still resting on the same floor line.
        val pose = signaturePose(kind)
        val reach = if (pose.onFloor) pose.reachAt(1f) else null
        val fitted = if (reach == null) scale else minOf(scale, dst.width() * LYING_FILL / (reach.endInclusive - reach.start))
        val x = if (reach == null) cx else cx - (reach.start + reach.endInclusive) / 2f * fitted
        illustrationClip.rewind()
        illustrationClip.addRoundRect(dst, corner, corner, Path.Direction.CW)
        canvas.withClip(illustrationClip) { pose.draw(this, figureShapes, x, cy + PoseGuide.FLOOR * (scale - fitted), fitted, Studio.FIGURE) }
    }

    private fun signaturePose(kind: GameKind): PoseGuide = when (kind) {
        GameKind.YOGA_TRAINER -> PoseGuide.TREE
        GameKind.YOGA_FLOW -> PoseGuide.WARRIOR
        GameKind.MORNING_WORKOUT -> PoseGuide.VICTORY_STAR
        GameKind.DESK_RELIEF -> DeskReliefGuides.WRIST_PRAYER
        GameKind.HAND_CARE -> HandGuides.SPREAD_HANDS
        GameKind.BARBER_HANDS -> HandGuides.SWING_UP
        GameKind.KNEE_CARE -> KneeCareGuides.LEG_RAISE_UP
        GameKind.FULL_BODY_BURN -> CircuitPoses.PLANK
        GameKind.LOW_IMPACT_CARDIO -> CircuitPoses.HOOK_KNEE
        GameKind.BACK_CORE -> CircuitPoses.BIRD_DOG
        GameKind.HEART_HEALTH -> CircuitPoses.VICTORY_UP
        GameKind.NECK_CARE -> CareGuides.NERVE_FLOSS.end
        GameKind.DISC_CARE -> CareGuides.FULL_PRESS_UP.end
        GameKind.VEIN_CARE -> CareGuides.LEGS_UP_WALL.start
        GameKind.BODY_STRETCH -> StretchGuides.KNEELING_LUNGE.end
        GameKind.ADVANCED_YOGA -> AdvancedYogaGuides.WARRIOR_THREE.end
    }

    private fun drawHeader(canvas: Canvas, engine: GameEngine, subtitle: String) {
        val rtl = AppLocale.isPersian
        val startX = if (rtl) GameSpace.WIDTH - MenuGrid.LEFT else MenuGrid.LEFT
        val endX = if (rtl) MenuGrid.LEFT else GameSpace.WIDTH - MenuGrid.LEFT
        val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        Studio.text(canvas, tr("Active Trainer", "مربی فعال"), startX, 118f, 56f, Studio.TEXT, Studio.Weight.DISPLAY, align)
        Studio.text(canvas, subtitle, startX, 168f, 28f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, align)
        val total = GameKind.entries.sumOf { engine.progress.statsFor(it).roundsPlayed }
        if (total > 0) {
            val label = tr(if (total == 1) "1 session completed" else "$total sessions completed", "${AppLocale.num(total)} جلسه انجام شده")
            Studio.chip(canvas, label, endX, 78f, Studio.TEXT, 0x1FFFFFFF, 22f, 48f, Studio.ACCENT, alignEnd = !rtl)
        }
    }

    private fun drawStatusLine(canvas: Canvas, cue: MainMenuCue, baseline: Float) {
        val width = Studio.measure(cue.text, 28f, Studio.Weight.MEDIUM)
        val left = 960f - width / 2f
        Studio.dot(canvas, if (AppLocale.isPersian) left + width + 22f else left - 22f, baseline - 10f, 7f, cue.dotColor)
        Studio.text(canvas, cue.text, 960f, baseline, 28f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, Paint.Align.CENTER)
    }

    /** Where the pointer is drawn: it glides to where the camera last saw the hand, which is seen less often than drawn. */
    private var pointerAt: Point? = null
    private var pointerMs = 0L

    /** The hand's pointer; hollow until holding it still counts. */
    private fun drawPointer(canvas: Canvas, pointer: MenuGridPointer, nowMs: Long) {
        val target = pointer.cursor
        val from = pointerAt
        val glide = 1f - exp(-(nowMs - pointerMs).coerceIn(0L, 100L) / POINTER_EASE_MS)
        val at = if (target == null || from == null) target else Point(from.x + (target.x - from.x) * glide, from.y + (target.y - from.y) * glide)
        pointerAt = at
        pointerMs = nowMs
        if (at == null) return
        paint.color = 0x66000000
        canvas.drawCircle(at.x, at.y + 4f, 34f, paint)
        paint.color = if (pointer.armed) Color.WHITE else 0x40FFFFFF
        canvas.drawCircle(at.x, at.y, 28f, paint)
        stroke.color = if (pointer.armed) accent else Color.WHITE
        stroke.strokeWidth = 7f
        canvas.drawCircle(at.x, at.y, 28f, stroke)
    }

    /** The hold ring: a bright line runs clockwise around the focused card as the point is held. */
    private fun drawRing(canvas: Canvas, bounds: RectF, color: Int, progress: Float) {
        ring.rewind()
        ring.addRoundRect(bounds.left - 8f, bounds.top - 8f, bounds.right + 8f, bounds.bottom + 8f, CARD_CORNER + 8f, CARD_CORNER + 8f, Path.Direction.CW)
        ringMeasure.setPath(ring, true)
        ringSegment.rewind()
        ringMeasure.getSegment(0f, ringMeasure.length * progress.coerceIn(0f, 1f), ringSegment, true)
        stroke.color = ColorUtils.blendARGB(color, Color.WHITE, 0.35f)
        stroke.strokeWidth = 10f
        canvas.drawPath(ringSegment, stroke)
    }

    private fun drawGridArrows(
        canvas: Canvas,
        nowMs: Long,
        activeScrollDir: Int = 0,
        scrollProgress: Float = 0f,
    ) {
        val pulse = 0.5f + 0.5f * sin((nowMs % 1600L) / 1600f * 2f * PI.toFloat())
        drawArrow(canvas, MenuGrid.LEFT_ARROW, -1, pulse, active = activeScrollDir < 0, progress = if (activeScrollDir < 0) scrollProgress else 0f)
        drawArrow(canvas, MenuGrid.RIGHT_ARROW, 1, pulse, active = activeScrollDir > 0, progress = if (activeScrollDir > 0) scrollProgress else 0f)
    }

    private fun drawArrow(
        canvas: Canvas,
        bounds: RectF,
        direction: Int,
        pulse: Float,
        active: Boolean = false,
        progress: Float = 0f,
    ) {
        val cx = bounds.centerX() + direction * pulse * (if (active) 3f else 6f)
        val cy = bounds.centerY()
        val radius = if (active) 48f else 42f
        if (active) {
            paint.color = ColorUtils.setAlphaComponent(accent, 90)
            canvas.drawCircle(cx, cy, radius + 12f, paint)
        }
        paint.color = if (active) 0xF01C3A66.toInt() else ColorUtils.setAlphaComponent(0xFF16264A.toInt(), 225)
        canvas.drawCircle(cx, cy, radius, paint)
        stroke.color = if (active) Color.WHITE else ColorUtils.setAlphaComponent(accent, (150 + pulse * 105).toInt())
        stroke.strokeWidth = if (active) 4f else 3f
        canvas.drawCircle(cx, cy, radius, stroke)
        if (active && progress > 0f) {
            ArcadeArt.drawArcRing(canvas, cx, cy, radius + 5f, 9f, progress, 0x33FFFFFF, Color.WHITE)
        }
        chevron.rewind()
        chevron.moveTo(cx - direction * 9f, cy - 18f)
        chevron.lineTo(cx + direction * 11f, cy)
        chevron.lineTo(cx - direction * 9f, cy + 18f)
        stroke.color = Color.WHITE
        stroke.strokeWidth = 8f
        canvas.drawPath(chevron, stroke)
        val armCaption = if (direction < 0) tr("LEFT", "چپ") else tr("RIGHT", "راست")
        val captionColor = if (active) Color.WHITE else accent
        ArcadeArt.drawOutlinedText(canvas, tr("HOLD", "نگه دار"), cx, cy + radius + 28f, 18f, captionColor, outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, armCaption, cx, cy + radius + 48f, 19f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawPageDots(canvas: Canvas, firstColumn: Int, total: Int) {
        val count = MenuGrid.columnCount(total)
        val activeStart = MenuGrid.wrappedColumn(firstColumn, total)
        val gap = 32f
        val start = 960f - (count - 1) * gap / 2f
        val y = MenuGrid.BOTTOM + 30f
        for (i in 0 until count) {
            val x = start + i * gap
            val visibleIndex = (i - activeStart).mod(count)
            when {
                visibleIndex == 1 -> {
                    paint.color = accent
                    canvas.drawRoundRect(x - 13f, y - 7f, x + 13f, y + 7f, 7f, 7f, paint)
                }
                visibleIndex < MenuGrid.VISIBLE_COLUMNS -> {
                    paint.color = ColorUtils.setAlphaComponent(accent, 200)
                    canvas.drawCircle(x, y, 7f, paint)
                }
                else -> {
                    paint.color = 0x667A93B8
                    canvas.drawCircle(x, y, 5.5f, paint)
                }
            }
        }
    }

    // ---- The person's own pages ----------------------------------------------------------------------------------

    private val personPhoto = Path()
    private val greetingNote = Studio.Paragraph(36f, Studio.Weight.REGULAR, 1.25f, 1.02f)
    private val feelingText = Studio.Paragraph(52f, Studio.Weight.SEMIBOLD, 1.2f, 1f)
    private val unwellText = Studio.Paragraph(60f, Studio.Weight.SEMIBOLD, 1.25f, 1.05f)

    /** The person's photo in a round frame, or their initials. */
    private fun drawPerson(canvas: Canvas, profile: UserProfile, cx: Float, cy: Float, radius: Float) {
        val photo = context?.app?.photos?.load(profile.photo)
        paint.color = ColorUtils.setAlphaComponent(profile.avatarColor, 56)
        canvas.drawCircle(cx, cy, radius, paint)
        if (photo != null) {
            personPhoto.rewind()
            personPhoto.addCircle(cx, cy, radius, Path.Direction.CW)
            imageDst.set(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.withClip(personPhoto) { drawBitmap(photo, null, imageDst, picturePaint) }
        } else {
            Studio.text(canvas, profile.initials, cx, cy + radius * 0.24f, radius * 0.65f, profile.avatarColor, Studio.Weight.DISPLAY, Paint.Align.CENTER)
        }
        stroke.color = profile.avatarColor
        stroke.strokeWidth = maxOf(4f, radius * 0.03f)
        canvas.drawCircle(cx, cy, radius, stroke)
    }

    /** The start page: who trains, what is planned for them today, and how to start. */
    private fun drawHome(canvas: Canvas, engine: GameEngine) {
        val person = engine.trainer?.repository?.activeProfile ?: return
        val plan = engine.todayPlan ?: return
        val rtl = AppLocale.isPersian
        val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        val radius = 260f
        val photoX = if (rtl) GameSpace.WIDTH - 120f - radius else 120f + radius
        drawPerson(canvas, person, photoX, 430f, radius)

        val x = if (rtl) photoX - radius - 90f else photoX + radius + 90f
        val left = if (rtl) 120f else x
        val width = if (rtl) x - left else GameSpace.WIDTH - 120f - x
        val hello = tr("Hello ${person.name}", "سلام ${person.name}")
        Studio.text(canvas, hello, x, 250f, Studio.fit(hello, width, 104f, 60f, Studio.Weight.DISPLAY), Studio.TEXT, Studio.Weight.DISPLAY, align, maxWidth = width)
        if (person.needsDoctor) {
            greetingNote.draw(
                canvas, tr("Your heart programme is ready. It starts once a doctor allows it; that is recorded in your profile on the phone.",
                    "برنامهٔ قلبت آماده است. بعد از اجازهٔ پزشک شروع می‌شود؛ این اجازه در پروفایل تو روی گوشی ثبت می‌شود."),
                left, 330f, width.toInt(), Studio.WARN,
            )
        } else {
            val today = if (plan.steps.isEmpty()) plan.title else tr("Today: about ${plan.estimatedMinutes} min", "تمرین امروز: حدود ${AppLocale.num(plan.estimatedMinutes)} دقیقه")
            Studio.text(canvas, today, x, 350f, Studio.fit(today, width, 60f, 40f), Studio.ACCENT, Studio.Weight.SEMIBOLD, align)
            Studio.text(canvas, plan.focusSummary, x, 420f, Studio.fit(plan.focusSummary, width, 38f, 28f), Studio.TEXT, Studio.Weight.MEDIUM, align, maxWidth = width)
            val news = engine.trainer.lastAdaptation.value?.adaptationNote?.takeIf { it.isNotBlank() }
            greetingNote.draw(canvas, (listOfNotNull(news) + plan.coachNotes).joinToString("\n"), left, 460f, width.toInt(), Studio.TEXT_MUTED, maxLines = 4)
        }
        val week = engine.daysThisWeek
        val done = tr("This week: $week of ${person.daysPerWeek}", "این هفته: ${AppLocale.num(week)} از ${AppLocale.num(person.daysPerWeek)} جلسه")
        Studio.chip(canvas, done, x, 690f, Studio.TEXT, 0x1FFFFFFF, 34f, 72f, if (week >= person.daysPerWeek) Studio.GOOD else Studio.ACCENT, alignEnd = rtl)

        bigControl(canvas, HOME_SESSIONS, tr("‹  Other sessions", "تمرین‌های دیگر  ›"), tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, engine)
        if (!person.needsDoctor) {
            bigControl(canvas, HOME_START, if (plan.steps.isEmpty()) plan.title else tr("Start", "شروع"), tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, engine, main = true)
        }
        bigControl(canvas, HOME_PROGRESS, tr("My progress  ›", "‹  پیشرفت من"), tr("Right arm out", "دست راست به کنار"), MenuGesture.NEXT, engine)
        drawGuidance(canvas, engine)
    }

    /** The minutes trained in each of the last weeks, and the week that runs now. */
    private fun drawProgress(canvas: Canvas, engine: GameEngine) {
        val person = engine.trainer?.repository?.activeProfile ?: return
        val weeks = engine.weeks
        val now = weeks.lastOrNull() ?: return
        Studio.text(canvas, tr("My progress", "پیشرفت من"), 960f, 170f, 84f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER)
        val summary = tr(
            "This week: ${now.days} of ${person.daysPerWeek} days · ${now.minutes} min",
            "این هفته: ${AppLocale.num(now.days)} از ${AppLocale.num(person.daysPerWeek)} روز · ${AppLocale.num(now.minutes)} دقیقه",
        )
        Studio.text(canvas, summary, 960f, 250f, 44f, if (now.days >= person.daysPerWeek) Studio.GOOD else Studio.ACCENT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER)

        val top = weeks.maxOf { it.minutes }.coerceAtLeast(1)
        val pitch = (GameSpace.WIDTH - 2 * CHART_LEFT) / weeks.size
        val bar = minOf(pitch * 0.6f, 110f)
        Studio.roundRect(canvas, CHART_LEFT, CHART_BOTTOM, GameSpace.WIDTH - CHART_LEFT, CHART_BOTTOM + 3f, 1.5f, Studio.HAIRLINE)
        weeks.forEachIndexed { i, week ->
            // Time runs the way the language is read.
            val x = CHART_LEFT + (if (AppLocale.isPersian) weeks.lastIndex - i else i) * pitch + pitch / 2f
            val height = (CHART_BOTTOM - CHART_TOP) * week.minutes / top
            val current = i == weeks.lastIndex
            if (week.minutes > 0) {
                Studio.roundRect(canvas, x - bar / 2f, CHART_BOTTOM - maxOf(height, 10f), x + bar / 2f, CHART_BOTTOM, 8f, if (current) Studio.ACCENT else 0x73C8F04B)
                Studio.text(canvas, AppLocale.num(week.minutes), x, CHART_BOTTOM - height - 18f, 34f, Studio.TEXT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER, tabular = true)
            }
            val date = AppLocale.digits(week.start.format(if (AppLocale.isPersian) PERSIAN_DAY else ENGLISH_DAY))
            Studio.text(canvas, if (current) tr("This week", "این هفته") else date, x, CHART_BOTTOM + 48f, 28f, if (current) Studio.TEXT else Studio.TEXT_MUTED, Studio.Weight.MEDIUM, Paint.Align.CENTER)
        }
        bigControl(canvas, PERSON_FIRST_CTRL, tr("‹  Back", "بازگشت  ›"), tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, engine)
        drawGuidance(canvas, engine)
    }

    /** Asks how a heart patient feels; what they answer decides whether there is any exercise today. */
    private fun drawFeeling(canvas: Canvas, engine: GameEngine) {
        val question = tr("How do you feel?", "حالت چطور است؟")
        Studio.text(canvas, question, 960f, 220f, 100f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER)
        answer(
            canvas, FEELING_BAD, tr("Not well", "خوب نیستم"), tr("Chest pain, a racing heart, dizziness or trouble breathing", "درد سینه، تپش قلب، سرگیجه یا تنگی نفس دارم"),
            tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, Studio.WARN, engine,
        )
        answer(canvas, FEELING_WELL, tr("Well", "خوبم"), null, tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, Studio.GOOD, engine)
        drawGuidance(canvas, engine)
    }

    private fun answer(canvas: Canvas, bounds: RectF, title: String, details: String?, instruction: String, command: MenuGesture, color: Int, engine: GameEngine) {
        val gestures = engine.menuGestures
        val active = gestures.active == command
        Studio.panel(
            canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, Studio.RADIUS,
            color = if (active) Studio.SURFACE_RAISED else Studio.SURFACE_SOLID, border = color, borderWidth = if (active) 8f else 4f,
        )
        Studio.text(canvas, title, bounds.centerX(), bounds.top + if (details == null) 300f else 170f, 110f, color, Studio.Weight.DISPLAY, Paint.Align.CENTER)
        if (details != null) {
            feelingText.draw(canvas, details, bounds.left + 50f, bounds.top + 250f, (bounds.width() - 100f).toInt(), Studio.TEXT, alignment = Layout.Alignment.ALIGN_CENTER)
        }
        Studio.text(canvas, instruction, bounds.centerX(), bounds.bottom - 80f, 46f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, Paint.Align.CENTER)
        if (active && gestures.progress > 0f) {
            Studio.bar(canvas, bounds.left + 32f, bounds.bottom - 36f, bounds.right - 32f, gestures.progress, color, 14f)
        }
    }

    private fun drawUnwell(canvas: Canvas, engine: GameEngine) {
        Studio.text(canvas, tr("Rest today", "امروز استراحت کن"), 960f, 220f, 100f, Studio.TEXT, Studio.Weight.DISPLAY, Paint.Align.CENTER)
        val phone = engine.trainer?.repository?.activeProfile?.emergencyPhone
        val advice = tr("Sit down and tell someone how you feel.\nIf your chest hurts or you can't breathe well, call emergency now.",
            "بنشین و به کسی بگو چه حالی داری.\nاگر سینه‌ات درد می‌کند یا نفست تنگ است، همین حالا به اورژانس زنگ بزن.")
        val bottom = unwellText.draw(canvas, advice, 180f, 300f, 1560, Studio.TEXT, alignment = Layout.Alignment.ALIGN_CENTER)
        if (phone != null) Studio.text(canvas, phone, 960f, bottom + 150f, 130f, Studio.WARN, Studio.Weight.DISPLAY, Paint.Align.CENTER)
        bigControl(canvas, PERSON_FIRST_CTRL, tr("‹  Back", "بازگشت  ›"), tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, engine)
    }

    /** What keeps the person from being understood, if anything. */
    private fun drawGuidance(canvas: Canvas, engine: GameEngine) {
        val gestures = engine.menuGestures
        val controller = engine.players.firstOrNull { it.trackId == gestures.playerSlot }?.slot
        if (controller == null || !gestures.armed) drawStatusLine(canvas, mainMenuStatusCue(engine.players.size, controller, gestures.armed), 1056f)
    }

    /** A control to read from across the room; [main] is the one to go for. */
    private fun bigControl(canvas: Canvas, bounds: RectF, action: String, instruction: String, command: MenuGesture, engine: GameEngine, main: Boolean = false) {
        val gestures = engine.menuGestures
        val active = gestures.active == command
        Studio.panel(
            canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, Studio.RADIUS,
            color = if (active) Studio.SURFACE_RAISED else Studio.SURFACE_SOLID,
            border = if (active || main) Studio.ACCENT else Studio.HAIRLINE,
            borderWidth = if (active) 6f else if (main) 4f else 1.5f,
        )
        val width = bounds.width() - 60f
        label(canvas, action, bounds.centerX(), bounds.top + 88f, Studio.fit(action, width, 64f, 40f))
        label(canvas, instruction, bounds.centerX(), bounds.top + 150f, Studio.fit(instruction, width, 38f, 28f), Studio.TEXT_MUTED)
        if (active && gestures.progress > 0f) {
            Studio.bar(canvas, bounds.left + 32f, bounds.bottom - 24f, bounds.right - 32f, gestures.progress, accent, 12f)
        }
    }

    // ---- One game's page -----------------------------------------------------------------------------------------

    private fun drawDetailBackdrop(canvas: Canvas, @Suppress("UNUSED_PARAMETER") engine: GameEngine) {
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, gridBackdrop)
    }

    private fun drawGameDetail(canvas: Canvas, engine: GameEngine, selected: GameKind) {
        val rtl = AppLocale.isPersian
        val l = DETAIL_CARD.left
        val t = DETAIL_CARD.top
        val r = DETAIL_CARD.right
        val b = DETAIL_CARD.bottom
        Studio.panel(canvas, l, t, r, b, Studio.RADIUS, color = Studio.SURFACE_SOLID)

        // The session's illustration, large, on the leading side.
        imageDst.set(detailPreview(rtl))
        drawIllustration(canvas, selected, imageDst, 22f)
        val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        Studio.text(canvas, sessionMeta(engine, selected), if (rtl) imageDst.right else imageDst.left, imageDst.bottom + 62f, 28f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, align)

        // The facts column: category and who can take part, then the title and what you do.
        val infoL = if (rtl) l + 40f else imageDst.right + 56f
        val infoR = if (rtl) imageDst.left - 56f else r - 40f
        val x = if (rtl) infoR else infoL
        var chipX = x
        chipX = Studio.chip(canvas, selected.category, chipX, t + 44f, Studio.TEXT, 0x1FFFFFFF, 22f, PEOPLE_BADGE, alignEnd = rtl) + if (rtl) -12f else 12f
        val badgeL = if (rtl) chipX - DETAIL_BADGE else chipX
        Studio.peopleBadge(canvas, selected.playerLimit(engine.settings.maxPlayers), badgeL, t + 44f, badgeL + DETAIL_BADGE, PEOPLE_BADGE)
        val titleSize = Studio.fit(selected.title, infoR - infoL, 72f, 48f, Studio.Weight.DISPLAY)
        Studio.text(canvas, selected.title, x, t + 196f, titleSize, Studio.TEXT, Studio.Weight.DISPLAY, align)
        detailDescription.draw(canvas, selected.description, infoL, t + 236f, (infoR - infoL).toInt(), Studio.TEXT_MUTED, maxLines = 6)
    }

    // ---- Controls ------------------------------------------------------------------------------------------------

    private fun control(
        canvas: Canvas, bounds: RectF, action: String, instruction: String, command: MenuGesture,
        gestures: MenuGestures, suspended: Boolean,
    ) {
        val active = !suspended && gestures.active == command
        val center = bounds.centerX()
        Studio.panel(
            canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, Studio.RADIUS,
            color = if (active) Studio.SURFACE_RAISED else Studio.SURFACE_SOLID,
            border = if (active) Studio.ACCENT else Studio.HAIRLINE,
            borderWidth = if (active) 3f else 1.5f,
        )
        label(canvas, action, center, bounds.top + 62f, 40f)
        label(canvas, instruction, center, bounds.top + 104f, 26f, Studio.TEXT_MUTED)
        if (active && gestures.progress > 0f) {
            val width = (bounds.width() - 56f) * gestures.progress
            rect(canvas, accent, bounds.left + 28f, bounds.bottom - 20f, bounds.left + 28f + width, bounds.bottom - 11f, 4.5f)
        }
    }

    private fun rect(canvas: Canvas, color: Int, left: Float, top: Float, right: Float, bottom: Float, corner: Float) {
        paint.color = color
        canvas.drawRoundRect(left, top, right, bottom, corner, corner, paint)
    }

    private fun label(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int = Studio.TEXT) =
        Studio.text(canvas, value, x, y, size, color, Studio.Weight.SEMIBOLD, Paint.Align.CENTER)

    companion object {
        const val ANIM_DURATION_MS = 260L
        /** How quickly the grid catches up with a swipe: the time constant of its ease, in ms. */
        const val SCROLL_EASE_MS = 90f

        /** The same for the hand's pointer. */
        const val POINTER_EASE_MS = 45f
        const val CARD_CORNER = 24f

        /** How tall the badge with the number of people is, and how wide on a session's own page. */
        const val PEOPLE_BADGE = 50f
        const val DETAIL_BADGE = 260f

        /** Illustrations kept: every session on screen with its neighbours, and a session's own page. */
        const val PICTURES = 16
        /** How much the focused card grows: 60% at once, the rest as the hold ring fills. */
        const val FOCUS_GROW = 0.07f

        /** The share of a picture's width a lying figure takes at most. */
        const val LYING_FILL = 0.88f

        val PREV_CARD = RectF(38f, 210f, 330f, 675f)
        val NEXT_CARD = RectF(1590f, 210f, 1882f, 675f)
        val RESTART_CTRL = RectF(1588f, 48f, 1872f, 126f)
        val GAME_CARD = RectF(368f, 152f, 1552f, 746f)

        /** The two answers on a person's own pages: with the left arm out, and with a raised hand. */
        val FEELING_BAD = RectF(120f, 320f, 920f, 1000f)
        val FEELING_WELL = RectF(1000f, 320f, 1800f, 1000f)
        val PERSON_FIRST_CTRL = RectF(120f, 800f, 920f, 1000f)

        /** Three controls in a row stand where the hand goes: the left arm out, a hand up, the right arm out. */
        val HOME_SESSIONS = RectF(120f, 820f, 653f, 1000f)
        val HOME_START = RectF(693f, 820f, 1227f, 1000f)
        val HOME_PROGRESS = RectF(1267f, 820f, 1800f, 1000f)

        const val CHART_LEFT = 160f
        const val CHART_TOP = 350f
        const val CHART_BOTTOM = 700f
        private val PERSIAN_DAY = DateTimeFormatter.ofPattern("MM/dd", Locale.US)
        private val ENGLISH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)

        /** From how many letters on a card's words are set smaller. */
        const val LONG_TITLE = 24

        val DETAIL_CARD = RectF(96f, 120f, 1824f, 790f)
        private val preview = RectF(136f, 160f, 1036f, 666.25f)
        private val mirroredPreview = RectF(GameSpace.WIDTH - preview.right, preview.top, GameSpace.WIDTH - preview.left, preview.bottom)
        fun detailPreview(rtl: Boolean) = if (rtl) mirroredPreview else preview
        val DETAIL_BACK_CTRL = RectF(300f, 855f, 864f, 1002f)
        val DETAIL_START_CTRL = RectF(1056f, 855f, 1620f, 1002f)
    }
}

internal data class MainMenuCue(
    val text: String,
    val textColor: Int,
    val dotColor: Int,
)

internal fun mainMenuStatusCue(
    playersDetected: Int,
    controllerSlot: Int?,
    armed: Boolean,
): MainMenuCue = when {
    playersDetected <= 0 -> MainMenuCue(
        text = tr("No body detected — step in front of the camera", "بدنی دیده نشد — جلوی دوربین بایستید"),
        textColor = 0xFFFDE68A.toInt(),
        dotColor = 0xFFFBBF24.toInt(),
    )
    controllerSlot == null -> MainMenuCue(
        text = tr("Body detected — step into the center to use gestures", "بدن شما دیده شد — برای کنترل حرکتی وسط کادر بایستید"),
        textColor = 0xFFA9E5FF.toInt(),
        dotColor = 0xFF38BDF8.toInt(),
    )
    !armed -> {
        val playerColor = Palette.player(controllerSlot)
        MainMenuCue(
            text = tr("Lower your hands before choosing", "پیش از انتخاب، دست‌ها را پایین بیاورید"),
            textColor = playerColor,
            dotColor = playerColor,
        )
    }
    else -> MainMenuCue(
        text = tr("Raise one hand to start · Left arm out to go back", "برای شروع یک دست را بالا ببر · برای بازگشت دست چپ را به کنار ببر"),
        textColor = Color.WHITE,
        dotColor = 0xFF4ADE80.toInt(),
    )
}

/** The line under the session grid: what to do next. */
internal fun gridStatusCue(
    playersDetected: Int,
    hasController: Boolean,
    armed: Boolean,
    pointing: String?,
    scrollDirection: Int = 0,
    scrolls: Boolean = true,
): MainMenuCue = when {
    playersDetected <= 0 && !hasController -> MainMenuCue(
        tr("Step in front of the camera to choose", "برای انتخاب، جلوی دوربین بایستید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !hasController -> MainMenuCue(
        tr("Step into the middle to choose", "برای انتخاب، وسط کادر بایستید"),
        0xFFA9E5FF.toInt(), 0xFF38BDF8.toInt(),
    )
    !armed && pointing != null -> MainMenuCue(
        tr("Lower your hands or point to another card", "دست‌ها را پایین بیاورید یا به کارت دیگری اشاره کنید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !armed -> MainMenuCue(
        tr("Lower your hands, then point at a card", "دست‌ها را پایین بیاورید، سپس به یک کارت اشاره کنید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    scrollDirection < 0 -> MainMenuCue(
        tr("Keep holding left arm out to scroll left", "دست چپ را باز نگه دارید تا صفحه به چپ برود"),
        0xFFA9E5FF.toInt(), 0xFF38BDF8.toInt(),
    )
    scrollDirection > 0 -> MainMenuCue(
        tr("Keep holding right arm out to scroll right", "دست راست را باز نگه دارید تا صفحه به راست برود"),
        0xFFA9E5FF.toInt(), 0xFF38BDF8.toInt(),
    )
    pointing != null -> MainMenuCue(
        tr("Hold still to choose “$pointing”", "دست را نگه دارید تا «$pointing» انتخاب شود"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
    !scrolls -> MainMenuCue(
        tr("Raise a hand and hold the pointer on a card", "دست را بالا بیاورید و نشانگر را روی یک کارت نگه دارید"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
    else -> MainMenuCue(
        tr("Raise a hand and hold the pointer on a card · Arm straight out to the side to scroll", "دست را بالا بیاورید و نشانگر را روی یک کارت نگه دارید · برای ورق زدن، دست را صاف به کنار باز کنید"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
}
