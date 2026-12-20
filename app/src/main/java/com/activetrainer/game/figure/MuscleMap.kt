package com.activetrainer.game.figure

import com.activetrainer.i18n.tr
import kotlin.math.abs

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
) {
    fun mirrored() = copy(side = side.mirrored())
}

/** Primary (vivid coral-red) and secondary/stabilizer (warm amber) muscles involved in one exercise. */
internal data class ExerciseMuscles(
    val primary: List<MuscleTarget>,
    val secondary: List<MuscleTarget> = emptyList(),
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

        /** Highlight colour for primary working muscles (vibrant anatomical coral-red). */
        const val PRIMARY_COLOR = 0xFFF43F5E.toInt()

        /** Highlight colour for secondary / stabilizer muscles (warm amber). */
        const val SECONDARY_COLOR = 0xFFF59E0B.toInt()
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
        val mainBone = Array(vertexCount) { v ->
            var best = 0
            for (k in 1 until 4) if (asset.weights[v * 4 + k] > asset.weights[v * 4 + best]) best = k
            asset.bones[asset.joints[v * 4 + best]].name
        }
        for (v in 0 until vertexCount) {
            val px = pos[v * 3]
            val py = pos[v * 3 + 1]
            val pz = pos[v * 3 + 2]
            val nx = nrm[v * 3]
            val ny = nrm[v * 3 + 1]
            val nz = nrm[v * 3 + 2]
            val bone = mainBone[v]
            val ax = abs(px)
            val anx = abs(nx)

            var bits = 0
            if (px <= 0.018f) bits = bits or RIGHT_BIT
            if (px >= -0.018f) bits = bits or LEFT_BIT
            sideBits[v] = bits.toByte()

            fun set(m: MuscleGroup, value: Float) {
                if (value > 0.01f) weights[m.ordinal * vertexCount + v] = value.coerceIn(0f, 1f)
            }

            if (bone == "neck_01" || (bone.startsWith("clavicle") && py > 1.43f && ax < 0.14f)) {
                set(MuscleGroup.NECK_TRAPS, band(py, 1.44f, 1.62f, 0.025f))
            }
            if ((bone.startsWith("upperarm") && ax < 0.28f) || (bone.startsWith("clavicle") && ax > 0.10f && py > 1.37f)) {
                set(MuscleGroup.SHOULDERS, smoothstep(0.10f, 0.16f, ax) * (1f - smoothstep(0.22f, 0.28f, ax)))
            }
            if (bone in CHEST_BONES && pz > 0.002f && nz > 0.12f) {
                set(MuscleGroup.CHEST, band(py, 1.25f, 1.48f, 0.028f) * smoothstep(0.12f, 0.42f, nz) * (1f - smoothstep(0.13f, 0.18f, ax)))
            }
            if (bone in UPPER_BACK_BONES && pz < -0.015f && nz < -0.10f) {
                set(MuscleGroup.UPPER_BACK, band(py, 1.27f, 1.52f, 0.028f) * smoothstep(0.10f, 0.42f, -nz))
            }
            if ((bone == "spine_02" || bone == "spine_03") && pz < 0.025f && ax > 0.05f) {
                set(MuscleGroup.LATS, band(py, 1.14f, 1.40f, 0.028f) * smoothstep(0.045f, 0.09f, ax) * smoothstep(-0.15f, 0.28f, -nz + anx * 0.45f))
            }
            if ((bone == "spine_01" || bone == "spine_02" || bone == "pelvis") && pz < -0.018f && nz < -0.18f && ax < 0.105f) {
                set(MuscleGroup.LOWER_BACK, band(py, 0.98f, 1.21f, 0.028f) * smoothstep(0.18f, 0.48f, -nz))
            }
            if ((bone == "pelvis" || bone == "spine_01" || bone == "spine_02") && pz > 0.018f && nz > 0.20f && ax < 0.098f) {
                set(MuscleGroup.ABS, band(py, 0.95f, 1.29f, 0.028f) * smoothstep(0.20f, 0.52f, nz) * (1f - smoothstep(0.065f, 0.098f, ax)))
            }
            if ((bone == "spine_01" || bone == "spine_02") && ax > 0.06f) {
                set(MuscleGroup.OBLIQUES, band(py, 0.99f, 1.28f, 0.028f) * smoothstep(0.058f, 0.092f, ax) * smoothstep(0.18f, 0.52f, anx))
            }
            if (bone.startsWith("upperarm") && ax >= 0.21f) {
                val dist = smoothstep(0.21f, 0.28f, ax)
                if (nz > -0.10f || pz > -0.064f) {
                    set(MuscleGroup.BICEPS, dist * smoothstep(-0.18f, 0.24f, nz + ny * 0.30f))
                }
                if (nz < 0.10f || pz < -0.066f) {
                    set(MuscleGroup.TRICEPS, dist * smoothstep(-0.18f, 0.24f, -nz - ny * 0.30f))
                }
            }
            if (bone.startsWith("lowerarm")) {
                set(MuscleGroup.FOREARMS, 1f)
            }
            if (isHandBone(bone)) {
                set(MuscleGroup.HANDS_WRISTS, 1f)
            }
            if ((bone == "pelvis" || bone.startsWith("thigh")) && pz < -0.008f && nz < -0.12f) {
                set(MuscleGroup.GLUTES, band(py, 0.76f, 1.03f, 0.032f) * smoothstep(0.12f, 0.44f, -nz))
            }
            if ((bone == "pelvis" || bone.startsWith("thigh")) && ax > 0.088f && anx > 0.25f) {
                set(MuscleGroup.OUTER_HIPS, band(py, 0.74f, 1.02f, 0.032f) * smoothstep(0.085f, 0.12f, ax) * smoothstep(0.25f, 0.58f, anx))
            }
            if ((bone == "pelvis" || bone.startsWith("thigh")) && pz > 0.015f && nz > 0.18f) {
                set(MuscleGroup.HIP_FLEXORS, band(py, 0.79f, 1.00f, 0.028f) * smoothstep(0.18f, 0.48f, nz))
            }
            if (bone.startsWith("thigh") && (pz > -0.01f || nz > 0.05f)) {
                set(MuscleGroup.QUADS, band(py, 0.53f, 0.89f, 0.032f) * smoothstep(0.02f, 0.38f, nz + anx * 0.18f))
            }
            if (bone.startsWith("thigh") && (pz < -0.005f || nz < -0.05f)) {
                set(MuscleGroup.HAMSTRINGS, band(py, 0.53f, 0.84f, 0.032f) * smoothstep(0.02f, 0.38f, -nz + anx * 0.15f))
            }
            if (bone.startsWith("thigh") && ax < 0.09f) {
                val medial = if (px > 0f) -nx else nx
                if (medial > 0.15f) {
                    set(MuscleGroup.INNER_THIGHS, band(py, 0.56f, 0.89f, 0.032f) * smoothstep(0.15f, 0.52f, medial))
                }
            }
            if (bone.startsWith("calf") && (pz < -0.005f || nz < 0.05f)) {
                set(MuscleGroup.CALVES, band(py, 0.14f, 0.51f, 0.032f) * smoothstep(-0.10f, 0.32f, -nz + anx * 0.18f))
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
                val w = weights[base + v]
                if (w > out[v]) out[v] = w
            }
        }
    }

    private companion object {
        const val RIGHT_BIT = 1
        const val LEFT_BIT = 2
        const val BOTH_BITS = RIGHT_BIT or LEFT_BIT

        val CHEST_BONES = setOf("spine_02", "spine_03", "clavicle_l", "clavicle_r")
        val UPPER_BACK_BONES = setOf("spine_02", "spine_03", "clavicle_l", "clavicle_r")

        fun isHandBone(bone: String) = bone.startsWith("hand") ||
            bone.startsWith("index") || bone.startsWith("middle") ||
            bone.startsWith("ring") || bone.startsWith("pinky") || bone.startsWith("thumb")

        fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun band(x: Float, lo: Float, hi: Float, feather: Float): Float =
            smoothstep(lo - feather, lo + feather, x) * (1f - smoothstep(hi - feather, hi + feather, x))
    }
}
