package com.activetrainer.game.figure

import com.activetrainer.game.motion.AngleTarget
import com.activetrainer.game.motion.Arm
import com.activetrainer.game.motion.BodyAngle
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskExerciseDetector
import com.activetrainer.game.motion.DeskForms
import com.activetrainer.game.motion.FormChecker
import com.activetrainer.game.motion.GuideView
import com.activetrainer.game.motion.HandDemos
import com.activetrainer.game.motion.HandRoutine
import com.activetrainer.game.motion.HandShape
import com.activetrainer.game.motion.KneeCareGuides
import com.activetrainer.game.motion.Leg
import com.activetrainer.game.motion.MorningExercise
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.RepMoment
import com.activetrainer.game.motion.WorkoutForms
import com.activetrainer.game.motion.WorkoutGuides
import com.activetrainer.game.motion.YogaPose
import com.activetrainer.pose.HandPoint3
import com.activetrainer.settings.DemoCoach
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class DemoFigureTest(private val coach: DemoCoach) {
    private val bytes = Coaches.file(coach).readBytes()
    private val asset = Coaches.wearing(coach)
    private val skeleton = FigureSkeleton(asset)

    @Test
    fun `arm span stays close to standing height`() {
        val x = (0 until asset.vertexCount).map { asset.positions[it * 3] }
        val y = (0 until asset.vertexCount).map { asset.positions[it * 3 + 1] }
        assertEquals(y.max() - y.min(), x.max() - x.min(), 0.05f)
    }

    @Test
    fun `jumping jack takes off twice and lands with flexed knees`() {
        val clip = asset.clips.getValue("jumping-jacks")
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        fun at(cycle: Float): Pair<Float, Float> {
            FigurePoser.fromClip(skeleton, clip, cycle * clip.durationMs, pose)
            skeleton.globals(pose, globals)
            val ankle = Mat4.translation(globals, skeleton.foot[0] * 16)
            return pose.pelvis.y to ankle.x
        }
        for (landing in listOf(0f, 0.5f)) {
            assertTrue(at(landing + 0.25f).first > at(landing).first + 0.08f)
        }
        assertTrue(at(0f).second > at(0.5f).second + 0.22f)
        assertEquals(at(0f).first, at(1f).first, 1e-4f)
    }

    @Test
    fun `asset holds a skinned mannequin with weights that sum to one`() {
        assertEquals(78, asset.bones.size)
        assertTrue(asset.vertexCount > 5000)
        for (v in 0 until asset.vertexCount) {
            val sum = (0 until 4).sumOf { asset.weights[v * 4 + it].toDouble() }
            assertEquals("vertex $v", 1.0, sum, 1e-3)
        }
    }

    /** The globals of a figure standing as it was sculpted: each bone where its inverse bind matrix starts from, turned as one by [turn]. */
    private fun sculpted(turn: Quat = Quat.IDENTITY, shift: Vec3 = Vec3.ZERO): FloatArray {
        val out = FloatArray(asset.bones.size * 16)
        val move = FloatArray(16)
        Mat4.compose(move, 0, shift, turn, Vec3(1f, 1f, 1f))
        for ((b, bone) in asset.bones.withIndex()) {
            val m = bone.inverseBind
            val back = FloatArray(16)
            for (r in 0..2) {
                for (c in 0..2) back[c * 4 + r] = m[r * 4 + c]
                back[12 + r] = -(m[r * 4] * m[12] + m[r * 4 + 1] * m[13] + m[r * 4 + 2] * m[14])
            }
            back[15] = 1f
            Mat4.multiply(out, b * 16, move, 0, back, 0)
        }
        return out
    }

    @Test
    fun `skin moved as one keeps its sculpted shape`() {
        val turn = Quat.axisAngle(Vec3(0.3f, 1f, -0.2f), 1.1f)
        val shift = Vec3(0.4f, -0.2f, 0.7f)
        val positions = FloatArray(asset.vertexCount * 3)
        val normals = FloatArray(asset.vertexCount * 3)
        FigureSkin(asset).skin(sculpted(turn, shift), positions, normals)
        fun at(a: FloatArray, v: Int) = Vec3(a[v * 3], a[v * 3 + 1], a[v * 3 + 2])
        for (v in 0 until asset.vertexCount) {
            val moved = turn.rotate(at(asset.bindPositions, v)) + shift
            assertEquals("place of $v", 0f, (moved - at(positions, v)).length, 1e-4f)
            assertEquals("facing of $v", 1f, turn.rotate(at(asset.bindNormals, v)).dot(at(normals, v)), 1e-3f)
        }
    }

    @Test
    fun `an outfit bends the way the whole figure does`() {
        val whole = Coaches.whole(coach)
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        FigurePoser.fromGuide(skeleton, WorkoutGuides.SQUAT_DOWN, pose)
        skeleton.globals(pose, globals)
        fun skinned(a: FigureAsset) = FloatArray(a.vertexCount * 3).also { a.skin.skin(globals, it, FloatArray(it.size)) }
        fun key(a: FigureAsset, v: Int) = listOf(a.bindPositions[v * 3], a.bindPositions[v * 3 + 1], a.bindPositions[v * 3 + 2], a.material[v].toFloat(), a.uv[v * 2])
        val all = skinned(whole)
        val placeOf = (0 until whole.vertexCount).groupBy { key(whole, it) }
        for (outfit in Outfit.entries) {
            val asset = Coaches.wearing(coach, outfit)
            val worn = skinned(asset)
            assertTrue("$outfit leaves out what it hides", asset.vertexCount < whole.vertexCount)
            for (v in asset.indices.map { it.toInt() and 0xFFFF }.distinct()) {
                val off = placeOf.getValue(key(asset, v)).minOf { w -> (0..2).maxOf { abs(worn[v * 3 + it] - all[w * 3 + it]) } }
                assertTrue("$outfit vertex $v is $off m off", off < 0.004f)
            }
        }
    }

    @Test
    fun `a folded elbow keeps its flesh`() {
        val pose = FigurePose(skeleton.boneCount).also { it.set(skeleton.restPose) }
        val straight = FloatArray(skeleton.boneCount * 16).also { skeleton.globals(pose, it) }
        val elbow = skeleton.lowerArm[1]
        pose.rotations[elbow] = Quat.axisAngle(Vec3(0f, -1f, 0f), Math.toRadians(110.0).toFloat())
        val folded = FloatArray(skeleton.boneCount * 16).also { skeleton.globals(pose, it) }
        // The bare arm about the elbow. The joint is the one point both halves turn about, so only the bend changes the space.
        val joint = skeleton.restPosition[elbow]
        fun corner(i: Int) = asset.twin[asset.indices[i].toInt() and 0xFFFF]
        fun at(p: FloatArray, v: Int) = Vec3(p[v * 3], p[v * 3 + 1], p[v * 3 + 2]) - joint
        val arm = (asset.indices.indices step 3).filter { t ->
            asset.material[corner(t)] == FigureAsset.SKIN && (0..2).all { at(asset.positions, corner(t + it)).length < 0.15f }
        }
        fun skinned(bones: FloatArray) = FloatArray(asset.vertexCount * 3).also { asset.skin.skin(bones, it, FloatArray(it.size)) }
        fun space(p: FloatArray) = arm.sumOf { at(p, corner(it)).dot(at(p, corner(it + 1)).cross(at(p, corner(it + 2)))).toDouble() }
        val kept = space(skinned(folded)) / space(skinned(straight))
        assertTrue("keeps $kept of its flesh", kept > 0.7)
    }

    @Test
    fun `every guide pose comes out with limbs pointing where the guide draws them`() {
        val guides = buildList {
            YogaPose.entries.forEach { add(it.name to it.guide) }
            MorningExercise.entries.forEach {
                add("${it.name} A" to it.guideA)
                add("${it.name} B" to it.guideB)
            }
            DeskExercise.entries.forEach {
                add("${it.name} A" to it.guideA)
                add("${it.name} B" to it.guideB)
            }
        }
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        for ((name, guide) in guides) {
            FigurePoser.asDrawn(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            fun at(bone: Int) = Mat4.translation(globals, bone * 16)
            val limbs = listOf(
                "left arm" to Triple(guide.leftArm, skeleton.upperArm[0], skeleton.lowerArm[0]),
                "right arm" to Triple(guide.rightArm, skeleton.upperArm[1], skeleton.lowerArm[1]),
                "left leg" to Triple(guide.leftLeg, skeleton.thigh[0], skeleton.calf[0]),
                "right leg" to Triple(guide.rightLeg, skeleton.thigh[1], skeleton.calf[1]),
            )
            for ((limbName, limb) in limbs) {
                val (guideLimb, upper, lower) = limb
                // An aimed arm goes where its hand belongs, not where the flat drawing puts it.
                if (guideLimb.aim != null) continue
                val end = if (upper in skeleton.upperArm) skeleton.hand else skeleton.foot
                val endBone = end[if (upper == skeleton.upperArm[0] || upper == skeleton.thigh[0]) 0 else 1]
                // A bent arm keeps its hand in place as its shoulder rises, which moves the elbow a little.
                val within = if (upper in skeleton.upperArm) 9.0 else 3.0
                assertSameDirection("$name $limbName upper", guideLimb.start, guideLimb.joint, at(upper), at(lower), guide.view, within)
                assertSameDirection("$name $limbName lower", guideLimb.joint, guideLimb.end, at(lower), at(endBone), guide.view, within)
            }
        }
    }

    @Test
    fun `a figure lying down lies flat from the shoulders through the pelvis`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        fun lowBack(guide: PoseGuide): Vec3 {
            FigurePoser.fromGuide(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            fun at(bone: Int) = Mat4.translation(globals, bone * 16)
            val hips = (at(skeleton.thigh[0]) + at(skeleton.thigh[1])) * 0.5f
            return (at(skeleton.spine[0]) - hips).normalized()
        }
        // Standing, the pelvis stays upright.
        assertTrue(lowBack(PoseGuide.REST).y > 0.9f)
        // Lying on the back or on the side, the low back runs along the floor instead of folding up at the waist.
        for (guide in listOf(KneeCareGuides.BRIDGE_DOWN, KneeCareGuides.SIDE_LYING_DOWN, KneeCareGuides.SIDE_LYING_DOWN.mirrored())) {
            val back = lowBack(guide)
            assertTrue("low back $back", abs(back.y) < 0.4f)
        }
    }

    @Test
    fun `a side view lays the limbs in the figure's own front-back plane`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        for (guide in listOf(KneeCareGuides.LEG_RAISE_UP, KneeCareGuides.LEG_RAISE_UP.mirrored())) {
            FigurePoser.fromGuide(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            fun at(bone: Int) = Mat4.translation(globals, bone * 16)
            val shin = (at(skeleton.foot[0]) - at(skeleton.calf[0])).normalized()
            assertTrue("shin $shin", abs(shin.x) < 0.05f)
            // The raised leg, the right one facing right and the left one mirrored, points forward and up; the camera
            // turn decides which screen side "forward" is.
            val side = if (guide.view == GuideView.FACING_RIGHT) 0 else 1
            val leg = (at(skeleton.foot[side]) - at(skeleton.thigh[side])).normalized()
            assertTrue("leg $leg", leg.z > 0.7f && leg.y > 0.4f)
        }
    }

    @Test
    fun `both palms face the floor in the rest pose`() {
        for (side in 0..1) {
            val palm = skeleton.restRotation[skeleton.hand[side]].rotate(skeleton.handPalm[side])
            assertTrue("side $side palm $palm", palm.y < -0.9f)
            // The folded thumb tip sits on the palm side of the hand.
            val thumbTip = skeleton.restPosition[skeleton.fingers[side][FigureSkeleton.THUMB][3]] - skeleton.restPosition[skeleton.hand[side]]
            assertTrue("side $side thumb", thumbTip.dot(palm) > 0f)
        }
    }

    @Test
    fun `the figure's hands pass the finger checks each exercise asks for`() {
        val exercises = DeskExercise.entries.map { Triple(it.name, DeskForms.forExercise(it), it.guideA to it.guideB) } +
            MorningExercise.entries.map { Triple(it.name, WorkoutForms.forExercise(it), it.guideA to it.guideB) }
        var checked = 0
        for ((name, form, guides) in exercises) {
            val (a, b) = guides
            fun shows(guide: PoseGuide, target: AngleTarget): Boolean {
                val report = FormChecker.evaluate(listOf(target), figureMotionPose(guide), 15f)
                return report.measured && report.allOk
            }
            for (target in form.hold.filter { it.angle.handAngle }) {
                assertTrue("$name hold figure misses $target", shows(a, target))
                checked++
            }
            for (check in form.reps.filter { it.target.angle.handAngle }) {
                val ok = when {
                    check.moment == RepMoment.THROUGHOUT -> shows(a, check.target) && shows(b, check.target)
                    check.side < 0 -> shows(a, check.target)
                    check.side > 0 -> shows(b, check.target)
                    else -> shows(a, check.target) || shows(b, check.target)
                }
                assertTrue("$name figures miss $check", ok)
                checked++
            }
        }
        assertTrue(checked >= 10)
    }

    @Test
    fun `a hook keeps the knuckles straight and a fist folds them`() {
        val hook = figureMotionPose(DeskExercise.HOOK_FIST_GLIDE.guideA)
        val fist = figureMotionPose(DeskExercise.HOOK_FIST_GLIDE.guideB)
        for (arm in listOf(hook.left, hook.right)) {
            val world = arm.fingers!!.world
            assertTrue("hook knuckles ${BodyAngle.knuckleBend(world)}", BodyAngle.knuckleBend(world)!! < 20f)
            assertTrue("hook curl ${BodyAngle.fingerCurl(world)}", BodyAngle.fingerCurl(world)!! > 140f)
        }
        for (arm in listOf(fist.left, fist.right)) {
            assertTrue("fist knuckles", BodyAngle.knuckleBend(arm.fingers!!.world)!! > 60f)
        }
    }

    @Test
    fun `the working hands' moves are counted once a round, on whichever side the picture shows them`() {
        for (exercise in HandRoutine.BARBER.moves) for (mirrored in listOf(false, true)) {
            val demo = requireNotNull(HandDemos.of(exercise, 1_000L))
            val detector = DeskExerciseDetector(exercise)
            var reps = 0
            for (ms in 0L until ROUNDS * demo.cycleMs step FRAME_MS) {
                val seen = filmed(demo.loopAt(ms).guide).let { if (mirrored) it.mirrored() else it }
                if (detector.update(FRAME_MS, seen, tolerance = 0.3f).repAdded) reps++
            }
            // The glide goes out and back twice with each arm.
            val each = if (exercise == DeskExercise.CHAIR_GLIDE) 4 else 1
            assertTrue("$exercise mirrored=$mirrored: $reps reps in $ROUNDS rounds", reps in (ROUNDS * each - 1)..(ROUNDS * each))
        }
    }

    @Test
    fun `hands held still are not counted, nor are hands with finger tracking off`() {
        for (exercise in HandRoutine.BARBER.moves) {
            val demo = requireNotNull(HandDemos.of(exercise, 1_000L))
            val detector = DeskExerciseDetector(exercise)
            val still = filmed(demo.loopAt(0L).guide)
            repeat(100) { assertFalse("$exercise", detector.update(FRAME_MS, still, tolerance = 0.3f).repAdded) }
            for (ms in 0L until ROUNDS * demo.cycleMs step FRAME_MS) {
                val update = detector.update(FRAME_MS, filmed(demo.loopAt(ms).guide), tolerance = 0.3f, fingersTracked = false)
                assertFalse("$exercise", update.repAdded)
            }
        }
    }

    /** The figure with its body measured in pixels, as the detectors expect. The hand's own points have no scale. */
    private fun filmed(guide: PoseGuide) = figureMotionPose(guide).copy(torsoHeight = 200f)

    /** The picture as a mirror shows it: the canvas flips, the hand model's own points do not. */
    private fun MotionPose.mirrored(): MotionPose {
        fun Point.flip() = Point(-x, y)
        fun Arm.flip() = Arm(shoulder.flip(), hand?.flip(), elbow?.flip(), fingers?.let { HandShape(it.points.map { p -> p.flip() }, it.world) })
        return copy(left = left.flip(), right = right.flip())
    }

    @Test
    fun `palms turn the way the guide asks`() {
        val pose = FigurePose(skeleton.boneCount)
        fun palmAndFingers(guide: PoseGuide, side: Int): Pair<Vec3, Vec3> {
            FigurePoser.fromGuide(skeleton, guide, pose)
            val rotations = globalRotations(pose)
            val hand = rotations[skeleton.hand[side]]
            return hand.rotate(skeleton.handPalm[side]) to hand.rotate(skeleton.handFingers[side])
        }
        // Median nerve glide: arms out, palms pushed away from the body with the fingers up.
        val (wide, wideFingers) = palmAndFingers(DeskExercise.MEDIAN_NERVE_GLIDE.guideA, 0)
        assertTrue("nerve palm $wide", wide.x < -0.8f)
        assertTrue("nerve fingers $wideFingers", wideFingers.y > 0.8f)
        // Prayer: palms face each other, fingers up.
        for (side in 0..1) {
            val (palm, fingers) = palmAndFingers(DeskExercise.WRIST_PRAYER_PRESS.guideA, side)
            assertTrue("prayer palm $side $palm", palm.x * (if (side == 0) 1f else -1f) > 0.8f)
            assertTrue("prayer fingers $side $fingers", fingers.y > 0.8f)
        }
        // Overhead spread: palms to the viewer.
        assertTrue(palmAndFingers(DeskExercise.OVERHEAD_FINGER_DECOMPRESS.guideB, 1).first.z > 0.8f)
    }

    @Test
    fun `an exercise shapes its hands in both poses or in neither`() {
        val pairs = DeskExercise.entries.map { it.name to (it.guideA to it.guideB) } +
            MorningExercise.entries.map { it.name to (it.guideA to it.guideB) }
        for ((name, guides) in pairs) {
            val (a, b) = guides
            assertEquals("$name left hand", a.leftHand == null, b.leftHand == null)
            assertEquals("$name right hand", a.rightHand == null, b.rightHand == null)
            assertEquals("$name palm", a.leftHand?.palm == null, b.leftHand?.palm == null)
        }
    }

    /** Global bone rotations for [pose]. */
    private fun globalRotations(pose: FigurePose): Array<Quat> {
        val out = Array(skeleton.boneCount) { Quat.IDENTITY }
        for (b in skeleton.order) {
            val parent = asset.bones[b].parent
            out[b] = if (parent < 0) pose.rotations[b] else (out[parent] * pose.rotations[b]).normalized()
        }
        return out
    }

    /**
     * The 3D figure posed as [guide], read the way the camera reads a person: joints projected flat (y down) and each
     * hand's 21 landmarks in 3D, as the hand model gives them.
     */
    private fun figureMotionPose(guide: PoseGuide): MotionPose {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        FigurePoser.fromGuide(skeleton, guide, pose)
        skeleton.globals(pose, globals)
        fun at(bone: Int) = Mat4.translation(globals, bone * 16)
        fun flat(v: Vec3) = Point(v.x / skeleton.torsoLength, -v.y / skeleton.torsoLength)
        fun hand(side: Int): HandShape {
            val f = skeleton.fingers[side]
            // MediaPipe order: wrist, then thumb, index, middle, ring and little finger, each base to tip.
            val bones = listOf(skeleton.hand[side]) +
                listOf(FigureSkeleton.THUMB, FigureSkeleton.INDEX, FigureSkeleton.MIDDLE, 2, FigureSkeleton.PINKY).flatMap { f[it].toList() }
            val points = bones.map(::at)
            return HandShape(points.map(::flat), points.map { HandPoint3(it.x, -it.y, it.z) })
        }
        fun arm(side: Int) = Arm(flat(at(skeleton.upperArm[side])), flat(at(skeleton.hand[side])), flat(at(skeleton.lowerArm[side])), hand(side))
        fun leg(side: Int) = Leg(flat(at(skeleton.thigh[side])), flat(at(skeleton.calf[side])), flat(at(skeleton.foot[side])))
        val hip = flat(skeleton.restHipCentre)
        return MotionPose(arm(0), arm(1), hip, 1f, leg(0), leg(1))
    }

    @Test
    fun `a limb drawn short reaches toward the viewer`() {
        // KNEE_UP_LEFT draws the lifted thigh at a sixth of its length: the knee has come forward.
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        FigurePoser.fromGuide(skeleton, MorningExercise.WARMUP_MARCH.guideA, pose)
        skeleton.globals(pose, globals)
        val hip = Mat4.translation(globals, skeleton.thigh[0] * 16)
        val knee = Mat4.translation(globals, skeleton.calf[0] * 16)
        val thigh = (knee - hip).normalized()
        assertTrue("thigh z ${thigh.z}", thigh.z > 0.8f)

        // The standing leg stays flat to the screen.
        val otherHip = Mat4.translation(globals, skeleton.thigh[1] * 16)
        val otherKnee = Mat4.translation(globals, skeleton.calf[1] * 16)
        assertTrue(abs((otherKnee - otherHip).normalized().z) < 0.2f)
    }

    @Test
    fun `the jumping jacks clip opens the arms overhead and closes them again`() {
        val clip = asset.clips.getValue("jumping-jacks")
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        val handAboveHead = (0 until clip.frameCount).map { frame ->
            FigurePoser.fromClip(skeleton, clip, frame / clip.fps * 1000f, pose)
            skeleton.globals(pose, globals)
            val hand = Mat4.translation(globals, skeleton.hand[0] * 16)
            val neck = Mat4.translation(globals, skeleton.neck * 16)
            hand.y > neck.y
        }
        assertTrue(handAboveHead.any { it })
        assertTrue(handAboveHead.any { !it })
    }

    @Test
    fun `every exercise clip is in the asset`() {
        MorningExercise.entries.mapNotNull { it.demoClip }.forEach { assertNotNull(it, asset.clips[it]) }
    }

    @Test
    fun `a damaged file is refused`() {
        val wrongMagic = bytes.copyOf().also { it[0] = 'X'.code.toByte() }
        assertThrows(IllegalArgumentException::class.java) {
            FigureAsset.parse(ByteBuffer.wrap(wrongMagic).order(ByteOrder.LITTLE_ENDIAN))
        }
        val truncated = bytes.copyOf(bytes.size / 2)
        assertThrows(Exception::class.java) {
            FigureAsset.parse(ByteBuffer.wrap(truncated).order(ByteOrder.LITTLE_ENDIAN))
        }
    }

    private fun assertSameDirection(
        label: String,
        from: Point,
        to: Point,
        a: Vec3,
        b: Vec3,
        view: GuideView = GuideView.FRONT,
        within: Double = 3.0,
    ) {
        val gx = to.x - from.x
        val gy = -(to.y - from.y)
        // A side view shows the figure's front-back axis across the screen.
        val mx = when (view) {
            GuideView.FRONT -> b.x - a.x
            GuideView.FACING_RIGHT -> b.z - a.z
            GuideView.FACING_LEFT -> a.z - b.z
        }
        val my = b.y - a.y
        val guideLength = hypot(gx, gy)
        val modelLength = hypot(mx, my)
        // Segments drawn almost end-on have no reliable on-screen direction.
        if (guideLength < 0.12f || modelLength < 0.02f) return
        val cos = ((gx * mx + gy * my) / (guideLength * modelLength)).coerceIn(-1f, 1f)
        val degrees = Math.toDegrees(acos(cos).toDouble())
        assertTrue("$label is off by ${"%.1f".format(degrees)}°", degrees < within)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun coaches() = DemoCoach.entries

        /** Camera frames, and how many rounds of a move are watched. */
        private const val FRAME_MS = 33L
        private const val ROUNDS = 6
    }
}
