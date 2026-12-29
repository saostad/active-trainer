package com.activetrainer.game.figure

import com.activetrainer.i18n.tr
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Anatomical muscle groups highlighted on the 3D demo figure and front/back body map. */
internal enum class MuscleGroup(
    private val enName: String,
    private val faName: String,
    val shownOnFront: Boolean,
    val shownOnBack: Boolean,
) {
    NECK_TRAPS("Neck & Traps", "گردن و ذوزنقه‌ای", shownOnFront = true, shownOnBack = true),
    SHOULDERS("Shoulders", "شانه‌ها", shownOnFront = true, shownOnBack = true),
    CHEST("Chest", "سینه", shownOnFront = true, shownOnBack = false),
    UPPER_BACK("Upper Back", "بالای کمر", shownOnFront = false, shownOnBack = true),
    LATS("Lats", "زیربغل", shownOnFront = false, shownOnBack = true),
    LOWER_BACK("Lower Back", "پایین کمر", shownOnFront = false, shownOnBack = true),
    ABS("Core", "شکم", shownOnFront = true, shownOnBack = false),
    OBLIQUES("Obliques", "پهلوها", shownOnFront = true, shownOnBack = false),
    BICEPS("Biceps", "جلوبازو", shownOnFront = true, shownOnBack = false),
    TRICEPS("Triceps", "پشت‌بازو", shownOnFront = false, shownOnBack = true),
    FOREARMS("Forearms", "ساعد", shownOnFront = true, shownOnBack = true),
    HANDS_WRISTS("Hands & Wrists", "دست و مچ", shownOnFront = true, shownOnBack = true),
    GLUTES("Glutes", "باسن", shownOnFront = false, shownOnBack = true),
    OUTER_HIPS("Outer Hips", "کنار لگن", shownOnFront = true, shownOnBack = true),
    HIP_FLEXORS("Hip Flexors", "خم‌کننده لگن", shownOnFront = true, shownOnBack = false),
    QUADS("Quads", "چهارسر ران", shownOnFront = true, shownOnBack = false),
    HAMSTRINGS("Hamstrings", "پشت ران", shownOnFront = false, shownOnBack = true),
    INNER_THIGHS("Inner Thighs", "داخل ران", shownOnFront = true, shownOnBack = true),
    CALVES("Calves", "ساق پا", shownOnFront = false, shownOnBack = true),
    ;

    val title: String get() = tr(enName, faName)
}

/**
 * Which anatomical side of the figure's body a muscle highlight applies to.
 * On the rest-pose mannequin (facing +Z), RIGHT is the figure's right side (x <= 0, screen-left)
 * and LEFT is the figure's left side (x >= 0, screen-right).
 */
internal enum class MuscleSide {
    BOTH,
    LEFT,
    RIGHT;

    fun mirrored(): MuscleSide = when (this) {
        BOTH -> BOTH
        LEFT -> RIGHT
        RIGHT -> LEFT
    }
}

internal data class MuscleTarget(
    val group: MuscleGroup,
    val side: MuscleSide = MuscleSide.BOTH,
    /** How hard it works at this moment, 0..1. */
    val effort: Float = 1f,
) {
    fun mirrored() = copy(side = side.mirrored())
}

/** Primary (working) and secondary (stabilizing) muscles involved in one exercise. */
internal data class ExerciseMuscles(
    val primary: List<MuscleTarget>,
    val secondary: List<MuscleTarget> = emptyList(),
    val palette: Map<MuscleGroup, Int> = emptyMap(),
) {
    fun mirrored() = ExerciseMuscles(primary.map { it.mirrored() }, secondary.map { it.mirrored() })

    fun primaryNames(): String = primary.map { it.group.title }.distinct().joinToString(tr(", ", "، "))

    fun secondaryNames(): String = secondary.map { it.group.title }.distinct().joinToString(tr(", ", "، "))

    companion object {
        /** Convenience builder for bilateral primary and optional bilateral secondary muscles. */
        fun of(vararg primary: MuscleGroup, secondary: List<MuscleGroup> = emptyList()) = ExerciseMuscles(
            primary = primary.map { MuscleTarget(it) },
            secondary = secondary.map { MuscleTarget(it) },
        )

        /** Highlight colour for the working muscles. */
        const val PRIMARY_COLOR = 0xFFE0383E.toInt()

        /** Highlight colour for the stabilizing muscles: the same red, paler. */
        const val SECONDARY_COLOR = 0xFFE89A90.toInt()
    }
}

/**
 * One soft muscle belly in the rest pose (metres; the figure faces +Z, its left side is +X). Bilateral bellies give
 * |x| for [cx]. A vertex inside the ellipsoid is lit fully in its core and fades out towards the shell, so the lit
 * patch is where the body's surface passes through it: a rounded, anatomical shape rather than a box.
 */
private class Belly(
    val cx: Float, val cy: Float, val cz: Float,
    val rx: Float, val ry: Float, val rz: Float,
    /** Which way the surface must face to be lit: +1 front, -1 back, 0 any. */
    val facing: Int = 0,
) {
    fun weight(ax: Float, y: Float, z: Float, nz: Float): Float {
        val dx = (ax - cx) / rx
        val dy = (y - cy) / ry
        val dz = (z - cz) / rz
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        if (d >= 1f) return 0f
        val core = 1f - smoothstep(CORE, 1f, d)
        val face = when {
            facing > 0 -> smoothstep(-0.25f, 0.25f, nz)
            facing < 0 -> smoothstep(-0.25f, 0.25f, -nz)
            else -> 1f
        }
        return core * face
    }

    private companion object {
        /** Share of the radius lit fully; the rest fades out. */
        const val CORE = 0.45f
    }
}

/**
 * Precomputed per-vertex smooth anatomical weights on the rest-pose 3D mannequin mesh.
 * Because weights live on vertex indices, highlights deform naturally with every posed bone.
 */
internal class FigureMuscleWeights(asset: FigureAsset) {
    private val vertexCount = asset.vertexCount
    private val muscleCount = MuscleGroup.entries.size

    /** Flat matrix [muscleOrdinal * vertexCount + vertex] with smooth 0..1 muscle-belly weights. */
    private val weights = FloatArray(muscleCount * vertexCount)

    /** Bit 0 = belongs to figure's right side (x <= 0.015), bit 1 = belongs to figure's left side (x >= -0.015). */
    private val sideBits = ByteArray(vertexCount)

    /** Reusable per-vertex activation buffers for the currently shaded exercise. */
    val primaryAmount = FloatArray(vertexCount)
    val secondaryAmount = FloatArray(vertexCount)
    private var cached: ExerciseMuscles? = null

    init {
        val pos = asset.positions
        val nrm = asset.normals
        val region = IntArray(vertexCount) { v ->
            var best = 0
            for (k in 1 until 4) if (asset.weights[v * 4 + k] > asset.weights[v * 4 + best]) best = k
            regionOf(asset.bones[asset.joints[v * 4 + best]].name)
        }
        for (v in 0 until vertexCount) {
            val px = pos[v * 3]
            val py = pos[v * 3 + 1]
            val pz = pos[v * 3 + 2]
            val nz = nrm[v * 3 + 2]
            val ax = abs(px)
            // Normal pointing towards the body's midline, for the inner thigh.
            val medial = if (px > 0f) -nrm[v * 3] else nrm[v * 3]

            var bits = 0
            if (px <= 0.018f) bits = bits or RIGHT_BIT
            if (px >= -0.018f) bits = bits or LEFT_BIT
            sideBits[v] = bits.toByte()

            for (shape in SHAPES) {
                if (region[v] and shape.regions == 0) continue
                var w = 0f
                for (b in shape.bellies) w = max(w, b.weight(ax, py, pz, nz))
                if (shape.group == MuscleGroup.INNER_THIGHS) w *= smoothstep(0.05f, 0.45f, medial)
                if (shape.group == MuscleGroup.HANDS_WRISTS) w = smoothstep(WRIST_X - 0.03f, WRIST_X + 0.02f, ax)
                val i = shape.group.ordinal * vertexCount + v
                if (w > weights[i]) weights[i] = w
            }
        }
        // Vertices split for the picture soften as one, so no edge shows along its seams.
        soften(IntArray(asset.indices.size) { asset.twin[asset.indices[it].toInt() and 0xFFFF] })
        for (m in 0 until muscleCount) for (v in 0 until vertexCount) weights[m * vertexCount + v] = weights[m * vertexCount + asset.twin[v]]
    }

    /** Averages each weight with its mesh neighbours a few times, so no highlight shows a stepped edge. */
    private fun soften(indices: IntArray) {
        val sum = FloatArray(vertexCount)
        val count = IntArray(vertexCount)
        for (pass in 0 until SOFTEN_PASSES) {
            for (m in 0 until muscleCount) {
                val base = m * vertexCount
                sum.fill(0f)
                count.fill(0)
                var t = 0
                while (t + 2 < indices.size) {
                    val a = indices[t]
                    val b = indices[t + 1]
                    val c = indices[t + 2]
                    val wa = weights[base + a]
                    val wb = weights[base + b]
                    val wc = weights[base + c]
                    sum[a] += wb + wc; count[a] += 2
                    sum[b] += wa + wc; count[b] += 2
                    sum[c] += wa + wb; count[c] += 2
                    t += 3
                }
                for (v in 0 until vertexCount) {
                    if (count[v] == 0) continue
                    weights[base + v] = weights[base + v] * 0.5f + sum[v] / count[v] * 0.5f
                }
            }
        }
    }

    /** Populates [primaryAmount] and [secondaryAmount] for [muscles], cached across frames for the same exercise. */
    fun prepare(muscles: ExerciseMuscles?) {
        if (muscles == cached) return
        cached = muscles
        primaryAmount.fill(0f)
        secondaryAmount.fill(0f)
        if (muscles == null) return
        accumulate(muscles.primary, primaryAmount)
        accumulate(muscles.secondary, secondaryAmount)
    }

    /** The strongest anatomical region on each vertex, independent of the current movement. */
    val region by lazy {
        Array(vertexCount) { v ->
            val best = MuscleGroup.entries.maxBy { weights[it.ordinal * vertexCount + v] }
            best.takeIf { weights[it.ordinal * vertexCount + v] > 0f }
        }
    }

    /** Number of vertices with weight >= 0.3 for [group], useful for unit tests. */
    fun vertexCountFor(group: MuscleGroup): Int {
        val base = group.ordinal * vertexCount
        var n = 0
        for (v in 0 until vertexCount) if (weights[base + v] >= 0.3f) n++
        return n
    }

    private fun accumulate(targets: List<MuscleTarget>, out: FloatArray) {
        for (target in targets) {
            val base = target.group.ordinal * vertexCount
            val mask = when (target.side) {
                MuscleSide.BOTH -> BOTH_BITS
                MuscleSide.RIGHT -> RIGHT_BIT
                MuscleSide.LEFT -> LEFT_BIT
            }
            for (v in 0 until vertexCount) {
                if ((sideBits[v].toInt() and mask) == 0) continue
                val w = weights[base + v] * target.effort
                if (w > out[v]) out[v] = w
            }
        }
    }

    private class Shape(val group: MuscleGroup, val regions: Int, vararg val bellies: Belly)

    private companion object {
        const val RIGHT_BIT = 1
        const val LEFT_BIT = 2
        const val BOTH_BITS = RIGHT_BIT or LEFT_BIT

        /** Mesh smoothing passes over the weights. */
        const val SOFTEN_PASSES = 3

        /** Distance of the wrist from the midline in the rest pose. */
        const val WRIST_X = 0.76f

        // Body regions, by each vertex's strongest bone.
        const val HEAD = 1
        const val NECK = 2
        const val TORSO = 4
        const val UPPER_ARM = 8
        const val FOREARM = 16
        const val HAND = 32
        const val HIPS = 64
        const val THIGH = 128
        const val SHIN = 256
        const val FOOT = 512

        fun regionOf(bone: String): Int = when {
            bone == "head" -> HEAD
            bone == "neck_01" -> NECK
            bone.startsWith("spine") || bone.startsWith("clavicle") -> TORSO
            bone == "pelvis" -> HIPS
            bone.startsWith("upperarm") -> UPPER_ARM
            bone.startsWith("lowerarm") -> FOREARM
            isHandBone(bone) -> HAND
            bone.startsWith("thigh") -> THIGH
            bone.startsWith("calf") -> SHIN
            bone.startsWith("foot") || bone.startsWith("ball") -> FOOT
            else -> 0
        }

        /**
         * The muscle bellies on the rest-pose figure (1.83 m tall, arms out level at y 1.46, wrists at x 0.76,
         * knees at y 0.54, the hips' joints at y 0.99).
         */
        val SHAPES = arrayOf(
            // Upper trapezius: the slope from the neck to the shoulder, plus the sides of the neck.
            Shape(
                MuscleGroup.NECK_TRAPS, NECK or TORSO,
                Belly(0.085f, 1.515f, -0.025f, 0.095f, 0.070f, 0.095f),
                Belly(0.040f, 1.575f, -0.010f, 0.050f, 0.065f, 0.065f),
            ),
            // Deltoid: the cap over the shoulder joint, tapering to its insertion part-way down the arm.
            Shape(
                MuscleGroup.SHOULDERS, TORSO or UPPER_ARM,
                Belly(0.222f, 1.462f, 0.012f, 0.085f, 0.085f, 0.090f),
                Belly(0.283f, 1.462f, 0.012f, 0.050f, 0.060f, 0.065f),
            ),
            // Pectoralis major: a fan from the breastbone to the front of the armpit.
            Shape(
                MuscleGroup.CHEST, TORSO or UPPER_ARM,
                Belly(0.080f, 1.375f, 0.135f, 0.100f, 0.080f, 0.060f, facing = 1),
                Belly(0.155f, 1.410f, 0.095f, 0.060f, 0.055f, 0.060f, facing = 1),
            ),
            // Rhomboids and the middle and lower trapezius, between the shoulder blades.
            Shape(
                MuscleGroup.UPPER_BACK, TORSO or NECK,
                Belly(0.075f, 1.390f, -0.100f, 0.095f, 0.100f, 0.060f, facing = -1),
                Belly(0.035f, 1.270f, -0.085f, 0.050f, 0.080f, 0.050f, facing = -1),
            ),
            // Latissimus dorsi: the wide V from under the armpit down the sides of the back.
            Shape(
                MuscleGroup.LATS, TORSO or UPPER_ARM,
                Belly(0.115f, 1.250f, -0.065f, 0.075f, 0.145f, 0.080f),
                Belly(0.155f, 1.355f, -0.045f, 0.060f, 0.080f, 0.080f),
            ),
            // Erector spinae: two columns either side of the lower spine.
            Shape(
                MuscleGroup.LOWER_BACK, TORSO or HIPS,
                Belly(0.042f, 1.120f, -0.058f, 0.050f, 0.150f, 0.064f, facing = -1),
            ),
            // Rectus abdominis: two columns either side of the midline, from the ribs to the pelvis.
            Shape(
                MuscleGroup.ABS, TORSO or HIPS,
                Belly(0.048f, 1.130f, 0.135f, 0.062f, 0.165f, 0.055f, facing = 1),
            ),
            // External obliques: the sides of the waist.
            Shape(
                MuscleGroup.OBLIQUES, TORSO or HIPS,
                Belly(0.125f, 1.120f, 0.045f, 0.055f, 0.130f, 0.090f),
            ),
            // Biceps: the front of the upper arm (palms face down in the rest pose).
            Shape(
                MuscleGroup.BICEPS, UPPER_ARM,
                Belly(0.335f, 1.452f, 0.060f, 0.115f, 0.052f, 0.045f),
            ),
            // Triceps: the back of the upper arm.
            Shape(
                MuscleGroup.TRICEPS, UPPER_ARM,
                Belly(0.325f, 1.458f, -0.035f, 0.125f, 0.055f, 0.045f),
            ),
            // Forearm flexors and extensors: their bellies sit in the upper two thirds of the forearm.
            Shape(
                MuscleGroup.FOREARMS, FOREARM or UPPER_ARM,
                Belly(0.543f, 1.455f, 0.020f, 0.150f, 0.060f, 0.060f),
            ),
            Shape(MuscleGroup.HANDS_WRISTS, FOREARM or HAND),
            // Gluteus maximus.
            Shape(
                MuscleGroup.GLUTES, HIPS or THIGH or TORSO,
                Belly(0.085f, 0.890f, -0.080f, 0.110f, 0.120f, 0.085f, facing = -1),
                Belly(0.140f, 0.895f, -0.055f, 0.065f, 0.095f, 0.070f),
            ),
            // Gluteus medius and tensor fasciae latae: the outside of the hip.
            Shape(
                MuscleGroup.OUTER_HIPS, HIPS or THIGH,
                Belly(0.165f, 0.925f, 0.000f, 0.075f, 0.125f, 0.105f),
                Belly(0.145f, 0.930f, 0.070f, 0.062f, 0.095f, 0.068f),
            ),
            // Iliopsoas and the top of rectus femoris, in the crease at the front of the hip.
            Shape(
                MuscleGroup.HIP_FLEXORS, HIPS or THIGH or TORSO,
                Belly(0.095f, 0.915f, 0.110f, 0.060f, 0.080f, 0.050f, facing = 1),
                Belly(0.108f, 0.815f, 0.092f, 0.060f, 0.125f, 0.070f, facing = 1),
            ),
            // Quadriceps: the front and outside of the thigh, with the teardrop of vastus medialis above the knee.
            Shape(
                MuscleGroup.QUADS, THIGH,
                Belly(0.115f, 0.790f, 0.085f, 0.080f, 0.185f, 0.085f),
                Belly(0.125f, 0.670f, 0.060f, 0.070f, 0.150f, 0.085f),
                Belly(0.085f, 0.610f, 0.060f, 0.050f, 0.075f, 0.055f),
            ),
            // Hamstrings: the back of the thigh.
            Shape(
                MuscleGroup.HAMSTRINGS, THIGH,
                Belly(0.108f, 0.770f, -0.055f, 0.075f, 0.170f, 0.070f, facing = -1),
                Belly(0.110f, 0.645f, -0.045f, 0.065f, 0.130f, 0.065f, facing = -1),
            ),
            // Adductors: the inside of the thigh.
            Shape(
                MuscleGroup.INNER_THIGHS, THIGH or HIPS,
                Belly(0.050f, 0.800f, 0.005f, 0.055f, 0.160f, 0.085f),
            ),
            // Gastrocnemius and soleus: the upper back of the lower leg.
            Shape(
                MuscleGroup.CALVES, SHIN,
                Belly(0.118f, 0.390f, -0.058f, 0.064f, 0.150f, 0.066f, facing = -1),
            ),
        )

        fun isHandBone(bone: String) = bone.startsWith("hand") ||
            bone.startsWith("index") || bone.startsWith("middle") ||
            bone.startsWith("ring") || bone.startsWith("pinky") || bone.startsWith("thumb")
    }
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
