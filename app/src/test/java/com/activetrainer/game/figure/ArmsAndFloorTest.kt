package com.activetrainer.game.figure

import com.activetrainer.game.motion.DemoReel
import com.activetrainer.game.motion.poseOn
import com.activetrainer.settings.DemoCoach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.math.max

/** The arms against the coach's own body and the floor, measured on the skin and clothes that are drawn. */
@RunWith(Parameterized::class)
class ArmsAndFloorTest(coach: DemoCoach) {
    private val asset = Coaches.wearing(coach)
    private val skeleton = FigureSkeleton(asset)
    private val skin = FigureSkin(asset)
    private val from = FigurePose(skeleton.boneCount)
    private val to = FigurePose(skeleton.boneCount)
    private val pose = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)
    private val positions = FloatArray(asset.vertexCount * 3)
    private val normals = FloatArray(asset.vertexCount * 3)

    private val boneOf = IntArray(asset.vertexCount) { v -> asset.joints[v * 4 + (0..3).maxBy { asset.weights[v * 4 + it] }] }
    private fun named(vararg starts: String) = asset.bones.indices.filter { b -> starts.any { asset.bones[b].name.startsWith(it) } }.toSet()
    private val body = named("pelvis", "spine", "neck", "head", "thigh").let { bones -> asset.solid.filter { boneOf[it] in bones } }
    private fun flesh(side: Int, vararg starts: String): List<Int> {
        val suffix = if (side == 0) "_l" else "_r"
        val bones = named(*starts).filter { asset.bones[it].name.endsWith(suffix) }.toSet()
        return asset.solid.filter { boneOf[it] in bones }
    }
    private val fingers = arrayOf("index", "middle", "ring", "pinky")
    private val hands = List(2) { flesh(it, "hand", *fingers) }
    private val thumbs = List(2) { flesh(it, "thumb") }

    private fun place(v: Int) = Vec3(positions[v * 3], positions[v * 3 + 1], positions[v * 3 + 2])

    private fun show(reel: DemoReel, at: Float) {
        reel.at((reel.durationMs * at).toLong()).poseOn(skeleton, from, to, pose)
        skeleton.globals(pose, globals)
        skin.skin(globals, positions, normals, relax = false)
    }

    /** How far [p] is under the skin of the trunk, the head or a thigh, in metres. */
    private fun depth(p: Vec3): Float {
        val nearest = body.minBy { (place(it) - p).let { d -> d.dot(d) } }
        val out = Vec3(normals[nearest * 3], normals[nearest * 3 + 1], normals[nearest * 3 + 2]).normalized()
        val up = place(nearest) - p
        // Beside an edge of the skin, as under an arm, the nearest skin is not over the point.
        return if (up.dot(out) > 0.7f * up.length) up.dot(out) else 0f
    }

    @Test
    fun `no palm or forearm sinks into the body`() {
        val sunk = DemoReel.all.filter { it.at(0L).clip == null }.mapNotNull { reel ->
            val worst = (0 until SAMPLES).maxOf { i ->
                show(reel, i.toFloat() / SAMPLES)
                fun joint(bone: Int) = Mat4.translation(globals, bone * 16)
                (0..1).maxOf { side ->
                    val wrist = joint(skeleton.hand[side])
                    val palm = (wrist + joint(skeleton.fingers[side][FigureSkeleton.MIDDLE][0])) * 0.5f
                    max(depth(palm), depth((wrist + joint(skeleton.lowerArm[side])) * 0.5f))
                }
            }
            if (worst > SUNK) "${reel.name}: ${(worst * 1000).toInt()} mm" else null
        }
        assertEquals(emptyList<String>(), sunk)
    }

    @Test
    fun `a planted hand lies on the floor on its palm`() {
        for ((name, at) in PLANTED) {
            show(DemoReel.all.first { it.name == name }, at)
            fun lowest(of: List<Int>) = of.minOf { positions[it * 3 + 1] }
            val floor = lowest(asset.solid.toList())
            for (side in 0..1) {
                val palm = lowest(hands[side])
                assertTrue("$name side $side: the palm is ${((palm - floor) * 1000).toInt()} mm up", palm - floor < 0.022f)
                assertTrue("$name side $side: the thumb hangs ${((palm - lowest(thumbs[side])) * 1000).toInt()} mm below the palm", palm - lowest(thumbs[side]) < 0.01f)
            }
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun coaches() = DemoCoach.entries

        private const val SAMPLES = 6
        private const val SUNK = 0.012f
        private val PLANTED = listOf(
            "circuit.PLANK_TOE_IN_OUT" to 0f, "circuit.PUSH_UP" to 0f, "circuit.PUSH_UP" to 0.5f, "circuit.KNEE_PUSH_UP" to 0f,
            "circuit.KNEE_PUSH_UP" to 0.5f, "circuit.DONKEY_KICK" to 0f, "circuit.BIRD_DOG" to 0f, "relief.BRIDGE" to 0f, "relief.BRIDGE" to 0.5f,
            "relief.QUAD_SET" to 0f, "relief.HALF_PRESS_UP" to 0.5f, "relief.FULL_PRESS_UP" to 0.5f, "relief.CHILDS_POSE" to 0f, "relief.CHILDS_POSE" to 0.5f,
        )
    }
}
