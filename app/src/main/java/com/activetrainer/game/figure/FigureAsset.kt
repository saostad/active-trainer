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
 * The demo figure: a skinned person and its motion clips, read from the binary that tools/figure/build_athlete.py
 * writes (little-endian; the layout is documented there).
 */
internal class FigureAsset(
    val bones: List<FigureBone>,
    /** x, y, z per vertex, in the arms-down stance the body was sculpted in. The inverse bind matrices start here. */
    val bindPositions: FloatArray,
    val bindNormals: FloatArray,
    /** Texture coordinate per vertex; on the shorts, metres across and up the standing body. */
    val uv: FloatArray,
    /** Four bone indices per vertex. */
    val joints: IntArray,
    /** Four weights per vertex, summing to 1. */
    val weights: FloatArray,
    /** What each vertex is: [SKIN], [SHORTS], [EYE], [HAIR], [BROW] or [LASH]. */
    val material: ByteArray,
    /** Pre-baked openness to the room (0..1) per vertex. */
    val ao: FloatArray,
    /** Precomputed physiological muscle-fiber striation pattern (0..1) per vertex. */
    val fiber: FloatArray,
    /** Each vertex's colour in its picture, 0xRRGGBB, for drawing without pictures. */
    val flatColor: IntArray,
    /** The first vertex at the same place: vertices split only for the picture move as one. */
    val twin: IntArray,
    /** How far skinning is relaxed at each vertex, 0..1. */
    val relax: FloatArray,
    /** The solid triangles: skin, shorts and eyes. */
    val indices: ShortArray,
    /** The see-through ones: hair, brows and lashes. */
    val hairIndices: ShortArray,
    val clips: Map<String, FigureClip>,
) {
    /** The figure in its rest pose, arms out level: x, y, z per vertex. */
    val positions = FloatArray(bindPositions.size)
    val normals = FloatArray(bindNormals.size)

    init {
        val globals = FloatArray(bones.size * 16)
        val done = BooleanArray(bones.size)
        fun place(b: Int) {
            if (done[b]) return
            val bone = bones[b]
            val local = FloatArray(16)
            Mat4.compose(local, 0, bone.restTranslation, bone.restRotation, bone.restScale)
            if (bone.parent < 0) local.copyInto(globals, b * 16) else {
                place(bone.parent)
                Mat4.multiply(globals, b * 16, globals, bone.parent * 16, local, 0)
            }
            done[b] = true
        }
        for (b in bones.indices) place(b)
        FigureSkin(this).skin(globals, positions, normals)
    }

    val vertexCount: Int get() = bindPositions.size / 3

    fun bone(name: String): Int {
        val index = bones.indexOfFirst { it.name == name }
        require(index >= 0) { "figure has no bone named $name" }
        return index
    }

    companion object {
        const val VERSION = 3
        const val SKIN: Byte = 0
        const val SHORTS: Byte = 1
        const val EYE: Byte = 2
        const val HAIR: Byte = 3
        const val BROW: Byte = 4
        const val LASH: Byte = 5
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
            val uv = FloatArray(vertexCount * 2)
            val joints = IntArray(vertexCount * 4)
            val weights = FloatArray(vertexCount * 4)
            val material = ByteArray(vertexCount)
            val ao = FloatArray(vertexCount)
            val fiber = FloatArray(vertexCount)
            val flatColor = IntArray(vertexCount)
            val twin = IntArray(vertexCount)
            val relax = FloatArray(vertexCount)
            for (v in 0 until vertexCount) {
                for (k in 0 until 3) positions[v * 3 + k] = b.float
                for (k in 0 until 3) normals[v * 3 + k] = b.float
                for (k in 0 until 2) uv[v * 2 + k] = b.float
                for (k in 0 until 4) {
                    val joint = b.get().toInt() and 0xFF
                    require(joint < boneCount) { "vertex $v uses missing bone $joint" }
                    joints[v * 4 + k] = joint
                }
                for (k in 0 until 4) weights[v * 4 + k] = b.float
                material[v] = b.get()
                require(material[v] in SKIN..LASH) { "vertex $v is of unknown material ${material[v]}" }
                ao[v] = (b.get().toInt() and 0xFF) / 255f
                fiber[v] = (b.get().toInt() and 0xFF) / 255f
                repeat(3) { flatColor[v] = (flatColor[v] shl 8) or (b.get().toInt() and 0xFF) }
                twin[v] = b.short.toInt() and 0xFFFF
                require(twin[v] <= v && twin[twin[v]] == twin[v]) { "vertex $v has a bad twin ${twin[v]}" }
                relax[v] = (b.get().toInt() and 0xFF) / 255f
            }

            val solidCount = b.int
            val hairCount = b.int
            fun triangles(count: Int) = ShortArray(count) {
                val index = b.short
                require((index.toInt() and 0xFFFF) < vertexCount) { "index $index is past the last vertex" }
                index
            }
            require(solidCount > 0 && solidCount % 3 == 0 && hairCount >= 0 && hairCount % 3 == 0) { "bad index counts $solidCount and $hairCount" }
            val indices = triangles(solidCount)
            val hairIndices = triangles(hairCount)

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
            return FigureAsset(bones, positions, normals, uv, joints, weights, material, ao, fiber, flatColor, twin, relax, indices, hairIndices, clips)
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
