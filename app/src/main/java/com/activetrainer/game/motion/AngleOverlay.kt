package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import com.activetrainer.game.GameSpace
import com.activetrainer.game.Studio
import com.activetrainer.i18n.tr
import com.activetrainer.pose.HandLandmarks
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Draws the checked joint angles on the user's body: an arc at each knee, elbow or shoulder with its angle in a
 * label, green inside tolerance and amber outside. Trunk and shoulder-level readouts appear when they are off, or
 * always when the pose asks for a lean. The limbs of a mistake are drawn in red whether or not the angles are shown.
 */
internal class AngleOverlay {
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 6f
    }
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    }
    private val limb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFFFACC15.toInt()
    }
    private val oval = RectF()

    fun draw(canvas: Canvas, pose: MotionPose, readout: AngleReadout, showAngles: Boolean, onlyWrong: Boolean = false) {
        for (result in readout.wrong) drawMistake(canvas, pose, result.target.angle)
        if (showAngles) drawAngles(canvas, pose, readout.report, readout.neutral, onlyWrong)
    }

    /** The two body segments that meet in the wrong joint, or the trunk, wide enough to see from across the room. */
    private fun drawMistake(canvas: Canvas, pose: MotionPose, angle: BodyAngle) {
        if (angle.handAngle) return
        limb.strokeWidth = (pose.torsoHeight * MISTAKE_WIDTH).coerceIn(8f, 26f)
        val joint = angle.anchor(pose) ?: return
        val ends = angle.arms(pose)
        when {
            ends != null -> {
                canvas.drawLine(joint.x, joint.y, ends.first.x, ends.first.y, limb)
                canvas.drawLine(joint.x, joint.y, ends.second.x, ends.second.y, limb)
            }
            angle == BodyAngle.SHOULDER_LINE || angle == BodyAngle.NECK ->
                canvas.drawLine(pose.left.shoulder.x, pose.left.shoulder.y, pose.right.shoulder.x, pose.right.shoulder.y, limb)
            else -> canvas.drawLine(pose.hipCenter.x, pose.hipCenter.y, pose.shoulderCenter.x, pose.shoulderCenter.y, limb)
        }
    }

    private fun drawAngles(canvas: Canvas, pose: MotionPose, report: FormReport, neutral: Set<AngleTarget>, onlyWrong: Boolean) {
        fun colorOf(result: FormCheckResult) = when {
            result.target in neutral -> Studio.TEXT
            result.ok -> Studio.GOOD
            else -> Studio.WARN
        }
        val shown = report.results.filterNot {
            (onlyWrong && it.ok) || (it.target.quiet && (it.ok || it.target in neutral))
        }
        val (hand, body) = shown.partition { it.target.angle.handAngle }
        for ((screenLeft, results) in hand.groupBy { it.target.angle.screenLeft == true }) {
            drawHand(canvas, pose, if (screenLeft) pose.left else pose.right, results, ::colorOf)
        }
        for (result in body) {
            val color = colorOf(result)
            when (result.target.angle) {
                BodyAngle.TRUNK -> if (!result.ok || result.target.target != 0f) drawTrunk(canvas, pose, result, color)
                BodyAngle.SHOULDER_LINE -> if (!result.ok) drawShoulderLine(canvas, pose, result, color)
                // Red limbs and the coach's words tell these better than their number.
                BodyAngle.TRUNK_FOLD, BodyAngle.NECK, BodyAngle.LEFT_KNEE_IN, BodyAngle.RIGHT_KNEE_IN -> Unit
                else -> drawJoint(canvas, pose, result, color)
            }
        }
    }

    private fun drawJoint(canvas: Canvas, pose: MotionPose, result: FormCheckResult, color: Int) {
        val joint = result.target.angle.anchor(pose) ?: return
        val (a, b) = result.target.angle.arms(pose) ?: return
        val ax = a.x - joint.x
        val ay = a.y - joint.y
        val bx = b.x - joint.x
        val by = b.y - joint.y
        val la = hypot(ax, ay)
        val lb = hypot(bx, by)
        if (la < 1f || lb < 1f) return

        val radius = (minOf(la, lb) * 0.45f).coerceIn(22f, 46f)
        val start = Math.toDegrees(atan2(ay, ax).toDouble()).toFloat()
        var sweep = Math.toDegrees(atan2(by, bx).toDouble()).toFloat() - start
        while (sweep > 180f) sweep -= 360f
        while (sweep < -180f) sweep += 360f
        oval.set(joint.x - radius, joint.y - radius, joint.x + radius, joint.y + radius)
        arc.color = color
        canvas.drawArc(oval, start, sweep, false, arc)

        if (result.target.angle == BodyAngle.LEFT_SHOULDER || result.target.angle == BodyAngle.RIGHT_SHOULDER) {
            // Over the middle of the upper arm, on the side away from the trunk, so the two shoulders never meet.
            var nx = -by / lb
            var ny = bx / lb
            val towardTrunk = nx * ax + ny * ay
            val outward = joint.x - pose.hipCenter.x
            if (towardTrunk > la * 0.2f || (towardTrunk >= -la * 0.2f && nx * outward < 0f)) {
                nx = -nx
                ny = -ny
            }
            label(canvas, FormCheckResult.degrees(result.measured), joint.x + bx * 0.5f + nx * 50f, joint.y + by * 0.5f + ny * 50f, color)
            return
        }

        // Put the label outside the angle, away from the two body segments.
        var dx = -(ax / la + bx / lb)
        var dy = -(ay / la + by / lb)
        var length = hypot(dx, dy)
        if (length < 0.3f) {
            // A nearly straight limb: step sideways, away from the body's midline.
            dx = -ay / la
            dy = ax / la
            val outward = joint.x - pose.hipCenter.x
            if (dx * outward < 0f) {
                dx = -dx
                dy = -dy
            }
            length = hypot(dx, dy)
        }
        label(canvas, FormCheckResult.degrees(result.measured), joint.x + dx / length * 74f, joint.y + dy / length * 74f, color)
    }

    /** A hand is too small on screen for arcs, so its readouts stack beside it, each with what it measures. */
    private fun drawHand(canvas: Canvas, pose: MotionPose, arm: Arm, results: List<FormCheckResult>, colorOf: (FormCheckResult) -> Int) {
        val anchor = arm.fingers?.points?.getOrNull(HandLandmarks.MIDDLE_MCP) ?: arm.hand ?: return
        // Beyond the outermost point of the arm, so hands held in front of the chest don't cover the arm's labels.
        val outward = if (arm.shoulder.x >= pose.hipCenter.x) 1f else -1f
        val xs = listOfNotNull(anchor.x, arm.elbow?.x, arm.shoulder.x)
        val edge = if (outward > 0f) xs.max() else xs.min()
        val top = anchor.y - (results.size - 1) * HAND_ROW / 2f
        results.forEachIndexed { i, result ->
            val name = when (result.target.angle) {
                BodyAngle.LEFT_FINGERS, BodyAngle.RIGHT_FINGERS -> tr("Fingers", "انگشت")
                BodyAngle.LEFT_FINGER_SPREAD, BodyAngle.RIGHT_FINGER_SPREAD -> tr("Spread", "باز")
                else -> tr("Wrist", "مچ")
            }
            val text = "$name ${FormCheckResult.degrees(result.measured)}"
            val width = Studio.measure(text, LABEL_SIZE, Studio.Weight.SEMIBOLD, tabular = true) + 30f
            label(canvas, text, edge + outward * (HAND_GAP + width / 2f), top + i * HAND_ROW, colorOf(result))
        }
    }

    private fun drawTrunk(canvas: Canvas, pose: MotionPose, result: FormCheckResult, color: Int) {
        val hip = pose.hipCenter
        val neck = pose.shoulderCenter
        guide.color = Studio.TEXT_MUTED
        canvas.drawLine(hip.x, hip.y, hip.x, hip.y - pose.torsoHeight * 1.1f, guide)
        arc.color = color
        canvas.drawLine(hip.x, hip.y, neck.x, neck.y, arc)
        val side = if (neck.x >= hip.x) 1f else -1f
        label(canvas, FormCheckResult.degrees(result.measured), hip.x + side * 90f, hip.y - pose.torsoHeight * 0.55f, color)
    }

    private fun drawShoulderLine(canvas: Canvas, pose: MotionPose, result: FormCheckResult, color: Int) {
        val l = pose.left.shoulder
        val r = pose.right.shoulder
        arc.color = color
        canvas.drawLine(l.x, l.y, r.x, r.y, arc)
        val level = minOf(l.y, r.y)
        guide.color = Studio.TEXT_MUTED
        canvas.drawLine(l.x - 30f, level, r.x + 30f, level, guide)
        label(canvas, FormCheckResult.degrees(result.measured), (l.x + r.x) / 2f, (l.y + r.y) / 2f + pose.torsoHeight * 0.28f, color)
    }

    private fun label(canvas: Canvas, value: String, cx: Float, cy: Float, color: Int) {
        val size = LABEL_SIZE
        val height = 48f
        val width = Studio.measure(value, size, Studio.Weight.SEMIBOLD, tabular = true) + 30f
        val left = (cx - width / 2f).coerceIn(8f, GameSpace.WIDTH - width - 8f)
        val top = (cy - height / 2f).coerceIn(8f, GameSpace.HEIGHT - height - 8f)
        Studio.roundRect(canvas, left, top, left + width, top + height, height / 2f, LABEL_BACKGROUND)
        Studio.outline(canvas, left, top, left + width, top + height, height / 2f, color, 2f)
        Studio.text(
            canvas, value, left + width / 2f, top + height / 2f + size * 0.36f, size, color,
            Studio.Weight.SEMIBOLD, Paint.Align.CENTER, shadow = false, tabular = true,
        )
    }

    private companion object {
        const val LABEL_BACKGROUND = 0xE00B0D10.toInt()
        const val LABEL_SIZE = 30f

        /** Of the trunk's length. */
        const val MISTAKE_WIDTH = 0.08f

        /** Space between the hand and its readouts, and between stacked readouts. */
        const val HAND_GAP = 40f
        const val HAND_ROW = 56f
    }
}
