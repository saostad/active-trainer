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
import com.activetrainer.game.motion.Point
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
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val descriptionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFDAE6F8.toInt()
        textSize = 34f
    }
    private val descriptions = mutableMapOf<GameKind, StaticLayout>()
    private var cachedDescriptionLanguage: AppLanguage? = null
    private val accent = 0xFFA9E5FF.toInt()
    private var lastSelected: GameKind? = null
    private var animStartMs = 0L
    private var animDir = 0

    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val camera = Camera()
    private val projection = Matrix()
    private val figureBounds = RectF()
    private val spotlights = mutableMapOf<GameKind, Paint>()
    private val previews = context?.app?.menuPreviews
    private val imageSrc = Rect()
    private val imageDst = RectF()
    private val card = RectF()
    private val clip = Path()
    private val ring = Path()
    private val ringMeasure = PathMeasure()
    private val ringSegment = Path()
    private val chevron = Path()
    private val gridBackdrop = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, GameSpace.HEIGHT, 0xE6081226.toInt(), 0xEE0D1A33.toInt(), Shader.TileMode.CLAMP)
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
        ArcadeArt.drawOutlinedText(canvas, cue.text, 960f, 828f, 32f, cue.textColor, outlineWidth = 4f)
        val startLabel = if (replay) tr("Start again", "شروع مجدد") else tr("Pick Difficulty ›", "انتخاب سختی ›")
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
        ArcadeArt.drawDisplayText(canvas, tr("ACTIVE TRAINER", "مربی هوشمند"), 960f, 118f, 68f, Color.WHITE, outlineWidth = 7f)
        ArcadeArt.drawOutlinedText(canvas, tr("Pick a guided yoga, workout, or desk-relief session", "یک جلسه یوگا، ورزش یا رفع خستگی میز کار انتخاب کن"), 960f, 180f, 30f, 0xFFA9E5FF.toInt(), outlineWidth = 3.5f)
        drawStarTotal(canvas, engine)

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
        ArcadeArt.drawOutlinedText(canvas, cue.text, 960f, 1056f, 32f, cue.textColor, outlineWidth = 4f)
    }

    private fun drawGridCard(canvas: Canvas, engine: GameEngine, kind: GameKind, bounds: RectF, focus: Boolean, progress: Float) {
        val color = kind.accentColor
        canvas.withSave {
            if (focus) {
                val grow = 1f + FOCUS_GROW * (0.6f + 0.4f * progress)
                scale(grow, grow, bounds.centerX(), bounds.centerY())
                paint.color = ColorUtils.setAlphaComponent(color, 70)
                drawRoundRect(bounds.left - 14f, bounds.top - 14f, bounds.right + 14f, bounds.bottom + 14f, 36f, 36f, paint)
            }
            ArcadeArt.drawGlassPill(this, bounds.left, bounds.top, bounds.right, bounds.bottom, CARD_CORNER,
                if (focus) 0xFA16264A.toInt() else 0xF0101C34.toInt(),
                if (focus) color else ColorUtils.setAlphaComponent(color, 120), if (focus) 5f else 2.5f)
            imageDst.set(bounds.left + 7f, bounds.top + 7f, bounds.right - 7f, bounds.top + MenuGrid.IMAGE_HEIGHT)
            drawPreview(this, kind, previews?.thumb(kind), imageDst, CARD_CORNER - 6f, turn = if (focus) sin(progress * PI.toFloat()) else 0f)
            val stars = engine.progress.statsFor(kind).bestStars
            if (stars > 0) drawStarBadge(this, imageDst.right - 14f, imageDst.top + 14f, stars)
            ArcadeArt.drawDisplayText(this, kind.title.uppercase(), bounds.centerX(), bounds.bottom - 14f,
                if (focus) 34f else 31f, if (focus) Color.WHITE else 0xFFE2ECFA.toInt(), outlineWidth = 5f)
            if (focus && progress > 0f) drawRing(this, bounds, color, progress)
        }
    }

    /** A preview fills [dst] like a photo (centre-cropped, rounded corners); the game's emblem stands in if it's missing. */
    private fun drawPreview(canvas: Canvas, kind: GameKind, image: Bitmap?, dst: RectF, corner: Float, turn: Float = 0f) {
        canvas.withSave {
            clip.rewind()
            clip.addRoundRect(dst, corner, corner, Path.Direction.CW)
            clipPath(clip)
            if (image == null) {
                paint.color = ColorUtils.blendARGB(0xFF0D1830.toInt(), kind.accentColor, 0.35f)
                drawRect(dst, paint)
                GameMenuArt.drawEmblem(this, kind, dst.centerX(), dst.centerY(), dst.height() * 0.4f, context)
                return@withSave
            }
            val dstAspect = dst.width() / dst.height()
            val srcAspect = image.width.toFloat() / image.height
            if (srcAspect > dstAspect) {
                val w = (image.height * dstAspect).toInt()
                val x = (image.width - w) / 2
                imageSrc.set(x, 0, x + w, image.height)
            } else {
                val h = (image.width / dstAspect).toInt()
                val y = (image.height - h) / 2
                imageSrc.set(0, y, image.width, y + h)
            }
            // Project the gameplay and foreground at different depths. Only the card being explored moves.
            withSave {
                scale(1f + 0.045f * abs(turn), 1f + 0.045f * abs(turn), dst.centerX(), dst.centerY())
                projectPreviewPlane(this, dst, turn, 0f)
                drawBitmap(image, imageSrc, dst, imagePaint)
            }
            previews?.figure(kind)?.let { figure ->
                withSave {
                    projectPreviewPlane(this, dst, turn, dst.width() * 0.16f)
                    val cx = dst.left + dst.width() * 0.22f
                    val cy = dst.centerY() + dst.height() * 0.025f
                    val height = minOf(dst.height() * 0.83f, dst.width() * 0.39f * figure.height / figure.width)
                    val width = height * figure.width / figure.height
                    val light = spotlights.getOrPut(kind) {
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = RadialGradient(0f, 0f, 1f, ColorUtils.setAlphaComponent(kind.accentColor, 155),
                                Color.TRANSPARENT, Shader.TileMode.CLAMP)
                        }
                    }
                    withSave {
                        translate(cx, cy)
                        scale(dst.width() * 0.29f, dst.height() * 0.74f)
                        drawCircle(0f, 0f, 1f, light)
                    }
                    figureBounds.set(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2)
                    drawBitmap(figure, null, figureBounds, imagePaint)
                }
            }
        }
    }

    private fun projectPreviewPlane(canvas: Canvas, dst: RectF, turn: Float, depth: Float) {
        if (turn == 0f && depth == 0f) return
        camera.save()
        camera.setLocation(0f, 0f, -dst.width() * 3f / 72f) // Camera locations are in inches at 72 points per inch.
        camera.rotateY(turn * 9f)
        camera.translate(0f, 0f, -depth)
        camera.getMatrix(projection)
        camera.restore()
        projection.preTranslate(-dst.centerX(), -dst.centerY())
        projection.postTranslate(dst.centerX(), dst.centerY())
        canvas.concat(projection)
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

    private fun drawStarBadge(canvas: Canvas, right: Float, top: Float, stars: Int) {
        val width = 22f + stars * 34f
        ArcadeArt.drawGlassPill(canvas, right - width, top, right, top + 42f, 21f, 0xE00B1424.toInt(), 0xAAFFD166.toInt(), 2f)
        for (i in 0 until stars) {
            ArcadeArt.drawStar(canvas, right - width + 28f + i * 34f, top + 21f, 14f, 6f, 0xFFFFD166.toInt(), Color.WHITE, 1.5f)
        }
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

    private fun drawStarTotal(canvas: Canvas, engine: GameEngine) {
        val totalStars = engine.progress.totalStars()
        val maxStars = engine.progress.maxTotalStars()
        ArcadeArt.drawGlassPill(canvas, 1560f, 34f, 1872f, 100f, 28f, 0xE01B2D4B.toInt(), 0xFFFFD166.toInt(), 3f)
        ArcadeArt.drawStar(canvas, 1606f, 67f, 20f, 9f, 0xFFFFD166.toInt(), Color.WHITE, 2f)
        ArcadeArt.drawDisplayText(canvas, "$totalStars / $maxStars", 1740f, 80f, 34f, 0xFFFFE58F.toInt(), outlineWidth = 4f)
    }

    // ---- One game's page -----------------------------------------------------------------------------------------

    private fun drawDetailBackdrop(canvas: Canvas, engine: GameEngine) {
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, gridBackdrop)
        drawStarTotal(canvas, engine)
    }

    private fun drawGameDetail(canvas: Canvas, engine: GameEngine, selected: GameKind) {
        val l = DETAIL_CARD.left
        val t = DETAIL_CARD.top
        val r = DETAIL_CARD.right
        val b = DETAIL_CARD.bottom
        ArcadeArt.drawGlassPill(canvas, l, t, r, b, 40f, 0xF0132342.toInt(), selected.accentColor, 5f)

        // A big look at the game in play, with its emblem on the corner.
        drawPreview(canvas, selected, previews?.full(selected), DETAIL_PREVIEW, 26f,
            turn = sin((SystemClock.uptimeMillis() % 6400L) * (2f * PI.toFloat() / 6400f)))
        stroke.color = ColorUtils.setAlphaComponent(selected.accentColor, 160)
        stroke.strokeWidth = 3f
        canvas.drawRoundRect(DETAIL_PREVIEW, 26f, 26f, stroke)

        val stats = engine.progress.statsFor(selected)
        val statsY = DETAIL_PREVIEW.bottom + 62f
        for (i in 0 until 3) {
            val lit = i < stats.bestStars
            ArcadeArt.drawStar(canvas, DETAIL_PREVIEW.left + 32f + i * 58f, statsY - 12f, 23f, 10f,
                fillColor = if (lit) 0xFFFFD166.toInt() else 0x44364B6B,
                strokeColor = if (lit) 0xFFFFF5D0.toInt() else 0x77627E9F.toInt(), strokeWidth = 2.5f)
        }
        val bestText = if (stats.bestScore > 0) tr("BEST ${stats.bestScore}", "رکورد ${AppLocale.num(stats.bestScore)}") else tr("NEW!", "جدید!")
        ArcadeArt.drawDisplayText(canvas, bestText, DETAIL_PREVIEW.right, statsY, 36f,
            if (stats.bestScore > 0) 0xFF7BF1A8.toInt() else accent, Paint.Align.RIGHT, outlineWidth = 5f)

        // The facts column: who can play, how hard, then the title and what you do.
        val infoX = DETAIL_PREVIEW.right + 44f
        val infoRight = r - 40f
        var pillX = infoX
        pillX = infoPill(canvas, pillX, t + 44f, selected.category, selected.secondaryColor)
        pillX = infoPill(canvas, pillX, t + 44f, selected.playersLabel(engine.settings.maxPlayers), accent)
        val diff = engine.settings.difficultyFor(selected)
        infoPill(canvas, pillX, t + 44f, diff.shortLabel.uppercase(), diff.accentColor)

        val titleSize = fitTitle(selected.title.uppercase(), infoRight - infoX, 74f)
        if (AppLocale.isPersian) {
            ArcadeArt.drawDisplayText(canvas, selected.title, infoRight, t + 196f, titleSize, Color.WHITE, Paint.Align.RIGHT, outlineWidth = 7f)
        } else {
            ArcadeArt.drawDisplayText(canvas, selected.title.uppercase(), infoX, t + 196f, titleSize, Color.WHITE, Paint.Align.LEFT, outlineWidth = 7f)
        }
        if (cachedDescriptionLanguage != AppLocale.current) {
            descriptions.clear()
            cachedDescriptionLanguage = AppLocale.current
            descriptionPaint.typeface = DisplayFont.uiRegular
        }
        val description = descriptions.getOrPut(selected) {
            val descText = selected.description
            StaticLayout.Builder.obtain(descText, 0, descText.length, descriptionPaint, (infoRight - infoX).toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(6f, 1f).build()
        }
        canvas.withTranslation(infoX, t + 236f) { description.draw(this) }
    }

    /** Draws a small rounded fact pill at ([x], [top]) and returns where the next one starts. */
    private fun infoPill(canvas: Canvas, x: Float, top: Float, label: String, color: Int): Float {
        text.typeface = DisplayFont.uiBold
        text.textSize = 22f
        val rendered = AppLocale.digits(label)
        val width = text.measureText(rendered) + 44f
        ArcadeArt.drawGlassPill(canvas, x, top, x + width, top + 50f, 20f, 0xFF1C3050.toInt(), color, 2f)
        ArcadeArt.drawOutlinedText(canvas, rendered, x + width / 2f, top + 34f, 22f, color, outlineWidth = 3f)
        return x + width + 12f
    }

    private fun fitTitle(title: String, width: Float, size: Float): Float {
        text.typeface = DisplayFont.resolve(display = true)
        text.textSize = size
        val measured = text.measureText(AppLocale.digits(title))
        text.typeface = DisplayFont.uiBold
        return if (measured <= width) size else size * width / measured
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
        paint.color = 0xCC0A1224.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)

        val headerTitle = tr("PICK DIFFICULTY", "انتخاب درجه سختی")
        ArcadeArt.drawDisplayText(canvas, headerTitle, 960f, 96f, 60f, selectedDifficulty.accentColor, outlineWidth = 7f)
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
            val bg = if (active) ColorUtils.blendARGB(0xFF13223D.toInt(), level.accentColor, 0.30f) else 0xDE101B33.toInt()
            val border = if (active) Color.WHITE else ColorUtils.setAlphaComponent(level.accentColor, 185)
            ArcadeArt.drawGlassPill(canvas, l, t, r, b, 34f, bg, border, if (active) 6f else 3f)

            val cx = (l + r) * 0.5f
            val stars = idx + 1
            ArcadeArt.drawOutlinedText(canvas, tr("LEVEL $stars", "سطح ${AppLocale.num(stars)}"), cx, t + 54f, 26f, level.accentColor, outlineWidth = 3.5f)
            ArcadeArt.drawDisplayText(canvas, level.shortLabel.uppercase(), cx, t + 132f, if (active) 62f else 52f, Color.WHITE, outlineWidth = 7f)

            val starGap = 54f
            val starStart = cx - (stars - 1) * starGap * 0.5f
            for (s in 0 until stars) {
                ArcadeArt.drawStar(canvas, starStart + s * starGap, t + 196f, 22f, 9.5f, 0xFFFFD166.toInt(), Color.WHITE, 2f)
            }

            val paceLabel = when (level) {
                GameDifficulty.EASY -> tr("Relaxed & Forgiving", "آرام و مناسب شروع")
                GameDifficulty.MEDIUM -> tr("Balanced Arcade", "متعادل و هیجان‌انگیز")
                GameDifficulty.HARD -> tr("Fast & Intense", "سریع و چالش‌برانگیز")
            }
            ArcadeArt.drawGlassPill(canvas, l + 36f, t + 248f, r - 36f, t + 308f, 20f, 0xCC0B1426.toInt(), level.accentColor, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, paceLabel, cx, t + 288f, 27f, Color.WHITE, outlineWidth = 3.5f)

            val (detailLine, goalLine) = difficultyPreviewLines(selectedGame, level, engine.settings)
            ArcadeArt.drawOutlinedText(canvas, detailLine, cx, t + 360f, 25f, 0xFFE2E8F0.toInt(), outlineWidth = 3.5f)
            ArcadeArt.drawOutlinedText(canvas, goalLine, cx, t + 408f, 23f, level.accentColor, outlineWidth = 3f)

            if (active) {
                ArcadeArt.drawGlassPill(canvas, l + 56f, b - 78f, r - 56f, b - 22f, 20f, level.accentColor, Color.WHITE, 2.5f)
                ArcadeArt.drawOutlinedText(canvas, tr("SELECTED", "انتخاب‌شده"), cx, b - 40f, 26f, 0xFF0B1020.toInt(), outlineColor = Color.WHITE, outlineWidth = 2f)
            }
        }

        val instruction = when {
            suspended -> tr("Settings are open on the phone", "تنظیمات روی گوشی باز است")
            gestures.playerSlot == null -> tr("Tap a difficulty card • Stand in the center to use gestures", "یک کارت سختی را لمس کنید • برای کنترل حرکتی وسط بایستید")
            !gestures.armed -> tr("Lower your hands before choosing", "پیش از انتخاب، دست‌ها را پایین بیاورید")
            else -> tr("Hold left or right arm out to change difficulty • Raise one hand to start!", "دست چپ یا راست را باز نگه دارید برای تغییر سختی • دست بالا برای شروع!")
        }
        ArcadeArt.drawOutlinedText(canvas, instruction, 960f, 822f, 31f, Color.WHITE, outlineWidth = 4f)
        control(canvas, PREV_CTRL, "‹  ${previous.shortLabel}", tr("Hold left arm", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, suspended)
        control(canvas, START_CTRL, tr("Play ${selectedDifficulty.shortLabel}!", "شروع (${selectedDifficulty.shortLabel})!"), tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, suspended)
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
        }
        val goalLine = when (level) {
            GameDifficulty.EASY -> tr("Great for warming up", "عالی برای گرم کردن")
            GameDifficulty.MEDIUM -> tr("Recommended default", "پیش‌فرض پیشنهادی")
            GameDifficulty.HARD -> tr("Full intensity challenge", "چالش با شدت بالا")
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
        val highlight = if (active) accent else 0xFF6787AC.toInt()
        ArcadeArt.drawGlassPill(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, 26f, 0xEB15243D.toInt(), highlight, if (active) 5f else 3f)
        label(canvas, action, center, bounds.top + 59f, 42f)
        label(canvas, instruction, center, bounds.top + 103f, 29f, accent)
        if (active && gestures.progress > 0f) {
            val width = (bounds.width() - 56f) * gestures.progress
            rect(canvas, accent, bounds.left + 28f, bounds.bottom - 20f, bounds.left + 28f + width, bounds.bottom - 11f, 4.5f)
        }
    }

    private fun rect(canvas: Canvas, color: Int, left: Float, top: Float, right: Float, bottom: Float, corner: Float) {
        paint.color = color
        canvas.drawRoundRect(left, top, right, bottom, corner, corner, paint)
    }

    private fun label(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE) {
        text.typeface = DisplayFont.uiBold
        text.color = color
        text.textSize = size
        canvas.drawText(AppLocale.digits(value), x, y, text)
    }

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
        text = tr("Body detected — step into the center to use gestures", "بازیکن دیده شد — برای کنترل حرکتی وسط کادر بایستید"),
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
        text = tr("Raise one hand to start · Left arm out for all games", "یک دست بالا: شروع · دست چپ به کنار: همه بازی‌ها"),
        textColor = Color.WHITE,
        dotColor = 0xFF4ADE80.toInt(),
    )
}

/** The line under the game grid: what to do next, in a kid's words. */
internal fun gridStatusCue(
    playersDetected: Int,
    hasController: Boolean,
    armed: Boolean,
    pointing: GameKind?,
    scrollDirection: Int = 0,
): MainMenuCue = when {
    playersDetected <= 0 && !hasController -> MainMenuCue(
        tr("Step in front of the camera to choose a game", "برای انتخاب بازی جلوی دوربین بایستید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !hasController -> MainMenuCue(
        tr("Step into the middle to choose a game", "برای انتخاب بازی وسط کادر بایستید"),
        0xFFA9E5FF.toInt(), 0xFF38BDF8.toInt(),
    )
    !armed && pointing != null -> MainMenuCue(
        tr("Lower your hands or point to another game", "دست‌ها را پایین بیاورید یا به بازی دیگری اشاره کنید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !armed -> MainMenuCue(
        tr("Put your hands down, then point at a game", "دست‌ها را پایین بیاورید، سپس به یک بازی اشاره کنید"),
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
        tr("Point at a game and hold · Hold left or right arm out to scroll", "به یک بازی اشاره کنید و نگه دارید · دست چپ یا راست به کنار برای ورق زدن"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
}
