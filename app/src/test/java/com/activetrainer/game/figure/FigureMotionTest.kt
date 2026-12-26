package com.activetrainer.game.figure

import com.activetrainer.game.motion.WorkoutGuides
import com.activetrainer.settings.DemoCoach
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** The 3D figure moves like a body: the trunk leads a move and the hands and feet follow it through. */
@RunWith(Parameterized::class)
class FigureMotionTest(coach: DemoCoach) {
    private val asset = Coaches.wearing(coach)
    private val skeleton = FigureSkeleton(asset)
    private val from = FigurePose(skeleton.boneCount)
    private val to = FigurePose(skeleton.boneCount)
    private val out = FigurePose(skeleton.boneCount)

    /** The angle between two rotations, precise for small ones too. */
    private fun angle(a: Quat, b: Quat): Float {
        val r = a.conjugate() * b
        return 2f * kotlin.math.atan2(kotlin.math.sqrt(r.x * r.x + r.y * r.y + r.z * r.z), abs(r.w))
    }

    /** How far [bone] has turned from [from] towards [to] in [out], 0..1. */
    private fun progress(bone: Int): Float = angle(from.rotations[bone], out.rotations[bone]) / angle(from.rotations[bone], to.rotations[bone])

    /** A squat that sweeps the arms forward: every part of the body moves. */
    private fun squatWithReach() {
        FigurePoser.fromGuide(skeleton, WorkoutGuides.OVERHEAD_LOW, from)
        FigurePoser.fromGuide(skeleton, WorkoutGuides.SQUAT_DOWN, to)
    }

    /** The bones that turn by more than a few degrees in the move. */
    private fun moving() = (0 until skeleton.boneCount).filter { angle(from.rotations[it], to.rotations[it]) > 0.1f }

    @Test
    fun `hands and feet trail the trunk through a move and arrive with it`() {
        squatWithReach()
        val moving = moving()
        assertTrue("the trunk moves", moving.any { skeleton.followLag[it] <= 0.25f })
        assertTrue("an arm's or leg's far end moves", moving.any { skeleton.followLag[it] >= 0.75f })

        FigurePoser.slerp(from, to, 0.5f, out, skeleton.followLag)
        val lead = moving.filter { skeleton.followLag[it] <= 0.25f }.maxOf { progress(it) }
        for (b in moving.filter { skeleton.followLag[it] >= 0.75f }) {
            assertTrue("${asset.bones[b].name} trails the trunk half way through: ${progress(b)} vs $lead", progress(b) < lead - 0.08f)
        }

        for (t in listOf(0f, 1f)) {
            FigurePoser.slerp(from, to, t, out, skeleton.followLag)
            val end = if (t == 0f) from else to
            for (b in 0 until skeleton.boneCount) {
                assertTrue("${asset.bones[b].name} at $t", abs(abs(out.rotations[b].dot(end.rotations[b])) - 1f) < 1e-4f)
            }
        }
    }

    @Test
    fun `follow-through never stops a limb part way`() {
        squatWithReach()
        for (b in moving()) {
            var last = 0f
            for (i in 1..20) {
                FigurePoser.slerp(from, to, i / 20f, out, skeleton.followLag)
                val now = progress(b)
                assertTrue("${asset.bones[b].name} keeps moving at ${i / 20f}", now > last)
                last = now
            }
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun coaches() = DemoCoach.entries
    }
}
