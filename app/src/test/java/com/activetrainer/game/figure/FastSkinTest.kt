package com.activetrainer.game.figure

import com.activetrainer.game.motion.DemoReel
import com.activetrainer.game.motion.poseOn
import com.activetrainer.settings.DemoCoach
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

/** figure_skin.c, built for this computer, against the Kotlin it stands in for. */
class FastSkinTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun build() {
        val java = File(System.getProperty("java.home"), "include")
        val library = File(folder.root, "libfigure_skin.so")
        val compiler = ProcessBuilder(
            "cc", "-O2", "-shared", "-fPIC", "-I$java", "-I$java/linux", "-I$java/darwin",
            "src/main/cpp/figure_skin.c", "-lm", "-o", library.path,
        ).redirectErrorStream(true).start()
        val said = compiler.inputStream.bufferedReader().readText()
        assertEquals("the C compiler said: $said", 0, compiler.waitFor())
        FastSkin.start { System.load(library.path) }
    }

    @After
    fun stop() = FastSkin.stop()

    @Test
    fun `native code bends the skin as Kotlin does`() {
        for (coach in DemoCoach.entries) {
            val asset = Coaches.wearing(coach)
            val skeleton = FigureSkeleton(asset)
            val skin = FigureSkin(asset)
            val pose = FigurePose(skeleton.boneCount)
            val globals = FloatArray(skeleton.boneCount * 16)
            fun bent(relax: Boolean) = List(2) { FloatArray(asset.vertexCount * 3) }.also { (p, n) -> skin.skin(globals, p, n, relax) }
            for (reel in DemoReel.all.filterIndexed { i, _ -> i % 20 == 0 }) for (relax in listOf(true, false)) {
                reel.at(reel.durationMs / 2).poseOn(skeleton, FigurePose(skeleton.boneCount), FigurePose(skeleton.boneCount), pose)
                skeleton.globals(pose, globals)
                val fast = bent(relax)
                FastSkin.stop()
                val slow = bent(relax)
                FastSkin.start {}
                for ((a, b) in fast.zip(slow)) {
                    assertTrue(a.any { it != 0f })
                    assertTrue("$coach ${reel.name} relax=$relax", a.indices.all { abs(a[it] - b[it]) < 1e-3f })
                }
            }
        }
    }
}
