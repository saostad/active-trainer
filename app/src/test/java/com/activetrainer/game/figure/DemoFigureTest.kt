package com.activetrainer.game.figure

import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.MorningExercise
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.YogaPose
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoFigureTest {
    private val bytes = File("src/main/assets/${DemoFigure.ASSET}").readBytes()
    private val asset = FigureAsset.parse(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN))
    private val skeleton = FigureSkeleton(asset)

    @Test
    fun `asset holds a skinned mannequin with weights that sum to one`() {
        assertEquals(66, asset.bones.size)
        assertTrue(asset.vertexCount > 5000)
        for (v in 0 until asset.vertexCount) {
            val sum = (0 until 4).sumOf { asset.weights[v * 4 + it].toDouble() }
            assertEquals("vertex $v", 1.0, sum, 1e-3)
        }
    }

    @Test
    fun `rest pose skins every vertex back onto its bind position`() {
        val globals = FloatArray(skeleton.boneCount * 16)
        skeleton.globals(skeleton.restPose, globals)
        val skin = FloatArray(16)
        for (v in 0 until asset.vertexCount step 7) {
            val x = asset.positions[v * 3]
            val y = asset.positions[v * 3 + 1]
            val z = asset.positions[v * 3 + 2]
            var px = 0f
            var py = 0f
            var pz = 0f
            for (j in 0 until 4) {
                val w = asset.weights[v * 4 + j]
                val b = asset.joints[v * 4 + j]
                Mat4.multiply(skin, 0, globals, b * 16, asset.bones[b].inverseBind, 0)
                px += w * (skin[0] * x + skin[4] * y + skin[8] * z + skin[12])
                py += w * (skin[1] * x + skin[5] * y + skin[9] * z + skin[13])
                pz += w * (skin[2] * x + skin[6] * y + skin[10] * z + skin[14])
            }
            assertEquals("x of $v", x, px, 1e-3f)
            assertEquals("y of $v", y, py, 1e-3f)
            assertEquals("z of $v", z, pz, 1e-3f)
        }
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
            FigurePoser.fromGuide(skeleton, guide, pose)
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
                val end = if (upper in skeleton.upperArm) skeleton.hand else skeleton.foot
                val endBone = end[if (upper == skeleton.upperArm[0] || upper == skeleton.thigh[0]) 0 else 1]
                assertSameDirection("$name $limbName upper", guideLimb.start, guideLimb.joint, at(upper), at(lower))
                assertSameDirection("$name $limbName lower", guideLimb.joint, guideLimb.end, at(lower), at(endBone))
            }
        }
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
    ) {
        val gx = to.x - from.x
        val gy = -(to.y - from.y)
        val mx = b.x - a.x
        val my = b.y - a.y
        val guideLength = hypot(gx, gy)
        val modelLength = hypot(mx, my)
        // Segments drawn almost end-on have no reliable on-screen direction.
        if (guideLength < 0.12f || modelLength < 0.02f) return
        val cos = ((gx * mx + gy * my) / (guideLength * modelLength)).coerceIn(-1f, 1f)
        val degrees = Math.toDegrees(acos(cos).toDouble())
        assertTrue("$label is off by ${"%.1f".format(degrees)}°", degrees < 3.0)
    }
}
