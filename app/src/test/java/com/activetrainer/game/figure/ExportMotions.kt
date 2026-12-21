package com.activetrainer.game.figure

import com.activetrainer.game.motion.CircuitMove
import com.activetrainer.game.motion.DemoCycle
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.HandDemos
import com.activetrainer.game.motion.MorningExercise
import com.activetrainer.game.motion.MoveDemo
import com.activetrainer.game.motion.YogaPose
import com.activetrainer.game.motion.demo
import com.activetrainer.game.motion.demoAt
import com.activetrainer.settings.AppSettings
import java.io.DataOutputStream
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Offline entry point for :app:exportFigure. Store one complete loop, including the closing key. */
fun main(args: Array<String>) {
    val asset = File("src/main/assets/${DemoFigure.ASSET}").inputStream().use(FigureAsset::read)
    val skeleton = FigureSkeleton(asset)
    val a = FigurePose(skeleton.boneCount)
    val b = FigurePose(skeleton.boneCount)
    val pose = FigurePose(skeleton.boneCount)
    val globals = FloatArray(skeleton.boneCount * 16)
    val skin = FloatArray(globals.size)

    // The app grounds its posed mesh when drawing. Bake that vertical shift into the portable animation.
    fun lowestPoint(): Float {
        skeleton.globals(pose, globals)
        for (i in asset.bones.indices) Mat4.multiply(skin, i * 16, globals, i * 16, asset.bones[i].inverseBind, 0)
        val p = asset.positions
        return (0 until asset.vertexCount).minOf { v ->
            var height = 0f
            for (k in 0..3) {
                val influence = v * 4 + k
                val m = asset.joints[influence] * 16
                height += asset.weights[influence] * (skin[m + 1] * p[v * 3] + skin[m + 5] * p[v * 3 + 1] +
                    skin[m + 9] * p[v * 3 + 2] + skin[m + 13])
            }
            height
        }
    }

    val output = File(args[0])
    val fps = args[1].toInt()
    require(fps > 0) { "figureExportFps must be a positive integer" }
    requireNotNull(output.parentFile).mkdirs()
    DataOutputStream(output.outputStream().buffered()).use { stream ->
        fun record(name: String, duration: Long, held: Boolean, sample: (Long) -> MoveDemo) {
            val count = (duration * fps / 1000f).roundToInt().coerceAtLeast(1)
            val clip = sample(0).clip?.let(asset.clips::getValue)
            val frames = Array(count + 1) { i ->
                val ms = (duration * i.toDouble() / count).roundToLong()
                val frame = sample(ms)
                if (clip != null) {
                    FigurePoser.fromClip(skeleton, clip, frame.clipCycles * clip.durationMs, pose)
                } else if (frame.hands != null) {
                    FigurePoser.fromGuide(skeleton, frame.from.lerp(frame.to, frame.blend), pose)
                } else {
                    FigurePoser.fromGuide(skeleton, frame.from, a)
                    FigurePoser.fromGuide(skeleton, frame.to, b)
                    FigurePoser.slerp(a, b, frame.blend, pose, skeleton.followLag)
                }
                if (held) FigurePoser.addBreath(skeleton, pose, kotlin.math.sin(2 * Math.PI * i / count).toFloat())
                Triple(pose.pelvis, pose.rotations.copyOf(), lowestPoint() - pose.clearance)
            }
            val floor = frames.minOf { it.third }
            stream.writeUTF(name)
            stream.writeInt(count + 1)
            frames.forEachIndexed { i, (hips, rotations, lowest) ->
                stream.writeFloat(i.toFloat() / count * duration / 1000f)
                stream.writeFloat(hips.x)
                stream.writeFloat(hips.y - if (clip == null) lowest else floor)
                stream.writeFloat(hips.z)
                for (q in rotations) {
                    stream.writeFloat(q.x)
                    stream.writeFloat(q.y)
                    stream.writeFloat(q.z)
                    stream.writeFloat(q.w)
                }
            }
        }

        val hold = AppSettings().workoutDemoHoldMs.toLong()
        for (move in MorningExercise.entries) {
            val duration = 2 * (move.tempoMs + if (move.demoClip == null) hold else 0)
            record("workout.${move.name}", duration, move.guideA == move.guideB) { move.demoAt(it, hold) }
        }
        val handHold = (AppSettings().handCoachHoldSeconds * 1000).toLong()
        for (move in DeskExercise.entries) {
            val duration = HandDemos.of(move, handHold)?.cycleMs ?: (2 * (move.tempoMs + DemoCycle.POSE_HOLD_MS))
            record("relief.${move.name}", duration, move.guideA == move.guideB) { move.demoAt(it, handHold) }
        }
        for (move in CircuitMove.entries) {
            val held = move.keys.size == 1
            val duration = if (held) (AppSettings().yogaTrainerHoldSeconds * 1000).toLong() else move.cycleMs
            record("circuit.${move.name}", duration, held, move::demoAt)
        }
        for (move in YogaPose.entries) {
            record("yoga.${move.name}", (AppSettings().yogaTrainerHoldSeconds * 1000).toLong(), true) { move.demo() }
        }
    }
}
