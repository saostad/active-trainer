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

/** What the coach has on. Every part of the figure belongs to a layer of the file, and an outfit shows some of them. */
internal enum class Outfit(vararg layers: Int) {
    /** Sportswear and running shoes. */
    SHOD(FigureAsset.ALWAYS, FigureAsset.DRESSED, FigureAsset.IN_SHOES),

    /** Sportswear and bare feet, for the mat. */
    BAREFOOT(FigureAsset.ALWAYS, FigureAsset.DRESSED, FigureAsset.BARE_FEET),

    /** As little as leaves the muscles in sight. */
    ANATOMY(FigureAsset.ALWAYS, FigureAsset.UNDRESSED, FigureAsset.BARE_FEET);

    val layers: IntArray = layers
}

/**
 * The demo figure: a skinned person and its motion clips, read from the binary that tools/figure/build_athlete.py
 * writes (little-endian; the layout is documented there). The file holds everything the coach can wear at once; take the
 * figure in one [Outfit] from [wearing].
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
    /** What each vertex is: [SKIN], [SHORTS], [EYE], [HAIR], [BROW], [LASH], [WEAR] or [LEGGINGS]. */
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
    /** The solid triangles: skin, clothes and eyes. */
    val indices: ShortArray,
    /** The see-through ones: hair, brows and lashes. */
    val hairIndices: ShortArray,
    val clips: Map<String, FigureClip>,
    /** Solid triangles that are not drawn: skin just under the clothes, which the skin in sight still hangs on to. */
    val hidden: ShortArray = ShortArray(0),
    /** Where each layer's part of [indices] ends; empty for a figure already in its outfit. */
    private val layerEnds: IntArray = IntArray(0),
) {
    /** The vertices in sight that can touch the floor or a hand. Hair is left out: it gives way under a lying head. */
    val solid: IntArray by lazy { indices.map { it.toInt() and 0xFFFF }.distinct().toIntArray() }

    /** Bends this figure to its bones. Not thread-safe. */
    val skin = FigureSkin(this)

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
        skin.skin(globals, positions, normals)
    }

    val vertexCount: Int get() = bindPositions.size / 3

    fun bone(name: String): Int {
        val index = bones.indexOfFirst { it.name == name }
        require(index >= 0) { "figure has no bone named $name" }
        return index
    }

    /** The figure in [outfit] alone, with only the vertices that takes. */
    fun wearing(outfit: Outfit): FigureAsset {
        check(layerEnds.isNotEmpty()) { "the figure is already dressed" }
        fun layer(i: Int) = indices.copyOfRange(if (i == 0) 0 else layerEnds[i - 1], layerEnds[i])
        fun at(all: ShortArray, i: Int) = all[i].toInt() and 0xFFFF
        val shown = outfit.layers.map(::layer).fold(ShortArray(0)) { all, more -> all + more }
        val keep = BooleanArray(vertexCount)
        for (i in shown.indices) keep[twin[at(shown, i)]] = true
        // Skin relaxes over its neighbours: keep a few rings of what the clothes hide, or it would let go at their edges.
        val rest = layerEnds.indices.filter { it !in outfit.layers }.map(::layer).fold(ShortArray(0)) { all, more -> all + more }
        val near = BooleanArray(rest.size / 3)
        repeat(HIDDEN_RINGS) {
            val reached = near.indices.filter { t -> !near[t] && (0..2).any { keep[twin[at(rest, t * 3 + it)]] } }
            for (t in reached) {
                near[t] = true
                for (i in 0..2) keep[twin[at(rest, t * 3 + i)]] = true
            }
        }
        val under = near.indices.filter { near[it] }.flatMap { t -> List(3) { rest[t * 3 + it] } }.toShortArray()
        for (part in listOf(shown, under, hairIndices)) for (i in part.indices) {
            keep[at(part, i)] = true
            keep[twin[at(part, i)]] = true
        }
        val kept = keep.indices.filter { keep[it] }.toIntArray()
        val placeOf = IntArray(vertexCount)
        kept.forEachIndexed { to, from -> placeOf[from] = to }
        fun floats(all: FloatArray, each: Int) = FloatArray(kept.size * each) { all[kept[it / each] * each + it % each] }
        fun moved(all: ShortArray) = ShortArray(all.size) { placeOf[at(all, it)].toShort() }
        return FigureAsset(
            bones, floats(bindPositions, 3), floats(bindNormals, 3), floats(uv, 2),
            IntArray(kept.size * 4) { joints[kept[it / 4] * 4 + it % 4] }, floats(weights, 4),
            ByteArray(kept.size) { material[kept[it]] }, floats(ao, 1), floats(fiber, 1),
            IntArray(kept.size) { flatColor[kept[it]] }, IntArray(kept.size) { placeOf[twin[kept[it]]] }, floats(relax, 1),
            moved(shown), moved(hairIndices), clips, moved(under),
        )
    }

    companion object {
        const val VERSION = 4
        const val SKIN: Byte = 0
        const val SHORTS: Byte = 1
        const val EYE: Byte = 2
        const val HAIR: Byte = 3
        const val BROW: Byte = 4
        const val LASH: Byte = 5

        /** Shirt, socks and shoes, which have a picture; and tights, which are drawn like the shorts. 6 is [FigureGl.PLAIN]. */
        const val WEAR: Byte = 7
        const val LEGGINGS: Byte = 8

        /** The file's layers, in its order: LAYERS in tools/figure/athlete_parts.py. */
        const val ALWAYS = 0
        const val DRESSED = 1
        const val UNDRESSED = 2
        const val IN_SHOES = 3
        const val BARE_FEET = 4
        private const val LAYERS = 5

        private const val HIDDEN_RINGS = 4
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
                require(material[v] in SKIN..LASH || material[v] == WEAR || material[v] == LEGGINGS) { "vertex $v is of unknown material ${material[v]}" }
                ao[v] = (b.get().toInt() and 0xFF) / 255f
                fiber[v] = (b.get().toInt() and 0xFF) / 255f
                repeat(3) { flatColor[v] = (flatColor[v] shl 8) or (b.get().toInt() and 0xFF) }
                twin[v] = b.short.toInt() and 0xFFFF
                require(twin[v] <= v && twin[twin[v]] == twin[v]) { "vertex $v has a bad twin ${twin[v]}" }
                relax[v] = (b.get().toInt() and 0xFF) / 255f
            }

            val counts = IntArray(LAYERS + 1) { b.int }
            require(counts[ALWAYS] > 0 && counts.all { it >= 0 && it % 3 == 0 }) { "bad index counts ${counts.toList()}" }
            fun triangles(count: Int) = ShortArray(count) {
                val index = b.short
                require((index.toInt() and 0xFFFF) < vertexCount) { "index $index is past the last vertex" }
                index
            }
            val layerEnds = counts.copyOf(LAYERS)
            for (i in 1 until LAYERS) layerEnds[i] += layerEnds[i - 1]
            val indices = triangles(layerEnds.last())
            val hairIndices = triangles(counts.last())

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
            return FigureAsset(bones, positions, normals, uv, joints, weights, material, ao, fiber, flatColor, twin, relax, indices, hairIndices, clips, layerEnds = layerEnds)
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
