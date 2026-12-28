package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.activetrainer.game.ArcadeArt
import com.activetrainer.game.BodyPart
import com.activetrainer.game.GameSpace
import com.activetrainer.game.Palette
import com.activetrainer.game.PlayerFormHighlight
import com.activetrainer.game.Studio
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr

/** Resolved coach-panel cue for either a solo person or a multi-person group. */
internal data class GroupCue(
    val text: String,
    val color: Int,
    val targetSlot: Int? = null,
)

/**
 * Shared helpers for multi-person coaching: labels each person by tag + screen side ("P1 · Left" / "ب۱ · سمت چپ"),
 * chooses a clear coach-panel cue instead of hardcoding Player 1, and draws a focused callout pill above the head of
 * whoever needs attention or is currently being addressed by the coach.
 */
internal object GroupCoaching {
    /** Maps visible poses to their left-to-right [GroupPlace] when two or more people are training. */
    fun placesOf(poses: Map<Int, MotionPose>): Map<Int, GroupPlace> =
        groupPlaces(poses.mapValues { it.value.hipCenter.x })

    /** Compact player tag with screen side in group sessions ("P1 · Left" / "ب۱ · سمت چپ"), or plain tag solo. */
    fun tagWithPlace(slot: Int, place: GroupPlace?): String {
        val tag = AppLocale.playerTag(slot)
        return if (place == null) tag else "$tag · ${place.label}"
    }

    /** Maps a failed joint check to the screen-space body part that should glow yellow on the skeleton. */
    fun partOf(angle: BodyAngle): BodyPart = when (angle) {
        BodyAngle.LEFT_ELBOW, BodyAngle.LEFT_SHOULDER, BodyAngle.LEFT_FINGERS,
        BodyAngle.LEFT_FINGER_SPREAD, BodyAngle.LEFT_WRIST -> BodyPart.SCREEN_LEFT_ARM
        BodyAngle.RIGHT_ELBOW, BodyAngle.RIGHT_SHOULDER, BodyAngle.RIGHT_FINGERS,
        BodyAngle.RIGHT_FINGER_SPREAD, BodyAngle.RIGHT_WRIST -> BodyPart.SCREEN_RIGHT_ARM
        BodyAngle.LEFT_KNEE, BodyAngle.LEFT_KNEE_BEND, BodyAngle.LEFT_THIGH_RAISE,
        BodyAngle.LEFT_KNEE_IN -> BodyPart.SCREEN_LEFT_LEG
        BodyAngle.RIGHT_KNEE, BodyAngle.RIGHT_KNEE_BEND, BodyAngle.RIGHT_THIGH_RAISE,
        BodyAngle.RIGHT_KNEE_IN -> BodyPart.SCREEN_RIGHT_LEG
        BodyAngle.SHOULDER_LINE, BodyAngle.NECK -> BodyPart.SHOULDERS
        BodyAngle.TRUNK, BodyAngle.TRUNK_FOLD, BodyAngle.SAG,
        BodyAngle.LEFT_HIP, BodyAngle.RIGHT_HIP -> BodyPart.TRUNK
    }

    /** Builds a per-player form highlight from wrong joint checks, limb status, and spoken coach attention. */
    fun highlightFrom(
        slot: Int,
        wrongAngles: List<FormCheckResult> = emptyList(),
        status: LimbMatchStatus? = null,
        fault: SpokenFault? = null,
        attention: CoachAttention? = null,
    ): PlayerFormHighlight {
        val parts = HashSet<BodyPart>()
        for (w in wrongAngles) parts += partOf(w.target.angle)
        if (status != null) {
            if (!status.leftArm) parts += BodyPart.SCREEN_LEFT_ARM
            if (!status.rightArm) parts += BodyPart.SCREEN_RIGHT_ARM
            if (!status.leftLeg) parts += BodyPart.SCREEN_LEFT_LEG
            if (!status.rightLeg) parts += BodyPart.SCREEN_RIGHT_LEG
            if (!status.torso) parts += BodyPart.TRUNK
        }
        if (fault != null) {
            when (fault.kind) {
                FormFault.USE_ARMS -> {
                    parts += BodyPart.SCREEN_LEFT_ARM
                    parts += BodyPart.SCREEN_RIGHT_ARM
                }
                FormFault.USE_LEGS -> {
                    parts += BodyPart.SCREEN_LEFT_LEG
                    parts += BodyPart.SCREEN_RIGHT_LEG
                }
            }
        }
        val addressedWithMistake = attention != null && !attention.fixed && (attention.slot == null || attention.slot == slot)
        val hasMistake = parts.isNotEmpty() || fault != null || addressedWithMistake
        return PlayerFormHighlight(hasMistake, parts)
    }

    /**
     * Picks the cue for the coach panel.
     * - Solo: uses the single player's cue (unchanged from prior behavior).
     * - Group: shows who the coach is speaking to right now (with their side), or otherwise the visible person who
     *   currently needs a form adjustment, so Player 2+ feedback is never hidden behind Player 1.
     */
    fun panelCue(
        participants: Collection<Int>,
        poses: Map<Int, MotionPose>,
        attention: CoachAttention?,
        defaultCue: String,
        slotCue: (Int) -> String?,
        slotAligned: (Int) -> Boolean,
        slotHasFault: (Int) -> Boolean,
    ): GroupCue {
        val places = placesOf(poses)
        val group = places.size >= 2 || participants.size >= 2
        if (!group) {
            val solo = participants.firstOrNull() ?: poses.keys.firstOrNull() ?: 0
            val aligned = slotAligned(solo)
            return GroupCue(slotCue(solo) ?: defaultCue, if (aligned) Studio.GOOD else Studio.TEXT, null)
        }
        if (attention != null) {
            val target = attention.slot
            val prefix = if (target != null) {
                tagWithPlace(target, attention.place ?: places[target])
            } else {
                tr("Everyone", "همه")
            }
            val color = if (attention.fixed) Studio.GOOD else Studio.WARN
            return GroupCue("$prefix: ${attention.text}", color, target)
        }
        val visible = poses.keys.sortedBy { poses.getValue(it).hipCenter.x }
        if (visible.isEmpty()) return GroupCue(defaultCue, Studio.TEXT, null)
        if (visible.all(slotAligned)) {
            return GroupCue(tr("Everyone aligned!", "فرم همه عالیه!"), Studio.GOOD, null)
        }
        val needsFix = visible.firstOrNull { slotHasFault(it) }
            ?: visible.firstOrNull { !slotAligned(it) && slotCue(it) != null }
            ?: return GroupCue(defaultCue, Studio.TEXT, null)
        val cue = slotCue(needsFix) ?: return GroupCue(defaultCue, Studio.TEXT, null)
        val prefix = tagWithPlace(needsFix, places[needsFix])
        return GroupCue("$prefix: $cue", Studio.TEXT, needsFix)
    }

    /** Horizontal [minX, maxX] range that stays clear of the side coach panel (narrow or wide hand panel). */
    fun unobscuredXRange(avoidPanel: RectF?, margin: Float = 16f): ClosedFloatingPointRange<Float> {
        if (avoidPanel == null || avoidPanel.isEmpty) return margin..(GameSpace.WIDTH - margin)
        val anchoredLeft = avoidPanel.left <= 140f && avoidPanel.right < GameSpace.WIDTH - 240f
        val anchoredRight = avoidPanel.right >= GameSpace.WIDTH - 140f && avoidPanel.left > 240f
        val leftBound = if (anchoredLeft) avoidPanel.right + margin else margin
        val rightBound = if (anchoredRight) avoidPanel.left - margin else GameSpace.WIDTH - margin
        return if (rightBound > leftBound + 80f) leftBound..rightBound else margin..(GameSpace.WIDTH - margin)
    }

    /**
     * Draws a compact floating callout right above [slot]'s head tag in multi-person sessions:
     * - Bright highlighted pill when the coach is speaking directly to [slot] (amber for a fix, green when fixed).
     * - Subtle live-fix pill when [slot] has an active joint mistake even between spoken cues.
     * Draws nothing for solo sessions or when the person has no active callout.
     */
    fun drawBodyCallout(
        canvas: Canvas,
        pose: MotionPose,
        slot: Int,
        place: GroupPlace?,
        attention: CoachAttention?,
        liveFaultCue: String?,
        avoidPanel: RectF? = null,
    ) {
        if (place == null) return
        val addressedDirectly = attention != null && attention.slot == slot
        val addressedShared = attention != null && attention.slot == null && (attention.fixed || liveFaultCue != null)
        val text: String
        val accent: Int
        val speaking: Boolean
        when {
            addressedDirectly -> {
                text = attention.text
                accent = if (attention.fixed) Studio.GOOD else Studio.WARN
                speaking = true
            }
            addressedShared -> {
                text = attention.text
                accent = if (attention.fixed) Studio.GOOD else Studio.WARN
                speaking = true
            }
            liveFaultCue != null -> {
                text = liveFaultCue
                accent = Palette.player(slot)
                speaking = false
            }
            else -> return
        }

        val headY = pose.shoulderCenter.y - (pose.neck ?: (pose.torsoHeight * 0.35f))
        val headAnchor = Point(pose.shoulderCenter.x, headY)
        val bounds = unobscuredXRange(avoidPanel, 16f)
        val dotSpace = if (speaking) 24f else 0f
        val padX = 20f
        val maxTextW = minOf(460f, (bounds.endInclusive - bounds.start - padX * 2f - dotSpace).coerceAtLeast(160f))
        val fontSize = Studio.fit(text, maxTextW, if (speaking) 25f else 22f, 17f)
        val textW = minOf(Studio.measure(text, fontSize, Studio.Weight.SEMIBOLD), maxTextW)
        val pillW = textW + padX * 2f + dotSpace
        val pillH = if (speaking) 50f else 42f
        val minCx = bounds.start + pillW / 2f
        val maxCx = (bounds.endInclusive - pillW / 2f).coerceAtLeast(minCx)
        val cx = headAnchor.x.coerceIn(minCx, maxCx)
        // Sits cleanly above GameView's player head tag (which sits ~44..75px above the nose) and below the header bar.
        val bottom = (headAnchor.y - 92f).coerceIn(190f + pillH, GameSpace.HEIGHT - 28f)
        val top = bottom - pillH
        val left = cx - pillW / 2f
        val right = cx + pillW / 2f
        val bg = if (speaking) 0xF00B1322.toInt() else 0xD80D1626.toInt()
        val borderW = if (speaking) 3.5f else 2f

        if (speaking) {
            val halo = ColorUtils.setAlphaComponent(accent, 0x3A)
            Studio.roundRect(canvas, left - 5f, top - 5f, right + 5f, bottom + 5f, pillH / 2f + 5f, halo)
        }
        ArcadeArt.drawGlassPill(canvas, left, top, right, bottom, pillH / 2f, bg, accent, borderW)

        val rtl = AppLocale.isPersian
        val baseline = top + pillH / 2f + fontSize * 0.35f
        if (speaking) {
            val dotX = if (rtl) right - padX - 7f else left + padX + 7f
            Studio.dot(canvas, dotX, top + pillH / 2f, 7f, accent)
            val textX = if (rtl) right - padX - dotSpace else left + padX + dotSpace
            Studio.text(
                canvas, text, textX, baseline, fontSize, Color.WHITE, Studio.Weight.SEMIBOLD,
                if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT, maxWidth = maxTextW, shadow = false,
            )
        } else {
            Studio.text(
                canvas, text, cx, baseline, fontSize, Studio.TEXT, Studio.Weight.MEDIUM,
                Paint.Align.CENTER, maxWidth = maxTextW, shadow = false,
            )
        }
    }
}
