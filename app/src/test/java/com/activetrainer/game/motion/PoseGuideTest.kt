package com.activetrainer.game.motion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun PoseGuide.toTestPose(scale: Float = 200f): MotionPose {
    fun Point.place() = Point(900f + x * scale, 550f + y * scale)
    fun GuideLimb.arm() = Arm(start.place(), end.place(), joint.place())
    fun GuideLimb.leg() = Leg(start.place(), joint.place(), end.place())
    return MotionPose(leftArm.arm(), rightArm.arm(), Point(900f, 550f), scale, leftLeg.leg(), rightLeg.leg())
}

/** The same body standing on the floor, as a camera sees it: guides keep the hips still, so a squat's feet would rise instead. */
internal fun PoseGuide.toGroundedPose(scale: Float = 200f): MotionPose = toTestPose(scale).onFloor(floorY = 900f)

internal fun MotionPose.onFloor(floorY: Float): MotionPose {
    val feet = listOfNotNull(leftLeg?.ankle?.y, rightLeg?.ankle?.y)
    val down = floorY - feet.average().toFloat()
    fun Point.lower() = Point(x, y + down)
    fun Arm.lower() = Arm(shoulder.lower(), hand?.lower(), elbow?.lower(), fingers?.let { HandShape(it.points.map { p -> p.lower() }, it.world) })
    fun Leg.lower() = Leg(hip.lower(), knee?.lower(), ankle?.lower(), foot?.lower())
    return copy(left = left.lower(), right = right.lower(), hipCenter = hipCenter.lower(), leftLeg = leftLeg?.lower(), rightLeg = rightLeg?.lower())
}

class PoseGuideTest {
    @Test
    fun advancedPosesMatchAtDifferentBodyScales() {
        val guides = listOf(PoseGuide.WARRIOR, PoseGuide.TREE, PoseGuide.GODDESS, PoseGuide.TRIANGLE,
            PoseGuide.CHAIR, PoseGuide.CRESCENT, PoseGuide.VICTORY_STAR)
        for (guide in guides) {
            for (version in listOf(guide, guide.mirrored())) {
                assertTrue(version.matches(version.toTestPose(120f), 0.3f))
                assertTrue(version.matches(version.toTestPose(280f), 0.3f))
            }
        }
    }

    @Test
    fun warriorRequiresTheRequestedKneeAndVisibleFeet() {
        val guide = PoseGuide.WARRIOR
        val matching = guide.toTestPose()
        assertFalse(guide.matches(PoseGuide.WARRIOR.mirrored().toTestPose(), 0.3f))
        assertFalse(guide.matches(matching.copy(leftLeg = matching.leftLeg?.copy(ankle = null)), 0.3f))
        assertFalse(guide.matches(PoseGuide.WINGS.toTestPose(), 0.3f))
    }

    @Test
    fun goddessRequiresBentElbowsAndAWideStance() {
        val guide = PoseGuide.GODDESS
        val matching = guide.toTestPose()
        assertFalse(guide.matches(matching.copy(right = PoseGuide.WINGS.toTestPose().right), 0.3f))
        assertFalse(guide.matches(matching.copy(rightLeg = PoseGuide.REST.toTestPose().rightLeg), 0.3f))
    }
}
