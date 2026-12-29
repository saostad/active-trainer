package com.activetrainer.game

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.core.NoticeLevel
import com.activetrainer.game.motion.SessionHud
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.HandLandmarks
import com.activetrainer.pose.PlayerTracker
import com.activetrainer.pose.PoseLandmarks
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Draws the camera picture, skeletons and the current game, scaled to fit any screen. */
@SuppressLint("ViewConstructor")
class GameView(
    context: Context,
    private val engine: GameEngine,
    internal val isTvPresentation: Boolean = false,
) : FrameLayout(context) {
    internal fun syncGameLayer() {}

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val boneAura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 18f
        strokeCap = Paint.Cap.ROUND
    }
    private val bone = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val joint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fingerBone = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }
    private val tagText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 26f
    }
    private val menu = GameMenuOverlay(context)
    private val playZone = PlayZoneOverlay()
    private val playerMarkers = ArrayList<PlayZonePlayerMarker>(4)
    private val dest = RectF()
    private val proxRect = RectF()
    private val proxPath = Path()
    private val proxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val proxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val backgroundPaint = Paint().apply { color = Color.BLACK }
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchTracking = false

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val asking = engine.painCheck
        if ((!engine.menuVisible && asking == null) || engine.menuSuspended || width <= 0 || height <= 0) {
            return super.onTouchEvent(event)
        }
        val scale = min(width / GameSpace.WIDTH, height / GameSpace.HEIGHT)
        if (scale <= 0f) return false
        val offsetX = (width - GameSpace.WIDTH * scale) / 2f
        val offsetY = (height - GameSpace.HEIGHT * scale) / 2f
        val gx = (event.x - offsetX) / scale
        val gy = (event.y - offsetY) / scale

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = gx
                touchDownY = gy
                touchTracking = true
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                touchTracking = false
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!touchTracking) return true
                touchTracking = false
                val dx = gx - touchDownX
                val dy = gy - touchDownY
                when {
                    engine.exploring -> {
                        if (abs(dx) > 90f && abs(dx) > abs(dy)) engine.explorer.swipe(touchDownX, dx)
                        else if (hypot(dx, dy) < 60f) engine.explorer.tap(gx, gy)
                        performClick()
                    }
                    asking != null -> if (hypot(dx, dy) < 60f && asking.tap(gx, gy)) performClick()
                    abs(dx) >= 90f && abs(dx) > abs(dy) * 1.2f -> {
                        engine.browseGames(if (dx < 0f) 1 else -1)
                        performClick()
                    }
                    hypot(dx, dy) < 60f -> if (tapMenu(gx, gy)) performClick()
                }
                return true
            }
        }
        return true
    }

    /** Handles a tap at game-space ([gx], [gy]) on the current menu screen; true when it hit a control. */
    private fun tapMenu(gx: Float, gy: Float): Boolean {
        if (engine.gridActive) {
            when {
                MenuGrid.LEFT_ARROW.contains(gx, gy) -> engine.scrollGrid(-1)
                MenuGrid.RIGHT_ARROW.contains(gx, gy) -> engine.scrollGrid(1)
                else -> {
                    engine.choose(menu.cardAtPoint(gx, gy, engine) ?: return false)
                }
            }
            return true
        }
        if (engine.game == null && engine.menuView != MenuView.DETAIL) {
            when (engine.menuView) {
                MenuView.HOME -> when {
                    GameMenuOverlay.HOME_SESSIONS.contains(gx, gy) -> engine.showAllGames()
                    GameMenuOverlay.HOME_START.contains(gx, gy) -> engine.startToday()
                    GameMenuOverlay.HOME_PROGRESS.contains(gx, gy) -> engine.showProgress()
                    else -> return false
                }
                MenuView.READY, MenuView.STOPPED -> when {
                    GameMenuOverlay.FEELING_WELL.contains(gx, gy) -> engine.answerFeeling(well = true)
                    GameMenuOverlay.FEELING_BAD.contains(gx, gy) -> engine.answerFeeling(well = false)
                    else -> return false
                }
                else -> if (GameMenuOverlay.PERSON_FIRST_CTRL.contains(gx, gy)) engine.showHome() else return false
            }
            return true
        }
        if (engine.game?.isPersonalSession == true) {
            if (!GameMenuOverlay.DETAIL_START_CTRL.contains(gx, gy)) return false
            engine.showHome()
            return true
        }
        val three = engine.game == null && engine.selectedGame.withNextLength(engine.settings) != null
        when {
            (if (three) GameMenuOverlay.HOME_SESSIONS else GameMenuOverlay.DETAIL_BACK_CTRL).contains(gx, gy) -> engine.leaveDetail()
            three && GameMenuOverlay.HOME_PROGRESS.contains(gx, gy) -> engine.nextLength()
            (if (three) GameMenuOverlay.HOME_START else GameMenuOverlay.DETAIL_START_CTRL).contains(gx, gy) ||
                (engine.game == null && GameMenuOverlay.detailPreview(AppLocale.isPersian).contains(gx, gy)) -> engine.startGame(engine.selectedGame)
            else -> return false
        }
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        engine.attach(this)
        syncGameLayer()
    }

    override fun onDetachedFromWindow() {
        engine.detach(this)
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        val scale = min(width / GameSpace.WIDTH, height / GameSpace.HEIGHT)
        canvas.save()
        canvas.translate((width - GameSpace.WIDTH * scale) / 2f, (height - GameSpace.HEIGHT * scale) / 2f)
        canvas.scale(scale, scale)
        canvas.clipRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)

        val s = engine.settings
        val frame = engine.currentFrame
        val prox = engine.proximity
        val riding = !engine.menuVisible && engine.game?.firstPersonRideActive == true && !engine.playerPaused &&
            prox.state == ProximityState.CLEAR && !engine.exitTracker.isOverlayVisible
        val activePlayerLimit = if (!engine.menuVisible) {
            effectiveTrackerMaxSlots(s.maxPlayers, engine.game)
        } else {
            null
        }
        val zonePlayerCount = activePlayerLimit ?: s.maxPlayers
        val guidesEnabled = (s.showPlayerDividerLines || s.showDepthZoneGuides) && !engine.previewCapture
        val calibrationPreview = engine.menuVisible && engine.menuSuspended && guidesEnabled

        var transform: FrameTransform? = null
        if (frame != null) {
            val t = engine.transformFor(frame)
            transform = t
            if (!riding && s.showCameraPicture && (s.cameraBrightnessPercent > 0 || calibrationPreview)) {
                val effectiveBrightness = if (calibrationPreview) maxOf(s.cameraBrightnessPercent, 70) else s.cameraBrightnessPercent
                bitmapPaint.alpha = effectiveBrightness * 255 / 100
                dest.set(t.destLeft, t.destTop, t.destRight, t.destBottom)
                canvas.withSave {
                    translate(t.shiftX, 0f)
                    if (t.mirror) scale(-1f, 1f, GameSpace.WIDTH / 2f, 0f)
                    if (frame.rotationDegrees == 0) {
                        drawBitmap(frame.bitmap, null, dest, bitmapPaint)
                    } else {
                        translate(dest.centerX(), dest.centerY())
                        rotate(frame.rotationDegrees.toFloat())
                        val halfW = frame.bitmap.width * t.scale / 2f
                        val halfH = frame.bitmap.height * t.scale / 2f
                        dest.set(-halfW, -halfH, halfW, halfH)
                        drawBitmap(frame.bitmap, null, dest, bitmapPaint)
                    }
                }
            }
        }

        playerMarkers.clear()
        val zoneLayout = if (guidesEnabled) {
            PlayZoneGeometry.computeLayout(s, zonePlayerCount, transform).also { layout ->
                if (frame != null && transform != null) {
                    val aspect = frame.width.toFloat() / frame.height.coerceAtLeast(1)
                    for (p in engine.players) {
                        if (activePlayerLimit == null || p.slot < activePlayerLimit) {
                            playerMarkers += PlayZoneGeometry.evaluatePlayer(p, layout, s, transform, aspect)
                        }
                    }
                }
                // During a solo session the floor zones only add clutter; they show on the menu and with several people.
                val showZones = engine.menuVisible || engine.players.size > 1
                if (!riding && showZones) playZone.drawBaseLayer(canvas, layout, playerMarkers, calibrationMode = calibrationPreview)
            }
        } else {
            null
        }

        // A person's own pages are to be read, so nothing is drawn across them.
        val personalPage = engine.game == null && engine.menuPage == ArcadePage.GAMES && !engine.pickerActive &&
            engine.menuView !in setOf(MenuView.GRID, MenuView.YOGA_LEVELS, MenuView.DETAIL)
        val drawSkeletonOverMenu = engine.menuVisible && !calibrationPreview && engine.game?.roundFinished != true
        if (transform != null && s.showSkeleton && engine.menuVisible && !drawSkeletonOverMenu) {
            drawSkeletons(canvas, transform, menuOverlay = !calibrationPreview)
        }

        DemoFigure.beginFrame(engine.renderFrameId)
        if (!calibrationPreview) {
            engine.game?.let {
                DemoFigure.shoes = it.kind.shoes
                it.draw(canvas)
            }
        }
        when {
            calibrationPreview && zoneLayout != null -> {
                val untracked = if (frame != null && transform != null) {
                    val aspect = frame.width.toFloat() / frame.height.coerceAtLeast(1)
                    PlayZoneGeometry.evaluateUntrackedPoses(frame.poses, engine.players, s, transform, aspect)
                } else {
                    emptyList()
                }
                playZone.drawCalibrationOverlay(canvas, zoneLayout, playerMarkers, untracked)
                menu.drawSettingsNotice(canvas, calibration = true)
            }
            engine.menuVisible -> {
                menu.draw(canvas, engine)
                if (frame != null && transform != null && s.showSkeleton && drawSkeletonOverMenu && !personalPage) {
                    canvas.withSave {
                        // The legs would run through the words on the controls below a session's page.
                        if (!engine.gridActive) clipRect(0f, 0f, GameSpace.WIDTH, GameMenuOverlay.HOME_START.top)
                        drawSkeletons(this, transform, menuOverlay = true)
                    }
                }
                if (engine.exitTracker.isOverlayVisible) drawExitOverlay(canvas, engine)
                if (engine.proximity.state == ProximityState.WARNING) {
                    drawProximityWarningBanner(canvas, engine.proximity, zoneLayout)
                }
            }
            else -> {
                // Someone lying down can reach across the picture; their lines and angles stay out of the panel.
                canvas.withSave {
                    engine.game?.panel?.let { clipOutRect(it) }
                    if (transform != null && s.showSkeleton && !riding) {
                        drawSkeletons(this, transform, menuOverlay = false)
                    }
                    engine.game?.drawForeground(this)
                }
                if (prox.state == ProximityState.CLEAR) {
                    if (s.showDepthZoneGuides && zoneLayout != null) {
                        playZone.drawForegroundAlerts(canvas, zoneLayout, playerMarkers)
                    }
                } else {
                    drawProximityOverlay(canvas, prox, zoneLayout, zonePlayerCount)
                }
                if (engine.exitTracker.isOverlayVisible) drawExitOverlay(canvas, engine)
                drawRosterOverlays(canvas, engine)
            }
        }
        if (!engine.menuSuspended) engine.painCheck?.draw(canvas)
        val idleSecs = engine.idleCloseSecondsLeft
        if (idleSecs != null && !engine.exitTracker.isOverlayVisible) {
            drawIdleCloseBanner(canvas, idleSecs)
        }
        if (!engine.simulatedInputActive) drawFallbackBadges(canvas)
        canvas.restore()
    }

    private fun drawSkeletons(
        canvas: Canvas,
        transform: FrameTransform,
        menuOverlay: Boolean,
    ) {
        val s = engine.settings
        val inRound = !engine.menuVisible
        val roundAlpha = s.skeletonOpacityPercent * 255 / 100
        val minVis = if (menuOverlay) minOf(s.landmarkVisibility, 0.35f) else s.landmarkVisibility
        val handVis = if (menuOverlay) minOf(s.landmarkVisibility, 0.30f) else s.landmarkVisibility
        val pointing = engine.gridActive
        val controllerSlot = when {
            !menuOverlay -> null
            pointing -> engine.gridPointer.controller
            else -> engine.menuGestures.playerSlot
        }
        val activeGesture = menuOverlay && engine.menuGestures.active != null && engine.menuGestures.active != MenuGesture.NEUTRAL

        // During a live round these are the same enrolled poses the game receives, with roster slot numbers.
        // One person trains in a neutral white; player colours only appear when several people share the screen.
        val solo = engine.players.size <= 1
        val activeGame = if (inRound) engine.game else null
        val checkingForm = activeGame?.checkingForm == true
        val onlyOnMistake = inRound && checkingForm && s.skeletonOnlyOnMistake
        val addressedSlot = if (inRound && !solo) activeGame?.addressedSlot else null
        val screenPlaces = if (inRound && !solo) {
            com.activetrainer.game.motion.groupPlaces(
                engine.players.associate { it.slot to transform.mapX(PlayerTracker.poseCentre(it.landmarks).first) },
            )
        } else {
            emptyMap()
        }
        for (p in engine.players) {
            val highlight = if (inRound && checkingForm) activeGame.formHighlight(p.slot) else null
            val drawBody = !onlyOnMistake || highlight == null || highlight.hasMistake
            val wrongParts = highlight?.wrongParts.orEmpty()
            val isAddressed = addressedSlot != null && addressedSlot == p.slot
            val color = if (solo) Studio.FIGURE else Palette.player(p.slot)
            val effectiveRoundAlpha = if (isAddressed || wrongParts.isNotEmpty()) maxOf(roundAlpha, 200) else roundAlpha
            // Over the cards the body stays faint, with the pointer standing for the hand.
            val isMenuController = !(menuOverlay && pointing) && (controllerSlot == null || p.trackId == controllerSlot)
            val isNamedController = menuOverlay && controllerSlot != null && p.trackId == controllerSlot
            val lm = if (menuOverlay && engine.menuGestures.active == MenuGesture.CONFIRM) {
                engine.menuGestures.confirmedPose?.takeIf { it.slot == p.slot }?.landmarks ?: p.landmarks
            } else p.landmarks
            val head = lm.getOrNull(PoseLandmarks.NOSE)?.takeIf { it.visibility >= minVis }
            if (drawBody) {
                val screenLeftIsAnatLeft =
                    (lm.getOrNull(PoseLandmarks.LEFT_SHOULDER)?.let { transform.mapX(it.x) } ?: 0f) <=
                    (lm.getOrNull(PoseLandmarks.RIGHT_SHOULDER)?.let { transform.mapX(it.x) } ?: 1f)
                val baseAuraColor = ColorUtils.setAlphaComponent(
                    color,
                    when {
                        inRound -> effectiveRoundAlpha / 4
                        menuOverlay && isMenuController -> 48
                        menuOverlay -> 20
                        else -> 72
                    },
                )
                val baseBoneColor = ColorUtils.setAlphaComponent(
                    color,
                    when {
                        inRound -> effectiveRoundAlpha
                        menuOverlay && isMenuController -> 150
                        menuOverlay -> 68
                        else -> 255
                    },
                )
                for ((a, b) in PoseLandmarks.CONNECTIONS) {
                    val la = lm.getOrNull(a) ?: continue
                    val lb = lm.getOrNull(b) ?: continue
                    if (la.visibility < minVis || lb.visibility < minVis) continue
                    val ax = transform.mapX(la.x)
                    val ay = transform.mapY(la.y)
                    val bx = transform.mapX(lb.x)
                    val by = transform.mapY(lb.y)
                    val isWrongBone = wrongParts.isNotEmpty() && isBoneWrong(a, b, wrongParts, screenLeftIsAnatLeft)
                    if (isWrongBone) {
                        boneAura.strokeWidth = 24f
                        boneAura.color = ColorUtils.setAlphaComponent(MISTAKE_YELLOW, 110)
                        canvas.drawLine(ax, ay, bx, by, boneAura)
                        boneAura.strokeWidth = 18f
                        bone.strokeWidth = 11f
                        bone.color = MISTAKE_YELLOW
                        canvas.drawLine(ax, ay, bx, by, bone)
                        bone.strokeWidth = 6f
                    } else {
                        if (menuOverlay) {
                            boneAura.color = baseAuraColor
                            canvas.drawLine(ax, ay, bx, by, boneAura)
                        }
                        bone.color = baseBoneColor
                        canvas.drawLine(ax, ay, bx, by, bone)
                    }
                }
                val jointFill = ColorUtils.setAlphaComponent(
                    color,
                    when {
                        inRound -> effectiveRoundAlpha
                        menuOverlay && isMenuController -> 165
                        menuOverlay -> 75
                        else -> 255
                    },
                )
                val jointCore = ColorUtils.setAlphaComponent(
                    if (solo) Studio.BACKDROP else Color.WHITE,
                    when {
                        inRound -> effectiveRoundAlpha
                        menuOverlay && isMenuController -> 190
                        menuOverlay -> 85
                        else -> 255
                    },
                )
                for (idx in KEY_JOINTS) {
                    val pt = lm.getOrNull(idx)?.takeIf { it.visibility >= minVis } ?: continue
                    val jx = transform.mapX(pt.x)
                    val jy = transform.mapY(pt.y)
                    val isWrongJoint = wrongParts.isNotEmpty() && isJointWrong(idx, wrongParts, screenLeftIsAnatLeft)
                    joint.color = if (isWrongJoint) MISTAKE_YELLOW else jointFill
                    canvas.drawCircle(jx, jy, if (isWrongJoint) 11f else 8f, joint)
                    joint.color = if (isWrongJoint) Studio.BACKDROP else jointCore
                    canvas.drawCircle(jx, jy, if (isWrongJoint) 4.5f else 3.5f, joint)
                }
                fingerBone.color = baseBoneColor
                for (hand in p.hands.values) {
                    for ((a, b) in HandLandmarks.CONNECTIONS) {
                        val ha = hand.points.getOrNull(a) ?: continue
                        val hb = hand.points.getOrNull(b) ?: continue
                        canvas.drawLine(transform.mapX(ha.x), transform.mapY(ha.y), transform.mapX(hb.x), transform.mapY(hb.y), fingerBone)
                    }
                }
                if (menuOverlay && isMenuController) {
                    val showHoldRing = activeGesture && controllerSlot == p.trackId
                    for (wristIdx in WRIST_JOINTS) {
                        val pt = lm.getOrNull(wristIdx)?.takeIf { it.visibility >= handVis } ?: continue
                        val wx = transform.mapX(pt.x)
                        val wy = transform.mapY(pt.y)
                        proxStrokePaint.strokeWidth = 4f
                        proxStrokePaint.color = ColorUtils.setAlphaComponent(color, 180)
                        canvas.drawCircle(wx, wy, 22f, proxStrokePaint)
                        if (showHoldRing) {
                            proxStrokePaint.strokeWidth = 3f
                            proxStrokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, 145)
                            canvas.drawCircle(wx, wy, 28f, proxStrokePaint)
                        }
                    }
                }
                head?.let {
                    val nx = transform.mapX(it.x)
                    val ny = transform.mapY(it.y)
                    joint.color = ColorUtils.setAlphaComponent(
                        color,
                        when {
                            inRound -> effectiveRoundAlpha / 3
                            menuOverlay && isMenuController -> 62
                            menuOverlay -> 28
                            else -> 95
                        },
                    )
                    canvas.drawCircle(nx, ny, 20f, joint)
                    joint.color = ColorUtils.setAlphaComponent(
                        color,
                        when {
                            inRound -> effectiveRoundAlpha
                            menuOverlay && isMenuController -> 142
                            menuOverlay -> 72
                            else -> 255
                        },
                    )
                    canvas.drawCircle(nx, ny, 10f, joint)
                    if (!inRound && (engine.players.size > 1 || isNamedController && !pointing)) {
                        val pillY = (ny - 44f).coerceIn(132f, GameSpace.HEIGHT - 60f)
                        val tagAlpha = when {
                            menuOverlay && isMenuController -> 215
                            menuOverlay -> 105
                            else -> 255
                        }
                        val bg = if (menuOverlay) {
                            ColorUtils.setAlphaComponent(0xFF0D182A.toInt(), if (isMenuController) 205 else 115)
                        } else 0xD80D182A.toInt()
                        val label = if (isNamedController) {
                            if (engine.players.size > 1) tr("P${p.slot + 1} · CONTROL", "${AppLocale.playerTag(p.slot)} · کنترل")
                            else tr("CONTROL", "کنترل منو")
                        } else {
                            AppLocale.playerTag(p.slot)
                        }
                        tagText.typeface = DisplayFont.uiBold
                        val halfW = maxOf(tagText.measureText(label) * 0.5f + 20f, if (isNamedController) 76f else 34f)
                        val border = ColorUtils.setAlphaComponent(if (isNamedController) 0xFFFACC15.toInt() else color, tagAlpha)
                        ArcadeArt.drawGlassPill(canvas, nx - halfW, pillY - 26f, nx + halfW, pillY + 8f, 14f, bg, border, if (isNamedController) 2.5f else 2f)
                        tagText.color = ColorUtils.setAlphaComponent(if (isNamedController) 0xFFFACC15.toInt() else color, tagAlpha)
                        canvas.drawText(label, nx, pillY, tagText)
                    }
                }
            }
            if (inRound && !solo) {
                val anchorX: Float
                val anchorY: Float
                if (head != null) {
                    anchorX = transform.mapX(head.x)
                    anchorY = transform.mapY(head.y) - 44f
                } else {
                    // The player number can follow the shoulders when the face is hidden.
                    val left = lm.getOrNull(PoseLandmarks.LEFT_SHOULDER)?.takeIf { it.visibility >= minVis } ?: continue
                    val right = lm.getOrNull(PoseLandmarks.RIGHT_SHOULDER)?.takeIf { it.visibility >= minVis } ?: continue
                    anchorX = transform.mapX((left.x + right.x) / 2f)
                    anchorY = transform.mapY((left.y + right.y) / 2f) - 100f
                }
                val label = com.activetrainer.game.motion.GroupCoaching.tagWithPlace(p.slot, screenPlaces[p.slot])
                tagText.typeface = DisplayFont.uiBold
                val halfW = maxOf(tagText.measureText(label) * 0.5f + 18f, 44f)
                val tagBounds = com.activetrainer.game.motion.GroupCoaching.unobscuredXRange(activeGame?.panel, 14f)
                val minX = tagBounds.start + halfW
                val maxX = (tagBounds.endInclusive - halfW).coerceAtLeast(minX)
                val x = anchorX.coerceIn(minX, maxX)
                val y = anchorY.coerceIn(132f, GameSpace.HEIGHT - 60f)
                val border = if (isAddressed) Studio.WARN else color
                val bg = if (isAddressed) 0xEE181B24.toInt() else 0xD80D182A.toInt()
                if (isAddressed) {
                    Studio.roundRect(canvas, x - halfW - 4f, y - 35f, x + halfW + 4f, y + 13f, 19f, ColorUtils.setAlphaComponent(Studio.WARN, 0x44))
                }
                ArcadeArt.drawGlassPill(canvas, x - halfW, y - 31f, x + halfW, y + 9f, 15f, bg, border, if (isAddressed) 3.5f else 2.5f)
                tagText.color = Color.WHITE
                canvas.drawText(label, x, y, tagText)
            }
        }
    }

    private fun drawIdleCloseBanner(canvas: Canvas, secondsLeft: Int) {
        val cx = GameSpace.WIDTH / 2f
        ArcadeArt.drawGlassPill(
            canvas,
            cx - 430f,
            988f,
            cx + 430f,
            1054f,
            26f,
            bgColor = 0xE60B1528.toInt(),
            borderColor = 0xFFF59E0B.toInt(),
            borderWidth = 3f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "Closing in ${secondsLeft}s to save battery • Tap or gesture to stay open",
                "بسته شدن در ${AppLocale.num(secondsLeft)} ثانیه برای حفظ باتری • لمس یا حرکت کنید تا باز بماند",
            ),
            cx,
            1031f,
            24f,
            0xFFFDE68A.toInt(),
            outlineWidth = 4f,
        )
    }

    private fun drawExitOverlay(canvas: Canvas, engine: GameEngine) {
        val tracker = engine.exitTracker
        val cx = GameSpace.WIDTH / 2f
        val cy = 340f
        ArcadeArt.drawGlassPill(
            canvas,
            cx - 310f,
            cy - 135f,
            cx + 310f,
            cy + 145f,
            38f,
            bgColor = 0xE60B1528.toInt(),
            borderColor = 0xFFFFB703.toInt(),
            borderWidth = 4f,
        )
        ArcadeArt.drawArcRing(
            canvas,
            cx,
            cy - 28f,
            radius = 54f,
            thickness = 12f,
            progress = tracker.progress,
            bgColor = 0x44FFFFFF,
            fgColor = 0xFFFFD166.toInt(),
        )
        ArcadeArt.drawOutlinedText(canvas, "×", cx, cy - 12f, 44f, Studio.WARN, outlineWidth = 4f)
        val title = if (engine.menuVisible) {
            tr("Going back…", "بازگشت…")
        } else {
            tr("Leaving this session…", "خروج از این جلسه…")
        }
        ArcadeArt.drawOutlinedText(canvas, title, cx, cy + 72f, 38f, Color.WHITE, outlineWidth = 5f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Keep arms crossed • Lower hands to cancel", "دست‌ها را ضربدری نگه دارید • برای لغو دست‌ها را پایین بیاورید"),
            cx,
            cy + 114f,
            23f,
            0xFFB8D4F5.toInt(),
            outlineWidth = 3f,
        )
    }

    private fun drawProximityOverlay(
        canvas: Canvas,
        prox: ProximitySnapshot,
        zoneLayout: PlayZoneLayout?,
        zonePlayerCount: Int,
    ) {
        when (prox.state) {
            ProximityState.WARNING -> drawProximityWarningBanner(canvas, prox, zoneLayout)
            ProximityState.PAUSED -> drawProximityPausedOverlay(canvas, prox, zonePlayerCount)
            ProximityState.RESUMING -> drawProximityResumingOverlay(canvas, prox)
            ProximityState.CLEAR -> Unit
        }
    }

    private fun drawProximityWarningBanner(
        canvas: Canvas,
        prox: ProximitySnapshot,
        zoneLayout: PlayZoneLayout?,
    ) {
        val cx = GameSpace.WIDTH / 2f
        val cy = (zoneLayout?.nearLineY?.minus(76f) ?: 820f).coerceIn(720f, 940f)
        val halfW = 305f
        val pulse = 0.5f + 0.5f * sin((SystemClock.uptimeMillis() % 800L) / 800f * (2f * PI.toFloat()))
        val borderColor = ColorUtils.setAlphaComponent(0xFFFB7185.toInt(), (180 + pulse * 75).toInt())
        ArcadeArt.drawGlassPill(canvas, cx - halfW, cy - 30f, cx + halfW, cy + 32f, 22f, 0xEC3B0C18.toInt(), borderColor, 3.5f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Too close to the screen · Step back", "خیلی به صفحه نزدیک هستید · عقب بروید"),
            cx, cy + 8f, 27f, 0xFFFFE4E6.toInt(), outlineWidth = 4f,
        )
        if (prox.progress > 0f) {
            val barL = cx - halfW + 24f
            val barR = cx + halfW - 24f
            proxFillPaint.color = 0x55000000
            proxRect.set(barL, cy + 19f, barR, cy + 25f)
            canvas.drawRoundRect(proxRect, 3f, 3f, proxFillPaint)
            proxFillPaint.color = 0xFFFB7185.toInt()
            proxRect.set(barL, cy + 19f, barL + (barR - barL) * prox.progress.coerceIn(0f, 1f), cy + 25f)
            canvas.drawRoundRect(proxRect, 3f, 3f, proxFillPaint)
        }
    }

    private fun drawProximityPausedOverlay(
        canvas: Canvas,
        prox: ProximitySnapshot,
        zonePlayerCount: Int,
    ) {
        val pulse = 0.5f + 0.5f * sin((SystemClock.uptimeMillis() % 900L) / 900f * (2f * PI.toFloat()))
        proxFillPaint.color = 0x920A0E1C.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, proxFillPaint)

        val cx = GameSpace.WIDTH / 2f
        val borderCol = ColorUtils.setAlphaComponent(0xFFFB7185.toInt(), (210 + pulse * 45).toInt())
        ArcadeArt.drawGlassPill(canvas, 400f, 96f, 1520f, 636f, 40f, 0xEE1A0B14.toInt(), borderCol, 5f)
        ArcadeArt.drawGlassPill(canvas, cx - 250f, 118f, cx + 250f, 162f, 22f, 0xFF3F1221.toInt(), 0xFFFDA4AF.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Paused · Distance check", "متوقف شد · بررسی فاصله"),
            cx, 149f, 24f, 0xFFFFE4E6.toInt(), outlineWidth = 3f,
        )

        ArcadeArt.drawOutlinedText(canvas, tr("You are too close to the screen", "خیلی به صفحه نزدیک هستید"), cx, 300f, 60f, 0xFFFFE4E6.toInt(), outlineWidth = 8f)
        val whoMsg = when {
            prox.tooCloseSlots.size == 1 && zonePlayerCount > 1 ->
                tr(
                    "Player ${prox.tooCloseSlots[0] + 1}: take two steps back",
                    "${AppLocale.playerLabel(prox.tooCloseSlots[0])}: دو قدم عقب بروید",
                )
            prox.tooCloseSlots.size > 1 ->
                tr(
                    "Players ${prox.tooCloseSlots.joinToString(" & ") { "P${it + 1}" }}: take two steps back",
                    "بازیکنان ${prox.tooCloseSlots.joinToString(" و ") { AppLocale.playerTag(it) }}: دو قدم عقب بروید",
                )
            else ->
                tr("Take two steps back to continue", "برای ادامه دو قدم عقب بروید")
        }
        ArcadeArt.drawOutlinedText(canvas, whoMsg, cx, 380f, 34f, Studio.TEXT_MUTED, outlineWidth = 4f)

        // Live distance meter bar: left 64% green safe zone, right 36% red danger zone
        val barL = 500f
        val barR = 1420f
        val barW = barR - barL
        val barT = 486f
        val barB = 528f
        val safeFraction = 0.64f
        val threshX = barL + barW * safeFraction

        ArcadeArt.drawOutlinedText(canvas, tr("Safe distance", "فاصله امن"), (barL + threshX) * 0.5f, barT - 12f, 20f, 0xFF86EFAC.toInt(), outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("Too close", "خیلی نزدیک"), (threshX + barR) * 0.5f, barT - 12f, 20f, 0xFFFDA4AF.toInt(), outlineWidth = 3f)

        proxFillPaint.color = 0xAA14532D.toInt()
        proxRect.set(barL, barT, threshX, barB)
        canvas.drawRect(proxRect, proxFillPaint)

        proxFillPaint.color = 0xAA7F1D1D.toInt()
        proxRect.set(threshX, barT, barR, barB)
        canvas.drawRect(proxRect, proxFillPaint)

        proxStrokePaint.strokeWidth = 3f
        proxStrokePaint.color = 0xCC94A3B8.toInt()
        proxRect.set(barL, barT, barR, barB)
        canvas.drawRoundRect(proxRect, 14f, 14f, proxStrokePaint)

        proxStrokePaint.strokeWidth = 4.5f
        proxStrokePaint.color = Color.WHITE
        canvas.drawLine(threshX, barT - 5f, threshX, barB + 5f, proxStrokePaint)

        val normPos = if (prox.closestRatio <= 1f) {
            ((prox.closestRatio - 0.4f) / 0.6f).coerceIn(0f, 1f) * safeFraction
        } else {
            safeFraction + ((prox.closestRatio - 1f) / 0.5f).coerceIn(0f, 1f) * (1f - safeFraction)
        }
        val dotX = barL + barW * normPos.coerceIn(0.03f, 0.97f)
        val dotY = (barT + barB) * 0.5f
        proxFillPaint.color = Color.WHITE
        canvas.drawCircle(dotX, dotY, 17f, proxFillPaint)
        proxFillPaint.color = if (prox.closestRatio <= ProximityGuard.RESUME_HYSTERESIS_RATIO) 0xFF4ADE80.toInt() else 0xFFFB7185.toInt()
        canvas.drawCircle(dotX, dotY, 12f, proxFillPaint)

        ArcadeArt.drawOutlinedText(
            canvas,
            tr("The session resumes as soon as you step back", "به‌محض عقب رفتن، جلسه ادامه می‌یابد"),
            cx,
            594f,
            27f,
            0xFFE2E8F0.toInt(),
            outlineWidth = 4f,
        )
    }

    private fun drawProximityResumingOverlay(canvas: Canvas, prox: ProximitySnapshot) {
        proxFillPaint.color = 0x66061A14.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, proxFillPaint)

        val cx = GameSpace.WIDTH / 2f
        ArcadeArt.drawGlassPill(canvas, 510f, 180f, 1410f, 580f, 40f, 0xEE09221A.toInt(), 0xFF4ADE80.toInt(), 5f)
        ArcadeArt.drawArcRing(canvas, cx, 305f, 64f, 13f, prox.progress, 0x44FFFFFF, 0xFF4ADE80.toInt())
        ArcadeArt.drawOutlinedText(canvas, "${prox.resumeSecondsLeft}", cx, 327f, 64f, 0xFF4ADE80.toInt(), outlineWidth = 6f)
        ArcadeArt.drawOutlinedText(canvas, tr("Distance OK", "فاصله مناسب است"), cx, 444f, 56f, 0xFF7BF1A8.toInt(), outlineWidth = 7f)
        ArcadeArt.drawOutlinedText(canvas, tr("Resuming the session…", "ادامه جلسه…"), cx, 504f, 30f, Color.WHITE, outlineWidth = 4f)
    }

    private fun drawRosterOverlays(canvas: Canvas, engine: GameEngine) {
        if (!engine.usesLiveRoster) return
        val roster = engine.roster

        if (roster.waitingForFirstPlayer) {
            val cx = GameSpace.WIDTH / 2f
            val subtitle = if (roster.maxGameSlots <= 1) {
                ""
            } else {
                tr(
                    "Up to ${roster.maxGameSlots} people can join, each by raising a hand",
                    "تا ${AppLocale.num(roster.maxGameSlots)} نفر می‌توانند با بالا بردن دست بپیوندند",
                )
            }
            // A compact prompt under the session's own start card.
            val title = tr("Raise one hand to begin", "برای شروع یک دست را بالا ببرید")
            val titleW = Studio.measure(title, 34f, Studio.Weight.SEMIBOLD)
            val boxW = maxOf(titleW + 120f, if (roster.maxGameSlots > 1) Studio.measure(subtitle, 24f) + 80f else 0f)
            val boxH = if (roster.maxGameSlots > 1) 118f else 84f
            val top = SessionHud.BEGIN_PROMPT_TOP
            Studio.panel(canvas, cx - boxW / 2f, top, cx + boxW / 2f, top + boxH, 24f, color = 0xF0121418.toInt(), border = ColorUtils.setAlphaComponent(Studio.ACCENT, 0x66), borderWidth = 2f)
            Studio.dot(canvas, cx - titleW / 2f - 26f, top + 42f, 9f, Studio.ACCENT)
            Studio.text(canvas, title, cx, top + 54f, 34f, Studio.TEXT, Studio.Weight.SEMIBOLD, Paint.Align.CENTER)
            if (roster.maxGameSlots > 1) {
                Studio.text(canvas, subtitle, cx, top + 96f, 24f, Studio.TEXT_MUTED, Studio.Weight.MEDIUM, Paint.Align.CENTER)
            }
        }

        val missing = roster.missingSlots
        val bannerGraceMs = if (roster.hasActivePlayers) {
            engine.settings.playerLossToleranceMs
        } else {
            (engine.settings.playerSignalGapSeconds * 1000).toLong()
        }
        val visibleMissing = roster.missingSlotsSince(bannerGraceMs)
        if (roster.pausedForMissingPlayers && !engine.proximity.isGamePaused && !engine.exitTracker.isOverlayVisible) {
            canvas.drawColor(0x88060B16.toInt())
            val cx = GameSpace.WIDTH / 2f
            val pausedSlots = roster.pausedSlots.ifEmpty { missing }
            val names = pausedSlots.joinToString(tr(" & ", " و ")) { AppLocale.playerTag(it) }.ifEmpty { tr("Player", "بازیکن") }
            ArcadeArt.drawGlassPill(canvas, 310f, 300f, 1610f, 745f, 44f, 0xEC101C32.toInt(), 0xFFFFD166.toInt(), 4.5f)
            ArcadeArt.drawOutlinedText(canvas, tr("Training is paused", "تمرین متوقف شد"), cx, 425f, 76f, Studio.TEXT, outlineWidth = 8f)
            ArcadeArt.drawOutlinedText(canvas, tr("Lost tracking for $names", "ردیابی $names قطع شد"), cx, 515f, 40f, Color.WHITE, outlineWidth = 4.5f)
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("Face the camera & raise one hand to continue", "رو به دوربین بایستید و یک دست را بالا ببرید"),
                cx,
                605f,
                38f,
                0xFFBAE6FD.toInt(),
                outlineWidth = 4.5f,
            )
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("Your progress and timer are saved", "پیشرفت و زمان شما ذخیره شده است"),
                cx,
                682f,
                28f,
                0xFF94A3B8.toInt(),
                outlineWidth = 3f,
            )
        } else if (visibleMissing.isNotEmpty() && !engine.proximity.isGamePaused && !engine.exitTracker.isOverlayVisible) {
            val cx = GameSpace.WIDTH / 2f
            val names = visibleMissing.joinToString(tr(" & ", " و ")) { AppLocale.playerTag(it) }
            val msg = if (roster.hasActivePlayers) {
                tr("$names untracked · Raise one hand to rejoin", "$names خارج از کادر · برای بازگشت دست را بالا ببر")
            } else {
                tr("Waiting for $names · Face the camera", "در انتظار $names · رو به دوربین بایست")
            }
            ArcadeArt.drawGlassPill(canvas, cx - 390f, 254f, cx + 390f, 310f, 22f, 0xE80D182A.toInt(), 0xFF38BDF8.toInt(), 3f)
            ArcadeArt.drawOutlinedText(canvas, msg, cx, 291f, 27f, Color.WHITE, outlineWidth = 3f)
        }

        for (cand in roster.joinCandidates) {
            val pColor = Palette.player(cand.targetSlot)
            val rx = cand.headX.coerceIn(190f, GameSpace.WIDTH - 190f)
            val ry = (cand.headY - 82f).coerceIn(130f, GameSpace.HEIGHT - 160f)
            val tag = AppLocale.playerTag(cand.targetSlot)
            val label = when {
                cand.isResume -> tr("Resuming $tag…", "ادامه $tag…")
                cand.isReclaim -> tr("Rejoining $tag…", "بازگشت $tag…")
                else -> tr("Joining $tag…", "ورود $tag…")
            }
            ArcadeArt.drawGlassPill(canvas, rx - 175f, ry - 64f, rx + 175f, ry + 78f, 28f, 0xE80D182A.toInt(), pColor, 3.5f)
            ArcadeArt.drawArcRing(canvas, rx, ry - 12f, 36f, 9f, cand.progress, 0x44FFFFFF, pColor)
            ArcadeArt.drawOutlinedText(canvas, tag, rx, ry - 1f, 26f, Color.WHITE, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(canvas, label, rx, ry + 56f, 25f, pColor, outlineWidth = 3.5f)
        }

        val nextSlot = roster.nextOpenSlot
        if (roster.hasActivePlayers && nextSlot != null && roster.hasUnenrolledSpectator &&
            roster.joinCandidates.isEmpty() && !engine.exitTracker.isOverlayVisible
        ) {
            ArcadeArt.drawGlassPill(canvas, 1320f, 996f, 1894f, 1056f, 22f, 0xD80D182A.toInt(), Palette.player(nextSlot), 2.5f)
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("Raise a hand to join as P${nextSlot + 1}", "برای ورود به‌عنوان ${AppLocale.playerTag(nextSlot)} دست را بالا ببرید"),
                1607f,
                1036f,
                25f,
                Color.WHITE,
                outlineWidth = 3.5f,
            )
        }

        val toast = engine.rosterToastText
        val toastMs = engine.rosterToastMs
        if (toast != null && toastMs > 0L) {
            val alpha = ((toastMs / 450f).coerceIn(0f, 1f) * 255f).toInt()
            val cx = GameSpace.WIDTH / 2f
            ArcadeArt.drawGlassPill(
                canvas,
                cx - 255f,
                186f,
                cx + 255f,
                242f,
                24f,
                ColorUtils.setAlphaComponent(0xFF0E1D38.toInt(), (alpha * 228) / 255),
                ColorUtils.setAlphaComponent(engine.rosterToastColor, alpha),
                3f,
            )
            ArcadeArt.drawOutlinedText(
                canvas,
                toast,
                cx,
                223f,
                28f,
                ColorUtils.setAlphaComponent(engine.rosterToastColor, alpha),
                outlineWidth = 4f,
            )
        }
    }

    /** Degraded modes are always visible on the play screen, not only on the phone. */
    private fun drawFallbackBadges(canvas: Canvas) {
        val fallbacks = engine.notices.items.value.filter { it.fallback || it.level == NoticeLevel.ERROR }
        val rtl = AppLocale.isPersian
        fallbacks.take(3).forEachIndexed { i, n ->
            // The menus say at the bottom what to do next, so there it goes to the top.
            val y = if (engine.menuVisible) 26f + i * 32f else GameSpace.HEIGHT - 18f - i * 32f
            Studio.text(
                canvas, "⚠ ${n.message}", if (rtl) GameSpace.WIDTH - 24f else 24f, y, 22f,
                Studio.WARN, Studio.Weight.MEDIUM, if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT, maxWidth = GameSpace.WIDTH - 48f,
            )
        }
    }

    private fun isBoneWrong(a: Int, b: Int, wrong: Set<BodyPart>, screenLeftIsAnatLeft: Boolean): Boolean {
        val leftArm = if (screenLeftIsAnatLeft) BodyPart.SCREEN_LEFT_ARM else BodyPart.SCREEN_RIGHT_ARM
        val rightArm = if (screenLeftIsAnatLeft) BodyPart.SCREEN_RIGHT_ARM else BodyPart.SCREEN_LEFT_ARM
        val leftLeg = if (screenLeftIsAnatLeft) BodyPart.SCREEN_LEFT_LEG else BodyPart.SCREEN_RIGHT_LEG
        val rightLeg = if (screenLeftIsAnatLeft) BodyPart.SCREEN_RIGHT_LEG else BodyPart.SCREEN_LEFT_LEG
        return when {
            a == PoseLandmarks.LEFT_SHOULDER && b == PoseLandmarks.RIGHT_SHOULDER ->
                BodyPart.SHOULDERS in wrong || BodyPart.TRUNK in wrong
            (a == PoseLandmarks.LEFT_SHOULDER && b == PoseLandmarks.LEFT_ELBOW) ||
                (a == PoseLandmarks.LEFT_ELBOW && b == PoseLandmarks.LEFT_WRIST) ||
                (a == PoseLandmarks.LEFT_WRIST && b == PoseLandmarks.LEFT_INDEX) -> leftArm in wrong
            (a == PoseLandmarks.RIGHT_SHOULDER && b == PoseLandmarks.RIGHT_ELBOW) ||
                (a == PoseLandmarks.RIGHT_ELBOW && b == PoseLandmarks.RIGHT_WRIST) ||
                (a == PoseLandmarks.RIGHT_WRIST && b == PoseLandmarks.RIGHT_INDEX) -> rightArm in wrong
            (a == PoseLandmarks.LEFT_HIP && b == PoseLandmarks.LEFT_KNEE) ||
                (a == PoseLandmarks.LEFT_KNEE && b == PoseLandmarks.LEFT_ANKLE) ||
                (a == PoseLandmarks.LEFT_ANKLE && b == PoseLandmarks.LEFT_FOOT_INDEX) -> leftLeg in wrong
            (a == PoseLandmarks.RIGHT_HIP && b == PoseLandmarks.RIGHT_KNEE) ||
                (a == PoseLandmarks.RIGHT_KNEE && b == PoseLandmarks.RIGHT_ANKLE) ||
                (a == PoseLandmarks.RIGHT_ANKLE && b == PoseLandmarks.RIGHT_FOOT_INDEX) -> rightLeg in wrong
            (a == PoseLandmarks.LEFT_SHOULDER && b == PoseLandmarks.LEFT_HIP) ||
                (a == PoseLandmarks.RIGHT_SHOULDER && b == PoseLandmarks.RIGHT_HIP) ||
                (a == PoseLandmarks.LEFT_HIP && b == PoseLandmarks.RIGHT_HIP) -> BodyPart.TRUNK in wrong
            else -> false
        }
    }

    private fun isJointWrong(idx: Int, wrong: Set<BodyPart>, screenLeftIsAnatLeft: Boolean): Boolean {
        val leftArm = if (screenLeftIsAnatLeft) BodyPart.SCREEN_LEFT_ARM else BodyPart.SCREEN_RIGHT_ARM
        val rightArm = if (screenLeftIsAnatLeft) BodyPart.SCREEN_RIGHT_ARM else BodyPart.SCREEN_LEFT_ARM
        val leftLeg = if (screenLeftIsAnatLeft) BodyPart.SCREEN_LEFT_LEG else BodyPart.SCREEN_RIGHT_LEG
        val rightLeg = if (screenLeftIsAnatLeft) BodyPart.SCREEN_RIGHT_LEG else BodyPart.SCREEN_LEFT_LEG
        return when (idx) {
            PoseLandmarks.LEFT_SHOULDER -> leftArm in wrong || BodyPart.SHOULDERS in wrong || BodyPart.TRUNK in wrong
            PoseLandmarks.RIGHT_SHOULDER -> rightArm in wrong || BodyPart.SHOULDERS in wrong || BodyPart.TRUNK in wrong
            PoseLandmarks.LEFT_ELBOW, PoseLandmarks.LEFT_WRIST -> leftArm in wrong
            PoseLandmarks.RIGHT_ELBOW, PoseLandmarks.RIGHT_WRIST -> rightArm in wrong
            PoseLandmarks.LEFT_HIP -> leftLeg in wrong || BodyPart.TRUNK in wrong
            PoseLandmarks.RIGHT_HIP -> rightLeg in wrong || BodyPart.TRUNK in wrong
            PoseLandmarks.LEFT_KNEE, PoseLandmarks.LEFT_ANKLE -> leftLeg in wrong
            PoseLandmarks.RIGHT_KNEE, PoseLandmarks.RIGHT_ANKLE -> rightLeg in wrong
            else -> false
        }
    }

    private companion object {
        const val MISTAKE_YELLOW = 0xFFFACC15.toInt()
        val WRIST_JOINTS = intArrayOf(PoseLandmarks.LEFT_WRIST, PoseLandmarks.RIGHT_WRIST)
        val KEY_JOINTS = intArrayOf(
            PoseLandmarks.LEFT_SHOULDER, PoseLandmarks.RIGHT_SHOULDER,
            PoseLandmarks.LEFT_ELBOW, PoseLandmarks.RIGHT_ELBOW,
            PoseLandmarks.LEFT_WRIST, PoseLandmarks.RIGHT_WRIST,
            PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP,
            PoseLandmarks.LEFT_KNEE, PoseLandmarks.RIGHT_KNEE,
            PoseLandmarks.LEFT_ANKLE, PoseLandmarks.RIGHT_ANKLE,
        )
    }
}
