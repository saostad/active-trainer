package com.activetrainer.game.figure

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class FigureBone(
    val name: String,
    val parent: Int,
    val restTranslation: Vec3,
    val restRotation: Quat,
    val restScale: Vec3,
    /** Column-major inverse bind matrix. */
    val inverseBind: FloatArray,
)

/** A sampled motion clip: per frame, the pelvis translation and every bone's local rotation. */
internal class FigureClip(
    val name: String,
    val fps: Float,
    val frameCount: Int,
    val pelvis: FloatArray,
    val rotations: FloatArray,
) {
    val durationMs: Float get() = (frameCount - 1) / fps * 1000f
}

/**
 * The demo figure: a skinned mannequin mesh and its motion clips, read from the binary that
 * tools/figure/build_athlete.py writes (little-endian; the layout is documented there).
 */
internal class FigureAsset(
    val bones: List<FigureBone>,
    /** x, y, z per vertex. */
    val positions: FloatArray,
    val normals: FloatArray,
    /** Four bone indices per vertex. */
    val joints: IntArray,
    /** Four weights per vertex, summing to 1. */
    val weights: FloatArray,
    /** Material ID per vertex: 0 = smooth mannequin skin, 1 = matte charcoal gym shorts, 2 = waistband accent. */
    val material: ByteArray,
    /** Pre-baked studio ambient occlusion & anatomical muscle-groove cavity factor (0..1) per vertex. */
    val ao: FloatArray,
    /** Precomputed physiological muscle-fiber striation pattern (0..1) per vertex. */
    val fiber: FloatArray,
    val indices: ShortArray,
    val clips: Map<String, FigureClip>,
) {
    val vertexCount: Int get() = positions.size / 3

    fun bone(name: String): Int {
        val index = bones.indexOfFirst { it.name == name }
        require(index >= 0) { "figure has no bone named $name" }
        return index
    }

    companion object {
        const val VERSION = 2
        const val MATERIAL_SKIN: Byte = 0
        const val MATERIAL_SHORTS: Byte = 1
        const val MATERIAL_WAISTBAND: Byte = 2
        private const val MAGIC = 0x47465441 // "ATFG" read little-endian

        fun read(input: InputStream): FigureAsset = parse(ByteBuffer.wrap(input.readBytes()).order(ByteOrder.LITTLE_ENDIAN))

        fun parse(b: ByteBuffer): FigureAsset {
            require(b.int == MAGIC) { "not a figure file" }
            val version = b.int
            require(version == VERSION) { "figure file version $version, expected $VERSION" }
            val boneCount = b.int
            require(boneCount in 1..255) { "bad bone count $boneCount" }
            val bones = List(boneCount) {
                val name = b.string()
                val parent = b.short.toInt()
                val t = b.vec3()
                val r = Quat(b.float, b.float, b.float, b.float)
                val s = b.vec3()
                val ibm = FloatArray(16) { b.float }
                FigureBone(name, parent, t, r, s, ibm)
            }
            bones.forEachIndexed { i, bone ->
                require(bone.parent in -1 until boneCount && bone.parent != i) { "bone ${bone.name} has a bad parent" }
            }

            val vertexCount = b.int
            require(vertexCount in 3..Short.MAX_VALUE) { "bad vertex count $vertexCount" }
            val positions = FloatArray(vertexCount * 3)
            val normals = FloatArray(vertexCount * 3)
            val joints = IntArray(vertexCount * 4)
            val weights = FloatArray(vertexCount * 4)
            val material = ByteArray(vertexCount)
            val ao = FloatArray(vertexCount)
            val fiber = FloatArray(vertexCount)
            for (v in 0 until vertexCount) {
                for (k in 0 until 3) positions[v * 3 + k] = b.float
                for (k in 0 until 3) normals[v * 3 + k] = b.float
                for (k in 0 until 4) {
                    val joint = b.get().toInt() and 0xFF
                    require(joint < boneCount) { "vertex $v uses missing bone $joint" }
                    joints[v * 4 + k] = joint
                }
                for (k in 0 until 4) weights[v * 4 + k] = b.float
                material[v] = b.get()
                ao[v] = (b.get().toInt() and 0xFF) / 255f
                fiber[v] = (b.get().toInt() and 0xFF) / 255f
            }

            val indexCount = b.int
            require(indexCount > 0 && indexCount % 3 == 0) { "bad index count $indexCount" }
            val indices = ShortArray(indexCount) {
                val index = b.short
                require((index.toInt() and 0xFFFF) < vertexCount) { "index $index is past the last vertex" }
                index
            }

            val clipCount = b.int
            require(clipCount in 0..64) { "bad clip count $clipCount" }
            val clips = LinkedHashMap<String, FigureClip>()
            repeat(clipCount) {
                val name = b.string()
                val fps = b.float
                val frames = b.int
                require(fps > 0f && frames in 2..10_000) { "clip $name has $frames frames at $fps fps" }
                val pelvis = FloatArray(frames * 3)
                val rotations = FloatArray(frames * boneCount * 4)
                for (f in 0 until frames) {
                    for (k in 0 until 3) pelvis[f * 3 + k] = b.float
                    for (k in 0 until boneCount * 4) rotations[(f * boneCount) * 4 + k] = b.float
                }
                clips[name] = FigureClip(name, fps, frames, pelvis, rotations)
            }
            require(!b.hasRemaining()) { "figure file has ${b.remaining()} unread bytes" }
            return FigureAsset(bones, positions, normals, joints, weights, material, ao, fiber, indices, clips)
        }

        private fun ByteBuffer.vec3() = Vec3(float, float, float)

        private fun ByteBuffer.string(): String {
            val length = get().toInt() and 0xFF
            val bytes = ByteArray(length)
            get(bytes)
            return String(bytes, Charsets.UTF_8)
        }
    }
}
