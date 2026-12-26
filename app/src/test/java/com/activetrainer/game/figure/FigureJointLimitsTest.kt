package com.activetrainer.game.figure

import com.activetrainer.game.motion.CircuitPoses
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.MorningExercise
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.YogaPose
import com.activetrainer.settings.DemoCoach
import kotlin.math.abs
import kotlin.math.atan2
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every guided pose keeps the arms within what a body (and the mesh's skin) can turn. */
@RunWith(Parameterized::class)
class FigureJointLimitsTest(coach: DemoCoach) {
    private val asset = Coaches.wearing(coach)
    private val skeleton = FigureSkeleton(asset)

    private fun allGuides(): List<Pair<String, PoseGuide>> =
        DeskExercise.entries.flatMap { listOf("${it.name} A" to it.guideA, "${it.name} B" to it.guideB) } +
            MorningExercise.entries.flatMap { listOf("${it.name} A" to it.guideA, "${it.name} B" to it.guideB) } +
            YogaPose.entries.map { it.name to it.guide } +
            CircuitPoses.ALL.map { (name, guide) -> name to guide }

    /** How far [bone] has rolled about its own length from its rest pose, in degrees, -180..180. */
    private fun twistDegrees(pose: FigurePose, bone: Int): Float {
        val rest = asset.bones[bone].restRotation
        val delta = (rest.conjugate() * pose.rotations[bone]).normalized()
        val axis = asset.bones[skeleton.childOf(bone)].restTranslation.normalized()
        val along = delta.x * axis.x + delta.y * axis.y + delta.z * axis.z
        val w = if (delta.w < 0f) -delta.w else delta.w
        val a = if (delta.w < 0f) -along else along
        return Math.toDegrees(2.0 * atan2(a.toDouble(), w.toDouble())).toFloat()
    }

    @Test
    fun `no forearm rolls past what the elbow skin can follow`() {
        val pose = FigurePose(skeleton.boneCount)
        val report = StringBuilder()
        for ((name, guide) in allGuides()) {
            FigurePoser.fromGuide(skeleton, guide, pose)
            for (chain in skeleton.forearmChain) for (bone in chain) {
                val t = twistDegrees(pose, bone)
                if (abs(t) > FOREARM_TWIST_LIMIT) report.append("$name ${asset.bones[bone].name}: $t deg\n")
            }
        }
        assertTrue("forearms rolled past ${FOREARM_TWIST_LIMIT} deg:\n$report", report.isEmpty())
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun coaches() = DemoCoach.entries

        private const val FOREARM_TWIST_LIMIT = 75f
    }
}
