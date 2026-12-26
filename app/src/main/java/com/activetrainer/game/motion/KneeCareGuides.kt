package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3

/**
 * Demo poses for the knee-care floor routine. The sitting and lying-on-the-back moves are drawn side-on, facing the
 * screen's right with the working right leg (the screen-left limbs) nearest the viewer; the left-leg moves are the
 * mirror images, facing left. The side-lying leg lift is drawn from the front, lying on the left side, head to the
 * screen's right.
 */
internal object KneeCareGuides {
    private val hip = Point(0f, 0f)

    /** One unit of trunk leaning back [degrees] from upright, from the hips to the shoulders. */
    private fun shoulders(degrees: Float): Point {
        val rad = Math.toRadians(degrees.toDouble())
        return Point(-kotlin.math.sin(rad).toFloat(), -kotlin.math.cos(rad).toFloat())
    }

    /** A straight leg along the floor, the heel a touch lower than the hip joint. */
    private val legFlat = GuideLimb(hip, Point(0.86f, 0.03f), Point(1.72f, 0.06f))

    /** A leg lifted straight [degrees] off the floor. */
    private fun legRaised(degrees: Float): GuideLimb {
        val rad = Math.toRadians(degrees.toDouble())
        val dx = kotlin.math.cos(rad).toFloat()
        val dy = -kotlin.math.sin(rad).toFloat()
        return GuideLimb(hip, Point(0.86f * dx, 0.86f * dy), Point(1.72f * dx, 1.72f * dy))
    }

    /** Knee bent up, foot flat on the floor. */
    private val legBentUp = GuideLimb(hip, Point(0.61f, -0.61f), Point(1.15f, 0.06f))

    /** An arm reaching back from [shoulder] to a hand planted on the floor behind the hips. */
    private fun propArm(shoulder: Point) = GuideLimb(shoulder, Point(shoulder.x - 0.12f, shoulder.y + 0.45f), Point(shoulder.x - 0.17f, -0.053f))

    private fun sideOn(arm: GuideLimb, nearLeg: GuideLimb, farLeg: GuideLimb, shift: Float) =
        PoseGuide(arm, arm, nearLeg, farLeg, view = GuideView.FACING_RIGHT, centreShift = shift)
            .withSameHands(GuideHand.PROP_PALM)

    /** Long sitting, leaning back on the hands, both legs straight out: the quad set's resting position. */
    val LONG_SIT = sideOn(propArm(shoulders(30f)), legFlat, legFlat, shift = 0.55f)

    /** The quad set: the thigh tightened presses the knee down, which lifts the heel a little. */
    val QUAD_SET_PRESSED = sideOn(
        propArm(shoulders(30f)),
        GuideLimb(hip, Point(0.86f, 0.06f), Point(1.72f, 0.0f)),
        legFlat,
        shift = 0.55f,
    )

    /** Straight leg raise, start: sitting back a little more, the right leg straight on the floor, the left knee bent. */
    val LEG_RAISE_DOWN = sideOn(propArm(shoulders(40f)), legFlat, legBentUp, shift = 0.5f)

    /** Straight leg raise, top: the right leg lifted about a foot, knee kept straight. */
    val LEG_RAISE_UP = sideOn(propArm(shoulders(40f)), legRaised(35f), legBentUp, shift = 0.5f)

    /** The rolled towel under the knee, a little past it toward the thigh. */
    private val kneeRoll = StageProp(StageProp.Kind.ROLL, z = 0.40f, top = 0.13f)

    /** Short arc quad, start: a roll under the right knee bends it about 30 degrees, heel resting on the floor. */
    val SHORT_ARC_BENT = sideOn(
        propArm(shoulders(30f)),
        GuideLimb(hip, Point(0.841f, -0.179f), Point(1.659f, 0.087f)),
        legFlat,
        shift = 0.55f,
    ).copy(prop = kneeRoll)

    /** Short arc quad, top: the knee straightened over the roll, the heel lifted. */
    val SHORT_ARC_STRAIGHT = sideOn(
        propArm(shoulders(30f)),
        GuideLimb(hip, Point(0.841f, -0.179f), Point(1.682f, -0.358f)),
        legFlat,
        shift = 0.55f,
    ).copy(prop = kneeRoll)

    /** From a shoulder resting on the mat down to a palm resting on it, a little out from the body. */
    val SUPINE_ARM = ArmAim.Along(Vec3(0.10f, -0.155f, 1f), Vec3(0.06f, -0.155f, 1f))

    /** Lying on the back, arms along the floor toward the hips. */
    private val lyingArm = GuideLimb(Point(-1f, 0f), Point(-0.52f, 0.03f), Point(-0.06f, 0.05f), aim = SUPINE_ARM)

    /** Bridge, start: lying on the back with both knees bent and feet flat, palms flat on floor. */
    val BRIDGE_DOWN = PoseGuide(
        lyingArm, lyingArm,
        GuideLimb(hip, Point(0.553f, -0.659f), Point(1.01f, 0.07f)),
        GuideLimb(hip, Point(0.553f, -0.659f), Point(1.01f, 0.07f)),
        view = GuideView.FACING_RIGHT,
        centreShift = 0.05f,
        leftFoot = FootPose.FLAT,
        rightFoot = FootPose.FLAT,
    ).withSameHands(GuideHand.MAT_FLAT)

    /** The hips lifted until shoulders, hips and knees line up, about 25 degrees up from the floor. */
    private val bridgeShoulder = Point(-0.906f, 0.423f)
    private val bridgeArm = GuideLimb(bridgeShoulder, Point(-0.46f, 0.46f), Point(-0.02f, 0.48f), aim = SUPINE_ARM)
    private val bridgeLeg = GuideLimb(hip, Point(0.779f, -0.363f), Point(0.98f, 0.473f))

    val BRIDGE_UP = PoseGuide(
        bridgeArm, bridgeArm, bridgeLeg, bridgeLeg,
        view = GuideView.FACING_RIGHT,
        centreShift = 0.05f,
        leftFoot = FootPose.FLAT,
        rightFoot = FootPose.FLAT,
        // The back of the head stays on the mat while the trunk slopes up from the shoulders.
        headPitch = 25f,
    ).withSameHands(GuideHand.MAT_FLAT)

    /** Single-leg bridge, start: right foot planted, left leg held straight out from the bent hip. */
    val SINGLE_BRIDGE_DOWN = BRIDGE_DOWN.copy(
        rightLeg = GuideLimb(hip, Point(0.553f, -0.659f), Point(1.106f, -1.318f)),
        rightFoot = FootPose.POINTED,
    )

    /** Single-leg bridge, top: hips lifted on the right leg, the left leg in line with the body. */
    val SINGLE_BRIDGE_UP = BRIDGE_UP.copy(
        rightLeg = GuideLimb(hip, Point(0.779f, -0.363f), Point(1.558f, -0.727f)),
        rightFoot = FootPose.POINTED,
    )

    /**
     * Side-lying leg lift, drawn as a standing pose and then laid down on the left side: legs long and stacked, the
     * bottom arm folded under the head, the top hand on the floor before the chest. (A bottom knee bent for balance
     * points at the camera, where neither the demo nor the camera can show the bend.)
     */
    private fun sideLying(topLegDegrees: Float): PoseGuide {
        val topHip = Point(-0.22f, 0f)
        val rad = Math.toRadians(topLegDegrees.toDouble())
        val dx = -kotlin.math.sin(rad).toFloat()
        val dy = kotlin.math.cos(rad).toFloat()
        val topLeg = GuideLimb(topHip, Point(topHip.x + 0.86f * dx, 0.86f * dy), Point(topHip.x + 1.72f * dx, 1.72f * dy))
        return PoseGuide(
            GuideLimb(Point(-0.38f, -1f), Point(-0.20f, -0.75f), Point(0.25f, -0.70f)),
            GuideLimb(Point(0.38f, -1f), Point(0.39f, -1.47f), Point(0.23f, -1.79f)),
            topLeg,
            GuideLimb(Point(0.22f, 0f), Point(0.25f, 0.86f), Point(0.28f, 1.72f)),
        ).rotated(87.5f).copy(
            centreShift = -0.2f,
            // Top hand planted flat on the floor in front of the chest; bottom hand cradling under the head.
            leftHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT, bend = 72f),
            rightHand = GuideHand(knuckles = 0.25f, joints = 0.28f, palm = GuideHand.SCREEN_LEFT),
        )
    }

    /** Side-lying hip abduction, start: the top (right) leg straight, resting along the line of the body. */
    val SIDE_LYING_DOWN = sideLying(0f)

    /** The top leg lifted about 35 degrees toward the ceiling, heel leading. */
    val SIDE_LYING_UP = sideLying(35f)
}
