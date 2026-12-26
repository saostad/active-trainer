package com.activetrainer.game.figure

import com.activetrainer.game.motion.CircuitMove
import com.activetrainer.game.motion.CircuitPoses
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.ExerciseMusclesLibrary
import com.activetrainer.game.motion.MorningExercise
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.YogaPose
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.DemoCoach
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class MuscleAndPoseRealismTest(coach: DemoCoach) {
    private val asset = Coaches.wearing(coach)
    private val skeleton = FigureSkeleton(asset)
    private val weights = FigureMuscleWeights(asset)

    @Test
    fun `every muscle group covers real anatomical vertices on the mannequin`() {
        for (group in MuscleGroup.entries) {
            val active = weights.vertexCountFor(group)
            assertTrue("$group only activated $active vertices", active >= 40)
        }
    }

    @Test
    fun `muscle highlights fade out softly instead of ending at a hard edge`() {
        for (group in MuscleGroup.entries) {
            if (group == MuscleGroup.HANDS_WRISTS) continue
            weights.prepare(ExerciseMuscles(primary = listOf(MuscleTarget(group))))
            var lit = 0
            var fading = 0
            for (v in 0 until asset.vertexCount) {
                val w = weights.primaryAmount[v]
                if (w > 0.05f) lit++
                if (w > 0.05f && w < 0.75f) fading++
            }
            assertTrue("$group: only $fading of $lit lit vertices fade", fading >= lit / 4)
        }
    }

    @Test
    fun `muscle highlights stay on their own body part`() {
        fun lit(group: MuscleGroup, where: (x: Float, y: Float) -> Boolean): Int {
            weights.prepare(ExerciseMuscles(primary = listOf(MuscleTarget(group))))
            return (0 until asset.vertexCount).count { v ->
                weights.primaryAmount[v] > 0.2f && where(abs(asset.positions[v * 3]), asset.positions[v * 3 + 1])
            }
        }
        // Rest pose: arms level at y 1.46 from the shoulders at x 0.22, knees at y 0.54, hip joints at y 0.99.
        assertEquals("biceps on the torso", 0, lit(MuscleGroup.BICEPS) { x, _ -> x < 0.2f })
        assertEquals("chest on the arm", 0, lit(MuscleGroup.CHEST) { x, _ -> x > 0.26f })
        assertEquals("abs on the chest or thighs", 0, lit(MuscleGroup.ABS) { _, y -> y > 1.32f || y < 0.9f })
        assertEquals("quads below the knee", 0, lit(MuscleGroup.QUADS) { _, y -> y < 0.5f })
        assertEquals("calves above the knee", 0, lit(MuscleGroup.CALVES) { _, y -> y > 0.58f })
        assertEquals("shoulders past mid-arm", 0, lit(MuscleGroup.SHOULDERS) { x, _ -> x > 0.40f })
    }

    @Test
    fun `sided muscle targets isolate left and right halves accurately`() {
        val bilateral = listOf(
            MuscleGroup.SHOULDERS,
            MuscleGroup.BICEPS,
            MuscleGroup.TRICEPS,
            MuscleGroup.FOREARMS,
            MuscleGroup.OBLIQUES,
            MuscleGroup.GLUTES,
            MuscleGroup.OUTER_HIPS,
            MuscleGroup.QUADS,
            MuscleGroup.HAMSTRINGS,
            MuscleGroup.CALVES,
        )
        for (group in bilateral) {
            weights.prepare(ExerciseMuscles(primary = listOf(MuscleTarget(group, MuscleSide.LEFT))))
            var leftSumX = 0f
            var leftCount = 0
            for (v in 0 until asset.vertexCount) {
                if (weights.primaryAmount[v] > 0.4f) {
                    leftSumX += asset.positions[v * 3]
                    leftCount++
                }
            }
            weights.prepare(ExerciseMuscles(primary = listOf(MuscleTarget(group, MuscleSide.RIGHT))))
            var rightSumX = 0f
            var rightCount = 0
            for (v in 0 until asset.vertexCount) {
                if (weights.primaryAmount[v] > 0.4f) {
                    rightSumX += asset.positions[v * 3]
                    rightCount++
                }
            }
            assertTrue("$group LEFT had only $leftCount verts", leftCount >= 20)
            assertTrue("$group RIGHT had only $rightCount verts", rightCount >= 20)
            // Rest pose faces +Z: anatomical LEFT is +X, anatomical RIGHT is -X.
            assertTrue("$group LEFT mean X should be > 0, was ${leftSumX / leftCount}", leftSumX / leftCount > 0.03f)
            assertTrue("$group RIGHT mean X should be < 0, was ${rightSumX / rightCount}", rightSumX / rightCount < -0.03f)
        }
    }

    @Test
    fun `front and back muscle groups sit on their anatomical sides`() {
        fun meanZ(group: MuscleGroup): Float {
            weights.prepare(ExerciseMuscles(primary = listOf(MuscleTarget(group))))
            var sum = 0f
            var count = 0
            for (v in 0 until asset.vertexCount) {
                if (weights.primaryAmount[v] > 0.4f) {
                    sum += asset.positions[v * 3 + 2]
                    count++
                }
            }
            return sum / count
        }
        assertTrue("CHEST should be on +Z front", meanZ(MuscleGroup.CHEST) > 0.04f)
        assertTrue("ABS should be on +Z front", meanZ(MuscleGroup.ABS) > 0.04f)
        assertTrue("UPPER_BACK should be on -Z back", meanZ(MuscleGroup.UPPER_BACK) < -0.04f)
        assertTrue("LOWER_BACK should be on -Z back", meanZ(MuscleGroup.LOWER_BACK) < -0.04f)
        assertTrue("GLUTES should be on -Z back", meanZ(MuscleGroup.GLUTES) < -0.04f)
        assertTrue("HAMSTRINGS should be on -Z back", meanZ(MuscleGroup.HAMSTRINGS) < -0.01f)
    }

    /** The smallest muscle a move works alone, one calf, covers this many of the figure's points. */
    private val ONE_CALF = 25

    @Test
    fun `every exercise across all four libraries maps to localized primary muscles`() {
        val all = buildList {
            DeskExercise.entries.forEach { add("DESK:${it.name}" to ExerciseMusclesLibrary.forDesk(it)) }
            MorningExercise.entries.forEach { add("WORKOUT:${it.name}" to ExerciseMusclesLibrary.forWorkout(it)) }
            YogaPose.entries.forEach { add("YOGA:${it.name}" to ExerciseMusclesLibrary.forYoga(it)) }
            CircuitMove.entries.forEach { add("CIRCUIT:${it.name}" to ExerciseMusclesLibrary.forCircuit(it)) }
        }
        val prevLang = AppLocale.current
        try {
            for ((label, muscles) in all) {
                assertFalse("$label has no primary muscles", muscles.primary.isEmpty())
                AppLocale.set(AppLanguage.ENGLISH)
                assertTrue("$label EN primary title blank", muscles.primaryNames().isNotBlank())
                AppLocale.set(AppLanguage.PERSIAN)
                assertTrue("$label FA primary title blank", muscles.primaryNames().isNotBlank())
                weights.prepare(muscles)
                var lit = 0
                for (v in 0 until asset.vertexCount) {
                    if (weights.primaryAmount[v] > 0.35f) lit++
                }
                assertTrue("$label did not light mannequin vertices ($lit)", lit >= ONE_CALF)
            }
        } finally {
            AppLocale.set(prevLang)
        }
    }

    @Test
    fun `mirrored exercise muscles swap left and right sides`() {
        val original = ExerciseMuscles(
            primary = listOf(MuscleTarget(MuscleGroup.GLUTES, MuscleSide.RIGHT), MuscleTarget(MuscleGroup.ABS, MuscleSide.BOTH)),
            secondary = listOf(MuscleTarget(MuscleGroup.OBLIQUES, MuscleSide.LEFT)),
        )
        val mirrored = original.mirrored()
        assertEquals(MuscleSide.LEFT, mirrored.primary[0].side)
        assertEquals(MuscleSide.BOTH, mirrored.primary[1].side)
        assertEquals(MuscleSide.RIGHT, mirrored.secondary[0].side)
    }

    @Test
    fun `crunch and heel touch curl upper chest up while keeping pelvis flat on floor`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        fun neckY(guide: PoseGuide): Float {
            FigurePoser.fromGuide(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            return Mat4.translation(globals, skeleton.neck * 16).y
        }
        val flatNeckY = neckY(CircuitPoses.SUPINE_HANDS_HEAD)
        for (guide in listOf(CircuitPoses.CRUNCH_UP, CircuitPoses.HEEL_TOUCH)) {
            val liftedNeckY = neckY(guide)
            fun at(bone: Int) = Mat4.translation(globals, bone * 16)
            val hips = (at(skeleton.thigh[0]) + at(skeleton.thigh[1])) * 0.5f
            val lowBack = (at(skeleton.spine[0]) - hips).normalized()
            assertTrue("pelvis/lowBack should stay flat, got $lowBack", abs(lowBack.y) < 0.35f)
            assertTrue(
                "crunch neck ($liftedNeckY) should curl UP well above flat supine ($flatNeckY)",
                liftedNeckY > flatNeckY + 0.10f,
            )
        }
    }

    @Test
    fun `prone back extension lifts upper chest while keeping pelvis grounded`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        fun neckY(guide: PoseGuide): Float {
            FigurePoser.fromGuide(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            return Mat4.translation(globals, skeleton.neck * 16).y
        }
        val flatNeckY = neckY(CircuitPoses.PRONE_HANDS_HEAD)
        for (guide in listOf(CircuitPoses.PRONE_CHEST_UP, CircuitPoses.PRONE_PULL)) {
            val liftedNeckY = neckY(guide)
            fun at(bone: Int) = Mat4.translation(globals, bone * 16)
            val hips = (at(skeleton.thigh[0]) + at(skeleton.thigh[1])) * 0.5f
            val lowBack = (at(skeleton.spine[0]) - hips).normalized()
            assertTrue("prone pelvis/lowBack should stay grounded, got $lowBack", abs(lowBack.y) < 0.35f)
            assertTrue(
                "prone neck ($liftedNeckY) should lift well above flat prone ($flatNeckY)",
                liftedNeckY > flatNeckY + 0.08f,
            )
        }
    }

    @Test
    fun `forward fold keeps legs straight and hands down without flipping`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        FigurePoser.fromGuide(skeleton, CircuitPoses.FOLD, pose)
        skeleton.globals(pose, globals)
        fun at(bone: Int) = Mat4.translation(globals, bone * 16)
        val thigh = (at(skeleton.calf[0]) - at(skeleton.thigh[0])).normalized()
        assertTrue("fold thigh should point straight down, got $thigh", thigh.y < -0.9f)
        assertTrue("fold hands should reach below hips", at(skeleton.hand[0]).y < at(skeleton.pelvis).y - 0.3f)
    }

    @Test
    fun `fist exercises curl fingers tightly into closed fists`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        val fistGuides = listOf(
            "SKY_PRESS A" to MorningExercise.SKY_PRESS.guideA,
            "SKY_PRESS B" to MorningExercise.SKY_PRESS.guideB,
            "SHADOW_BOXING A" to MorningExercise.SHADOW_BOXING.guideA,
            "CIRCUIT PUNCH" to CircuitPoses.PUNCH,
            "FOREARM_PLANK" to CircuitPoses.FOREARM_PLANK,
        )
        for ((name, guide) in fistGuides) {
            FigurePoser.fromGuide(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            fun at(bone: Int) = Mat4.translation(globals, bone * 16)
            for (side in 0..1) {
                val index = skeleton.fingers[side][FigureSkeleton.INDEX]
                val baseToMid = (at(index[1]) - at(index[0])).normalized()
                val midToTip = (at(index[3]) - at(index[1])).normalized()
                // A closed fist folds the finger back on itself (negative dot product between base and tip segments).
                assertTrue("$name side $side should form a closed fist (dot=${baseToMid.dot(midToTip)})", baseToMid.dot(midToTip) < -0.25f)
            }
        }
    }

    @Test
    fun `plank plants palms downward and bends toes under`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        FigurePoser.fromGuide(skeleton, CircuitPoses.PLANK, pose)
        skeleton.globals(pose, globals)
        // Wrist should be noticeably bent relative to rest (palms flat on mat).
        val handRot = pose.rotations[skeleton.hand[0]]
        val restHand = skeleton.restPose.rotations[skeleton.hand[0]]
        val handDot = abs(handRot.x * restHand.x + handRot.y * restHand.y + handRot.z * restHand.z + handRot.w * restHand.w)
        assertTrue("plank wrist should bend back onto floor (dot=$handDot)", handDot < 0.85f)
        // Toe ball joint should bend for TUCKED_TOES.
        val ballRot = pose.rotations[skeleton.ball[0]]
        val restBall = skeleton.restPose.rotations[skeleton.ball[0]]
        val ballDot = abs(ballRot.x * restBall.x + ballRot.y * restBall.y + ballRot.z * restBall.z + ballRot.w * restBall.w)
        assertTrue("plank toes should tuck under (ballDot=$ballDot)", ballDot < 0.96f)
    }

    @Test
    fun `neck stretch tilts head and warrior two turns gaze over front hand`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        fun headAxis(guide: PoseGuide, restWorldDir: Vec3): Vec3 {
            FigurePoser.fromGuide(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            val restLocal = skeleton.restRotation[skeleton.head].conjugate().rotate(restWorldDir)
            val o = skeleton.head * 16
            return Vec3(
                globals[o + 0] * restLocal.x + globals[o + 4] * restLocal.y + globals[o + 8] * restLocal.z,
                globals[o + 1] * restLocal.x + globals[o + 5] * restLocal.y + globals[o + 9] * restLocal.z,
                globals[o + 2] * restLocal.x + globals[o + 6] * restLocal.y + globals[o + 10] * restLocal.z,
            ).normalized()
        }
        val restUp = headAxis(PoseGuide.REST, Vec3(0f, 1f, 0f))
        val stretchUp = headAxis(DeskExercise.UPPER_TRAP_RELEASE_LEFT.guideA, Vec3(0f, 1f, 0f))
        assertTrue("rest head should be upright, got $restUp", abs(restUp.x) < 0.05f)
        assertTrue("neck stretch must tilt head laterally, got $stretchUp", abs(stretchUp.x) > 0.30f)

        val restFwd = headAxis(PoseGuide.REST, Vec3(0f, 0f, 1f))
        val warriorFwd = headAxis(YogaPose.WARRIOR_TWO_LEFT.guide, Vec3(0f, 0f, 1f))
        assertTrue("rest head should look forward, got $restFwd", abs(restFwd.x) < 0.05f)
        assertTrue("warrior two must turn gaze toward front hand (-X), got $warriorFwd", warriorFwd.x < -0.55f)
    }

    @Test
    fun `yoga prayer hands bring both hands together at heart center`() {
        val pose = FigurePose(skeleton.boneCount)
        val globals = FloatArray(skeleton.boneCount * 16)
        for (guide in listOf(YogaPose.TREE_LEFT.guide, YogaPose.PRAYER_MOUNTAIN.guide)) {
            FigurePoser.fromGuide(skeleton, guide, pose)
            skeleton.globals(pose, globals)
            val leftPalm = Mat4.translation(globals, skeleton.hand[0] * 16)
            val rightPalm = Mat4.translation(globals, skeleton.hand[1] * 16)
            val gap = (leftPalm - rightPalm).length
            assertTrue("prayer palms should sit close together at chest center, gap=$gap", gap < 0.16f)
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun coaches() = DemoCoach.entries
    }
}
