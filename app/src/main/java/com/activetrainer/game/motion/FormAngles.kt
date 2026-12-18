package com.activetrainer.game.motion

import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Joint angles measured on the camera picture (2D). The camera faces the user, so these are the angles seen in the
 * frontal plane: accurate for side-to-side shapes (Warrior II, Goddess, Triangle, arm raises) and not used for
 * bends toward the camera, which the picture foreshortens.
 *
 * "Left" and "right" are the screen sides of [MotionPose]; [FormCheckResult.cue] turns them into the user's sides.
 */
internal enum class BodyAngle {
    LEFT_ELBOW, RIGHT_ELBOW,

    /** Arm raise: 0° arm hanging by the side, 90° straight out, 180° straight overhead. */
    LEFT_SHOULDER, RIGHT_SHOULDER,
    LEFT_KNEE, RIGHT_KNEE,

    /** Side lean of the trunk from vertical. Negative leans to the screen's left, positive to its right. */
    TRUNK,

    /** Tilt of the shoulder line from horizontal, unsigned. */
    SHOULDER_LINE;

    val screenLeft: Boolean? get() = when (this) {
        LEFT_ELBOW, LEFT_SHOULDER, LEFT_KNEE -> true
        RIGHT_ELBOW, RIGHT_SHOULDER, RIGHT_KNEE -> false
        else -> null
    }

    /** Angle in degrees, or null when a needed body point is not visible. */
    fun measure(pose: MotionPose): Float? = when (this) {
        LEFT_ELBOW -> jointAngle(pose.left.shoulder, pose.left.elbow, pose.left.hand)
        RIGHT_ELBOW -> jointAngle(pose.right.shoulder, pose.right.elbow, pose.right.hand)
        LEFT_SHOULDER -> armRaise(pose.left.shoulder, pose.left.elbow, pose.leftLeg?.hip ?: pose.hipCenter)
        RIGHT_SHOULDER -> armRaise(pose.right.shoulder, pose.right.elbow, pose.rightLeg?.hip ?: pose.hipCenter)
        LEFT_KNEE -> pose.leftLeg?.let { jointAngle(it.hip, it.knee, it.ankle) }
        RIGHT_KNEE -> pose.rightLeg?.let { jointAngle(it.hip, it.knee, it.ankle) }
        TRUNK -> if (pose.measuredHip) trunkLean(pose.shoulderCenter, pose.hipCenter) else null
        SHOULDER_LINE -> lineTilt(pose.left.shoulder, pose.right.shoulder)
    }

    /** The body point the angle is shown at, in canvas coordinates. */
    fun anchor(pose: MotionPose): Point? = when (this) {
        LEFT_ELBOW -> pose.left.elbow
        RIGHT_ELBOW -> pose.right.elbow
        LEFT_SHOULDER -> pose.left.shoulder
        RIGHT_SHOULDER -> pose.right.shoulder
        LEFT_KNEE -> pose.leftLeg?.knee
        RIGHT_KNEE -> pose.rightLeg?.knee
        TRUNK -> Point((pose.shoulderCenter.x + pose.hipCenter.x) / 2f, (pose.shoulderCenter.y + pose.hipCenter.y) / 2f)
        SHOULDER_LINE -> pose.shoulderCenter
    }

    /** The two body points on either side of the joint, for drawing the angle arc. */
    fun arms(pose: MotionPose): Pair<Point, Point>? = when (this) {
        LEFT_ELBOW -> pair(pose.left.shoulder, pose.left.hand)
        RIGHT_ELBOW -> pair(pose.right.shoulder, pose.right.hand)
        LEFT_SHOULDER -> pair(pose.leftLeg?.hip ?: pose.hipCenter, pose.left.elbow)
        RIGHT_SHOULDER -> pair(pose.rightLeg?.hip ?: pose.hipCenter, pose.right.elbow)
        LEFT_KNEE -> pose.leftLeg?.let { pair(it.hip, it.ankle) }
        RIGHT_KNEE -> pose.rightLeg?.let { pair(it.hip, it.ankle) }
        else -> null
    }

    /** The same angle on the demo figure, so tests can check that the figure shows what we ask for. */
    fun measure(guide: PoseGuide): Float = when (this) {
        LEFT_ELBOW -> jointAngle(guide.leftArm.start, guide.leftArm.joint, guide.leftArm.end)!!
        RIGHT_ELBOW -> jointAngle(guide.rightArm.start, guide.rightArm.joint, guide.rightArm.end)!!
        LEFT_SHOULDER -> armRaise(guide.leftArm.start, guide.leftArm.joint, guide.leftLeg.start)!!
        RIGHT_SHOULDER -> armRaise(guide.rightArm.start, guide.rightArm.joint, guide.rightLeg.start)!!
        LEFT_KNEE -> jointAngle(guide.leftLeg.start, guide.leftLeg.joint, guide.leftLeg.end)!!
        RIGHT_KNEE -> jointAngle(guide.rightLeg.start, guide.rightLeg.joint, guide.rightLeg.end)!!
        TRUNK -> trunkLean(
            Point((guide.leftArm.start.x + guide.rightArm.start.x) / 2f, (guide.leftArm.start.y + guide.rightArm.start.y) / 2f),
            Point((guide.leftLeg.start.x + guide.rightLeg.start.x) / 2f, (guide.leftLeg.start.y + guide.rightLeg.start.y) / 2f),
        )!!
        SHOULDER_LINE -> lineTilt(guide.leftArm.start, guide.rightArm.start)!!
    }

    companion object {
        private fun pair(a: Point?, b: Point?): Pair<Point, Point>? = if (a != null && b != null) a to b else null

        /** Angle at [b] between [a] and [c], 0..180°. */
        fun jointAngle(a: Point?, b: Point?, c: Point?): Float? {
            if (a == null || b == null || c == null) return null
            return between(a.x - b.x, a.y - b.y, c.x - b.x, c.y - b.y)
        }

        /** Angle between the trunk side (shoulder to hip) and the upper arm (shoulder to elbow). */
        fun armRaise(shoulder: Point?, elbow: Point?, hip: Point?): Float? {
            if (shoulder == null || elbow == null || hip == null) return null
            return between(hip.x - shoulder.x, hip.y - shoulder.y, elbow.x - shoulder.x, elbow.y - shoulder.y)
        }

        fun trunkLean(shoulderCenter: Point, hipCenter: Point): Float? {
            val dx = shoulderCenter.x - hipCenter.x
            val dy = hipCenter.y - shoulderCenter.y
            if (hypot(dx, dy) < 1e-3f) return null
            return Math.toDegrees(atan2(dx, dy).toDouble()).toFloat()
        }

        fun lineTilt(a: Point, b: Point): Float? {
            val dx = abs(b.x - a.x)
            val dy = abs(b.y - a.y)
            if (hypot(dx, dy) < 1e-3f) return null
            return Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        }

        private fun between(ax: Float, ay: Float, bx: Float, by: Float): Float? {
            val la = hypot(ax, ay)
            val lb = hypot(bx, by)
            if (la < 1e-3f || lb < 1e-3f) return null
            val cos = ((ax * bx + ay * by) / (la * lb)).coerceIn(-1f, 1f)
            return Math.toDegrees(acos(cos).toDouble()).toFloat()
        }
    }
}

internal enum class AngleRule {
    /** Within tolerance of the target on either side. */
    NEAR,

    /** At least the target, less tolerance (straight knees and elbows, arms overhead). */
    AT_LEAST,

    /** At most the target, plus tolerance (deep bends, level shoulders). */
    AT_MOST,
}

/**
 * One form check: [angle] should be [target] degrees by [rule]. [toleranceScale] widens or narrows the user's
 * tolerance setting for joints that the camera measures less steadily. For [BodyAngle.TRUNK] the target is signed
 * and [AngleRule.AT_LEAST] means "at least this far toward the target's side".
 */
internal data class AngleTarget(
    val angle: BodyAngle,
    val target: Float,
    val rule: AngleRule = AngleRule.NEAR,
    val toleranceScale: Float = 1f,
)

internal enum class AngleVerdict { OK, TOO_SMALL, TOO_LARGE }

internal data class FormCheckResult(
    val target: AngleTarget,
    val measured: Float,
    val verdict: AngleVerdict,
    /** 1 inside tolerance, falling to 0 at three tolerances away. */
    val score: Float,
    /** Degrees past the tolerance band, for picking the most important correction. */
    val excess: Float,
) {
    val ok: Boolean get() = verdict == AngleVerdict.OK

    /** Short, specific correction such as "Bend your left knee more · 128° (aim 100°)". */
    fun cue(mirrored: Boolean): String {
        val side = sideName(target.angle, mirrored)
        val action = when (target.angle) {
            BodyAngle.LEFT_KNEE, BodyAngle.RIGHT_KNEE -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Bend your ${side.en} knee more", "زانوی ${side.fa} را بیشتر خم کنید")
                else -> tr("Straighten your ${side.en} knee", "زانوی ${side.fa} را صاف‌تر کنید")
            }
            BodyAngle.LEFT_ELBOW, BodyAngle.RIGHT_ELBOW -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Bend your ${side.en} elbow more", "آرنج ${side.fa} را بیشتر خم کنید")
                else -> tr("Straighten your ${side.en} arm", "دست ${side.fa} را صاف‌تر کنید")
            }
            BodyAngle.LEFT_SHOULDER, BodyAngle.RIGHT_SHOULDER -> when (verdict) {
                AngleVerdict.TOO_LARGE -> tr("Lower your ${side.en} arm", "دست ${side.fa} را پایین‌تر بیاورید")
                else -> tr("Raise your ${side.en} arm", "دست ${side.fa} را بالاتر ببرید")
            }
            BodyAngle.TRUNK -> trunkAction(mirrored)
            BodyAngle.SHOULDER_LINE -> tr("Level your shoulders", "شانه‌ها را هم‌سطح کنید")
        }
        return tr(
            "$action · ${degrees(measured)} (aim ${degrees(target.target)})",
            "$action · ${degrees(measured)} (هدف ${degrees(target.target)})",
        )
    }

    private fun trunkAction(mirrored: Boolean): String {
        if (target.target == 0f) return tr("Stand upright over your hips", "بالاتنه را صاف روی لگن نگه دارید")
        // A trunk target is "lean this far toward the target's side"; TOO_SMALL means not far enough.
        val toward = sideName(if (target.target < 0f) BodyAngle.LEFT_KNEE else BodyAngle.RIGHT_KNEE, mirrored)
        return when (verdict) {
            AngleVerdict.TOO_LARGE -> tr("Ease off the side bend", "خم شدن به پهلو را کمتر کنید")
            else -> tr("Lean further to your ${toward.en}", "بیشتر به سمت ${toward.fa} خم شوید")
        }
    }

    private class Side(val en: String, val fa: String)

    private fun sideName(angle: BodyAngle, mirrored: Boolean): Side {
        // In a mirrored picture the user's left is on the screen's left.
        val userLeft = angle.screenLeft == mirrored
        return if (userLeft) Side("left", "چپ") else Side("right", "راست")
    }

    companion object {
        fun degrees(value: Float): String {
            val n = abs(value).roundToInt()
            return tr("$n°", "${AppLocale.num(n)}°")
        }
    }
}

internal data class FormReport(val results: List<FormCheckResult>) {
    val measured: Boolean get() = results.isNotEmpty()
    val allOk: Boolean get() = results.all { it.ok }

    /** Mean score of the measured checks, or null when nothing could be measured. */
    val score: Float? get() = if (results.isEmpty()) null else results.sumOf { it.score.toDouble() }.toFloat() / results.size

    /** The check furthest outside its tolerance. */
    val worst: FormCheckResult? get() = results.filterNot { it.ok }.maxByOrNull { it.excess }

    companion object {
        val EMPTY = FormReport(emptyList())
    }
}

internal object FormChecker {
    /**
     * Measures every target the pose shows. Targets whose body points are hidden are left out, so a missing wrist
     * never fails a pose.
     */
    fun evaluate(targets: List<AngleTarget>, pose: MotionPose?, toleranceDegrees: Float): FormReport {
        if (pose == null || targets.isEmpty()) return FormReport.EMPTY
        return FormReport(targets.mapNotNull { evaluate(it, pose, toleranceDegrees) })
    }

    fun evaluate(target: AngleTarget, pose: MotionPose, toleranceDegrees: Float): FormCheckResult? {
        val measured = target.angle.measure(pose) ?: return null
        return judge(target, measured, toleranceDegrees)
    }

    fun judge(target: AngleTarget, measured: Float, toleranceDegrees: Float): FormCheckResult {
        val tol = (toleranceDegrees * target.toleranceScale).coerceAtLeast(1f)
        // Signed trunk targets are judged by how far the trunk leans toward the target's side.
        val flip = target.angle == BodyAngle.TRUNK && target.target < 0f
        val value = if (flip) -measured else measured
        val goal = if (flip) -target.target else target.target
        val below = goal - tol - value
        val above = value - goal - tol
        val (verdict, excess) = when (target.rule) {
            AngleRule.NEAR -> when {
                below > 0f -> AngleVerdict.TOO_SMALL to below
                above > 0f -> AngleVerdict.TOO_LARGE to above
                else -> AngleVerdict.OK to 0f
            }
            AngleRule.AT_LEAST -> if (below > 0f) AngleVerdict.TOO_SMALL to below else AngleVerdict.OK to 0f
            AngleRule.AT_MOST -> if (above > 0f) AngleVerdict.TOO_LARGE to above else AngleVerdict.OK to 0f
        }
        val score = (1f - excess / (2f * tol)).coerceIn(0f, 1f)
        return FormCheckResult(target, measured, verdict, score, excess)
    }
}
