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
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import com.activetrainer.app
import com.activetrainer.game.motion.DeskReliefGuides
import com.activetrainer.game.motion.KneeCareGuides
import com.activetrainer.game.motion.PartyCanvas
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.settings.GameDifficulty
import kotlin.math.PI
import kotlin.math.abs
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
    private val detailDescription = Studio.Paragraph(32f, Studio.Weight.REGULAR, 1.3f)
    private val figureShapes = PartyCanvas()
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
        engine.difficultySelection?.let {
            drawDifficultyPicker(canvas, engine, engine.selectedGame, it)
            return
        }
        if (engine.gridActive) {
            drawGrid(canvas, engine)
            return
        }
        gridScroll = Float.NaN
        val selected = engine.selectedGame
        val replay = engine.game?.roundFinished == true
        val gestures = engine.menuGestures

        val slideOffsetX = detailSlide(selected)
        if (!replay) {
            drawDetailBackdrop(canvas, engine)
            canvas.withTranslation(slideOffsetX, 0f) { drawGameDetail(this, engine, selected) }
        }
        val controller = engine.players.firstOrNull { it.trackId == gestures.playerSlot }?.slot
        val cue = mainMenuStatusCue(engine.players.size, controller, gestures.armed)
        drawStatusLine(canvas, cue, 828f)
        val startLabel = if (replay) tr("Start again", "شروع مجدد") else tr("Choose intensity ›", "انتخاب شدت ›")
        control(canvas, DETAIL_BACK_CTRL, tr("‹  All sessions", "‹  همه تمرین‌ها"), tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, engine.menuSuspended)
        control(canvas, DETAIL_START_CTRL, startLabel, tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, engine.menuSuspended)
    }

    /** Slides the game page in from the side when the phone flips to the previous or next game. */
    private fun detailSlide(selected: GameKind): Float {
        val nowMs = SystemClock.uptimeMillis()
        val prevSelected = lastSelected
        if (prevSelected == null) {
            lastSelected = selected
        } else if (prevSelected != selected) {
            animDir = when {
                prevSelected.next == selected -> 1
                prevSelected.previous == selected -> -1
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

    fun gameAtPoint(x: Float, y: Float, firstColumn: Int): GameKind? =
        MenuGrid.gameAtPoint(if (gridScroll.isNaN()) firstColumn.toFloat() else gridScroll, x, y)

    private fun drawGrid(canvas: Canvas, engine: GameEngine) {
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, gridBackdrop)
        drawHeader(canvas, engine, tr("Choose a session", "یک جلسه انتخاب کنید"))

        val target = engine.gridFirstColumn.toFloat()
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
        val focusColumn = focusCell?.let { engine.gridFirstColumn + it % MenuGrid.VISIBLE_COLUMNS }
        val focusRow = focusCell?.let { it / MenuGrid.VISIBLE_COLUMNS }
        val focused = focusCell?.let { MenuGrid.gameInCell(engine.gridFirstColumn, it) }
        val firstDrawn = floor(gridScroll).toInt() - 1
        canvas.withSave {
            // Cards slide in and out under the side margins rather than over the arrows.
            clipRect(MenuGrid.LEFT - 30f, 0f, GameSpace.WIDTH - MenuGrid.LEFT + 30f, GameSpace.HEIGHT)
            for (column in firstDrawn..firstDrawn + MenuGrid.VISIBLE_COLUMNS + 1) {
                for (row in 0 until MenuGrid.ROWS) {
                    val kind = MenuGrid.gameAt(column, row) ?: continue
                    if (focused != null && column == focusColumn && row == focusRow) continue
                    MenuGrid.cardRect(column - gridScroll, row, card)
                    drawGridCard(this, engine, kind, card, focus = false, progress = 0f)
                }
            }
            // The focused card draws last so its grown edge and ring sit above its neighbours.
            if (focused != null && focusColumn != null && focusRow != null) {
                MenuGrid.cardRect(focusColumn - gridScroll, focusRow, card)
                drawGridCard(this, engine, focused, card, focus = true, progress = pointer.progress)
            }
        }
        if (focused != null) {
            pointer.hand?.let { drawAimBeam(canvas, it, card, focused.accentColor, engine.settings.mirrorView, nowMs) }
        } else if (activeScrollDir != 0) {
            val arrowBounds = if (activeScrollDir < 0) MenuGrid.LEFT_ARROW else MenuGrid.RIGHT_ARROW
            pointer.scrollHand?.let { drawAimBeam(canvas, it, arrowBounds, accent, engine.settings.mirrorView, nowMs) }
        }
        drawGridArrows(canvas, nowMs, activeScrollDir, if (activeScrollDir != 0) pointer.scrollProgress else 0f)
        drawPageDots(canvas, engine.gridFirstColumn)

        val cue = gridStatusCue(engine.players.size, pointer.controller != null, pointer.armed, focused, activeScrollDir)
        // With more sessions than fit, the page dots take the space under the grid and the status line moves below them.
        drawStatusLine(canvas, cue, if (MenuGrid.canScroll()) 1044f else 1008f)
    }

    private fun drawGridCard(canvas: Canvas, engine: GameEngine, kind: GameKind, bounds: RectF, focus: Boolean, progress: Float) {
        val rtl = AppLocale.isPersian
        canvas.withSave {
            if (focus) {
                val grow = 1f + FOCUS_GROW * (0.6f + 0.4f * progress)
                scale(grow, grow, bounds.centerX(), bounds.centerY())
            }
            Studio.panel(
                this, bounds.left, bounds.top, bounds.right, bounds.bottom, CARD_CORNER,
                color = if (focus) Studio.SURFACE_RAISED else Studio.SURFACE_SOLID,
                border = if (focus) Studio.ACCENT else Studio.HAIRLINE,
                borderWidth = if (focus) 3f else 1.5f,
            )
            val artW = 250f
            val artL = if (rtl) bounds.right - 16f - artW else bounds.left + 16f
            imageDst.set(artL, bounds.top + 16f, artL + artW, bounds.bottom - 16f)
            drawIllustration(this, kind, imageDst, 18f)

            val textL = if (rtl) bounds.left + 32f else imageDst.right + 32f
            val textR = if (rtl) imageDst.left - 32f else bounds.right - 32f
            val x = if (rtl) textR else textL
            val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            val width = textR - textL
            Studio.eyebrow(this, kind.category, x, bounds.top + 62f, Studio.ACCENT, 19f, align)
            Studio.text(this, kind.title, x, bounds.top + 114f, Studio.fit(kind.title, width, 42f, 30f), Studio.TEXT, Studio.Weight.SEMIBOLD, align)
            cardDescriptions.getOrPut(kind) { Studio.Paragraph(24f, Studio.Weight.REGULAR, 1.22f) }
                .draw(this, kind.description, textL, bounds.top + 140f, width.toInt(), Studio.TEXT_MUTED, maxLines = 3)
            Studio.text(this, sessionMeta(engine, kind), x, bounds.bottom - 30f, 22f, Studio.TEXT_FAINT, Studio.Weight.MEDIUM, align, maxWidth = width)
            if (focus && progress > 0f) drawRing(this, bounds, Studio.ACCENT, progress)
        }
    }

    /** The session's length and how often it has been completed, e.g. "15 min · Completed 3×". */
    private fun sessionMeta(engine: GameEngine, kind: GameKind): String {
        val s = engine.settings
        val length = when (kind) {
            GameKind.YOGA_TRAINER -> tr("Self-paced", "با سرعت خودتان")
            GameKind.YOGA_FLOW -> tr("${s.yogaSessionDuration.minutes} min", "${AppLocale.num(s.yogaSessionDuration.minutes)} دقیقه")
            GameKind.MORNING_WORKOUT -> tr("${s.workoutDuration.minutes} min", "${AppLocale.num(s.workoutDuration.minutes)} دقیقه")
            GameKind.DESK_RELIEF -> tr("${s.deskReliefDuration.minutes} min", "${AppLocale.num(s.deskReliefDuration.minutes)} دقیقه")
            GameKind.KNEE_CARE -> tr("${s.kneeCareDuration.minutes} min", "${AppLocale.num(s.kneeCareDuration.minutes)} دقیقه")
        }
        val rounds = engine.progress.statsFor(kind).roundsPlayed
        return if (rounds > 0) tr("$length · Completed $rounds×", "$length · ${AppLocale.num(rounds)} بار انجام شده") else length
    }

    /** The session's illustration: the demonstration figure in a signature pose on a quiet stage. */
    private fun drawIllustration(canvas: Canvas, kind: GameKind, dst: RectF, corner: Float) {
        Studio.roundRect(canvas, dst.left, dst.top, dst.right, dst.bottom, corner, 0x0DFFFFFF)
        paint.color = 0x0DFFFFFF
        val scale = dst.height() / 4.6f
        val cx = dst.centerX()
        val cy = dst.centerY() + scale * 0.1f
        canvas.drawCircle(cx, cy - scale * 0.2f, minOf(dst.width(), dst.height()) * 0.36f, paint)
        Studio.roundRect(canvas, cx - dst.width() * 0.32f, cy + scale * 1.83f, cx + dst.width() * 0.32f, cy + scale * 1.83f + 3f, 1.5f, Studio.HAIRLINE)
        signaturePose(kind).draw(canvas, figureShapes, cx, cy, scale, Studio.FIGURE)
    }

    private fun signaturePose(kind: GameKind): PoseGuide = when (kind) {
        GameKind.YOGA_TRAINER -> PoseGuide.TREE
        GameKind.YOGA_FLOW -> PoseGuide.WARRIOR
        GameKind.MORNING_WORKOUT -> PoseGuide.VICTORY_STAR
        GameKind.DESK_RELIEF -> DeskReliefGuides.WRIST_PRAYER
        GameKind.KNEE_CARE -> KneeCareGuides.LEG_RAISE_UP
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

    /**
     * A dotted beam from the pointing hand to the card it picks, since aiming is by direction and the hand itself can be
     * over a different card. The menu reads hands as a mirror image; an unmirrored picture flips the hand back.
     */
    private fun drawAimBeam(canvas: Canvas, menuHand: Point, target: RectF, color: Int, mirrored: Boolean, nowMs: Long) {
        val hx = if (mirrored) menuHand.x else GameSpace.WIDTH - menuHand.x
        val hy = menuHand.y
        val tx = hx.coerceIn(target.left + 40f, target.right - 40f)
        val ty = hy.coerceIn(target.top + 30f, target.bottom - 30f)
        val length = hypot(tx - hx, ty - hy)
        if (length < 24f) return
        val step = 26f
        val phase = (nowMs % 600L) / 600f * step
        val dots = ((length - phase) / step).toInt()
        paint.color = ColorUtils.blendARGB(color, Color.WHITE, 0.45f)
        for (i in 0..dots) {
            val d = phase + i * step
            val f = d / length
            paint.alpha = (90 + 140 * f).toInt().coerceAtMost(230)
            canvas.drawCircle(hx + (tx - hx) * f, hy + (ty - hy) * f, 5f + 2f * f, paint)
        }
        paint.alpha = 255
        canvas.drawCircle(tx, ty, 11f, paint)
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
        if (!MenuGrid.canScroll()) return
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

    private fun drawPageDots(canvas: Canvas, firstColumn: Int) {
        val count = MenuGrid.columnCount()
        if (!MenuGrid.canScroll()) return
        val activeStart = MenuGrid.wrappedColumn(firstColumn)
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
        val previewW = DETAIL_PREVIEW.width()
        val previewL = if (rtl) r - (DETAIL_PREVIEW.left - l) - previewW else DETAIL_PREVIEW.left
        imageDst.set(previewL, DETAIL_PREVIEW.top, previewL + previewW, DETAIL_PREVIEW.bottom)
        drawIllustration(canvas, selected, imageDst, 22f)
        val align = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        Studio.text(canvas, sessionMeta(engine, selected), if (rtl) imageDst.right else imageDst.left, imageDst.bottom + 62f, 28f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, align)

        // The facts column: category, who can take part and intensity, then the title and what you do.
        val infoL = if (rtl) l + 40f else imageDst.right + 56f
        val infoR = if (rtl) imageDst.left - 56f else r - 40f
        val x = if (rtl) infoR else infoL
        var chipX = x
        val diff = engine.settings.difficultyFor(selected)
        for (label in listOf(selected.category, selected.playersLabel(engine.settings.maxPlayers), diff.shortLabel)) {
            chipX = Studio.chip(canvas, label, chipX, t + 44f, Studio.TEXT, 0x1FFFFFFF, 22f, 46f, alignEnd = rtl) + if (rtl) -12f else 12f
        }
        val titleSize = Studio.fit(selected.title, infoR - infoL, 72f, 48f, Studio.Weight.DISPLAY)
        Studio.text(canvas, selected.title, x, t + 196f, titleSize, Studio.TEXT, Studio.Weight.DISPLAY, align)
        detailDescription.draw(canvas, selected.description, infoL, t + 236f, (infoR - infoL).toInt(), Studio.TEXT_MUTED, maxLines = 6)
    }

    // ---- Universal pre-game difficulty picker (for all games except Magic Piano's 5-tier speed picker) -----------

    private fun drawDifficultyPicker(
        canvas: Canvas,
        engine: GameEngine,
        selectedGame: GameKind,
        selectedDifficulty: GameDifficulty,
    ) {
        val previous = selectedDifficulty.offset(-1)
        val next = selectedDifficulty.offset(1)
        val gestures = engine.menuGestures
        val suspended = engine.menuSuspended
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, gridBackdrop)

        val headerTitle = tr("Choose intensity", "انتخاب شدت تمرین")
        ArcadeArt.drawDisplayText(canvas, headerTitle, 960f, 100f, 56f, Studio.TEXT, outlineWidth = 7f)
        val subtitle = "${selectedGame.title}  ·  ${selectedGame.category}  ·  ${selectedGame.playersLabel(engine.settings.maxPlayers)}"
        ArcadeArt.drawOutlinedText(canvas, subtitle, 960f, 144f, 28f, 0xFFE2E8F0.toInt(), outlineWidth = 3.5f)
        ArcadeArt.drawGlassPill(canvas, BACK_CTRL.left, BACK_CTRL.top, BACK_CTRL.right, BACK_CTRL.bottom,
            16f, 0xFF15243D.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, tr("‹ Back", "‹ بازگشت"), 132f, 105f, 32f, Color.WHITE, outlineWidth = 3f)

        val cardRect = RectF()
        GameDifficulty.entries.forEachIndexed { idx, level ->
            difficultyCardRect(idx, cardRect)
            val active = level == selectedDifficulty
            val grow = if (active) 18f else 0f
            val l = cardRect.left - grow * 0.45f
            val t = cardRect.top - grow
            val r = cardRect.right + grow * 0.45f
            val b = cardRect.bottom + grow
            Studio.panel(
                canvas, l, t, r, b, Studio.RADIUS,
                color = if (active) Studio.SURFACE_RAISED else Studio.SURFACE_SOLID,
                border = if (active) Studio.ACCENT else Studio.HAIRLINE,
                borderWidth = if (active) 3f else 1.5f,
            )

            val cx = (l + r) * 0.5f
            val stars = idx + 1
            Studio.eyebrow(canvas, tr("Level $stars", "سطح ${AppLocale.num(stars)}"), cx, t + 58f, if (active) Studio.ACCENT else Studio.TEXT_MUTED, 20f, Paint.Align.CENTER)
            ArcadeArt.drawDisplayText(canvas, level.shortLabel, cx, t + 136f, if (active) 60f else 52f, Studio.TEXT, outlineWidth = 7f)

            // Intensity meter: one bar per level.
            val barW = 44f
            val barGap = 10f
            val total = GameDifficulty.entries.size
            val barStart = cx - (total * barW + (total - 1) * barGap) / 2f
            for (n in 0 until total) {
                val bl = barStart + n * (barW + barGap)
                Studio.roundRect(canvas, bl, t + 184f, bl + barW, t + 194f, 5f, if (n < stars) Studio.ACCENT else Studio.TRACK)
            }

            val paceLabel = when (level) {
                GameDifficulty.EASY -> tr("Gentle", "ملایم")
                GameDifficulty.MEDIUM -> tr("Standard", "استاندارد")
                GameDifficulty.HARD -> tr("Challenging", "چالشی")
            }
            ArcadeArt.drawOutlinedText(canvas, paceLabel, cx, t + 270f, 30f, Studio.TEXT, outlineWidth = 3.5f)

            val (detailLine, goalLine) = difficultyPreviewLines(selectedGame, level, engine.settings)
            Studio.text(canvas, detailLine, cx, t + 340f, 25f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, Paint.Align.CENTER, maxWidth = r - l - 48f)
            Studio.text(canvas, goalLine, cx, t + 384f, 23f, Studio.TEXT_FAINT, Studio.Weight.MEDIUM, Paint.Align.CENTER, maxWidth = r - l - 48f)

            if (active) {
                Studio.roundRect(canvas, l + 72f, b - 78f, r - 72f, b - 26f, 26f, Studio.ACCENT)
                Studio.text(canvas, tr("Selected", "انتخاب‌شده"), cx, b - 43f, 24f, Studio.ON_ACCENT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER, shadow = false)
            }
        }

        val instruction = when {
            suspended -> tr("Settings are open on the phone", "تنظیمات روی گوشی باز است")
            gestures.playerSlot == null -> tr("Tap a level · Stand in the centre to use gestures", "یک سطح را لمس کنید · برای کنترل حرکتی وسط بایستید")
            !gestures.armed -> tr("Lower your hands before choosing", "پیش از انتخاب، دست‌ها را پایین بیاورید")
            else -> tr("Hold an arm out to the side to change intensity · Raise one hand to start", "برای تغییر شدت یک دست را به کنار نگه دارید · برای شروع یک دست را بالا ببرید")
        }
        ArcadeArt.drawOutlinedText(canvas, instruction, 960f, 822f, 31f, Color.WHITE, outlineWidth = 4f)
        control(canvas, PREV_CTRL, "‹  ${previous.shortLabel}", tr("Hold left arm", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, suspended)
        control(canvas, START_CTRL, tr("Start · ${selectedDifficulty.shortLabel}", "شروع · ${selectedDifficulty.shortLabel}"), tr("Raise one hand", "یک دست را بالا ببرید"), MenuGesture.CONFIRM, gestures, suspended)
        control(canvas, NEXT_CTRL, "${next.shortLabel}  ›", tr("Hold right arm", "دست راست به کنار"), MenuGesture.NEXT, gestures, suspended)
    }

    private fun difficultyPreviewLines(
        kind: GameKind,
        level: GameDifficulty,
        @Suppress("UNUSED_PARAMETER") baseSettings: com.activetrainer.settings.AppSettings,
    ): Pair<String, String> {
        val detail = when (kind) {
            GameKind.YOGA_TRAINER, GameKind.YOGA_FLOW -> when (level) {
                GameDifficulty.EASY -> tr("Shorter holds · Wider tolerance", "نگه‌داشتن کوتاه‌تر · انعطاف بیشتر")
                GameDifficulty.MEDIUM -> tr("Standard guided yoga", "یوگای راهنمای استاندارد")
                GameDifficulty.HARD -> tr("Longer holds · Strict form", "نگه‌داشتن طولانی‌تر · فرم دقیق")
            }
            GameKind.MORNING_WORKOUT -> when (level) {
                GameDifficulty.EASY -> tr("Shorter sets · Longer rest", "تمرین کوتاه‌تر · استراحت بیشتر")
                GameDifficulty.MEDIUM -> tr("Balanced workout intervals", "بازه‌های ورزشی متعادل")
                GameDifficulty.HARD -> tr("Longer sets · Quick rest", "تمرین طولانی‌تر · استراحت کوتاه")
            }
            GameKind.DESK_RELIEF -> when (level) {
                GameDifficulty.EASY -> tr("Gentle holds · Extra breathing", "کشش ملایم · تنفس بیشتر")
                GameDifficulty.MEDIUM -> tr("Balanced desk & wrist rehab", "بازتوانی متعادل میز و مچ")
                GameDifficulty.HARD -> tr("Deeper holds · Strict posture", "کشش عمیق‌تر · فرم دقیق‌تر")
            }
            GameKind.KNEE_CARE -> when (level) {
                GameDifficulty.EASY -> tr("Shorter sets · Longer rest", "ست کوتاه‌تر · استراحت بیشتر")
                GameDifficulty.MEDIUM -> tr("Balanced knee strengthening", "تقویت متعادل زانو")
                GameDifficulty.HARD -> tr("Longer sets · Strict form", "ست طولانی‌تر · فرم دقیق")
            }
        }
        val goalLine = when (level) {
            GameDifficulty.EASY -> tr("Good for recovery days", "مناسب روزهای ریکاوری")
            GameDifficulty.MEDIUM -> tr("Recommended", "پیشنهادی")
            GameDifficulty.HARD -> tr("For experienced users", "برای افراد باتجربه")
        }
        return detail to goalLine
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
        const val CARD_CORNER = 24f
        /** How much the focused card grows: 60% at once, the rest as the hold ring fills. */
        const val FOCUS_GROW = 0.07f

        val PREV_CARD = RectF(38f, 210f, 330f, 675f)
        val NEXT_CARD = RectF(1590f, 210f, 1882f, 675f)
        val PREV_CTRL = RectF(60f, 855f, 624f, 1002f)
        val BACK_CTRL = RectF(48f, 48f, 216f, 126f)
        val RESTART_CTRL = RectF(1588f, 48f, 1872f, 126f)
        val GAME_CARD = RectF(368f, 152f, 1552f, 746f)
        val START_CTRL = RectF(678f, 855f, 1242f, 1002f)
        val NEXT_CTRL = RectF(1296f, 855f, 1860f, 1002f)

        val DETAIL_CARD = RectF(96f, 120f, 1824f, 790f)
        val DETAIL_PREVIEW = RectF(136f, 160f, 1036f, 666.25f)
        val DETAIL_BACK_CTRL = RectF(300f, 855f, 864f, 1002f)
        val DETAIL_START_CTRL = RectF(1056f, 855f, 1620f, 1002f)

        fun difficultyCardRect(index: Int, out: RectF = RectF()): RectF {
            val count = GameDifficulty.entries.size
            val gap = 42f
            val totalW = 1600f
            val left = (GameSpace.WIDTH - totalW) * 0.5f
            val w = (totalW - gap * (count - 1)) / count
            val l = left + index * (w + gap)
            out.set(l, 214f, l + w, 748f)
            return out
        }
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
        text = tr("Raise one hand to start · Left arm out for all sessions", "یک دست بالا: شروع · دست چپ به کنار: همه جلسه‌ها"),
        textColor = Color.WHITE,
        dotColor = 0xFF4ADE80.toInt(),
    )
}

/** The line under the session grid: what to do next. */
internal fun gridStatusCue(
    playersDetected: Int,
    hasController: Boolean,
    armed: Boolean,
    pointing: GameKind?,
    scrollDirection: Int = 0,
): MainMenuCue = when {
    playersDetected <= 0 && !hasController -> MainMenuCue(
        tr("Step in front of the camera to choose a session", "برای انتخاب جلسه جلوی دوربین بایستید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !hasController -> MainMenuCue(
        tr("Step into the middle to choose a session", "برای انتخاب جلسه وسط کادر بایستید"),
        0xFFA9E5FF.toInt(), 0xFF38BDF8.toInt(),
    )
    !armed && pointing != null -> MainMenuCue(
        tr("Lower your hands or point to another session", "دست‌ها را پایین بیاورید یا به جلسه دیگری اشاره کنید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !armed -> MainMenuCue(
        tr("Lower your hands, then point at a session", "دست‌ها را پایین بیاورید، سپس به یک جلسه اشاره کنید"),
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
        tr("Keep pointing to open ${pointing.title}", "اشاره را نگه دارید تا «${pointing.title}» باز شود"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
    else -> MainMenuCue(
        tr("Point at a session and hold · Hold an arm out to the side to scroll", "به یک جلسه اشاره کنید و نگه دارید · برای ورق زدن یک دست را به کنار نگه دارید"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
}
