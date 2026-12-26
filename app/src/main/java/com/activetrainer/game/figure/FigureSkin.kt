package com.activetrainer.game.figure

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Bends the figure's skin to its bones. Every vertex first follows its bones in proportion to their weights, which
 * pinches the inside of a folded joint and hollows the outside. The result is then relaxed over the mesh, and the relief
 * the same relaxing takes off the sculpted body is put back on the bent surface ("delta mush", Mancewicz et al. 2014),
 * so shoulders, elbows, hips and knees keep their flesh. [FastSkin] does the same several times faster once it is on.
 * Not thread-safe: use from one thread.
 */
internal class FigureSkin(private val asset: FigureAsset) {
    private val count = asset.vertexCount

    /** The vertices that are their own twin; the others copy theirs. */
    private val own = (0 until count).filter { asset.twin[it] == it }.toIntArray()
    private val copies = (0 until count).filter { asset.twin[it] != it }.toIntArray()

    /** The own vertices that relax, and each one's neighbours: those of the i-th are [neighbours] from [firstOf] i to i + 1. */
    private val soft: IntArray
    private val firstOf: IntArray
    private val neighbours: IntArray

    /** Every triangle that touches a relaxing vertex, by own vertices. */
    private val triangles: IntArray

    /** Per relaxing vertex: the sculpted relief, and the normal, on the frame of the relaxed surface. */
    private val relief: FloatArray
    private val reliefNormal: FloatArray

    private val matrices = FloatArray(asset.bones.size * 16)
    private var smooth = FloatArray(count * 3)
    private var next = FloatArray(count * 3)
    private val facing = FloatArray(count * 3)
    private val frame = FloatArray(9)

    init {
        val near = Array<HashSet<Int>?>(count) { null }
        val solid = asset.indices + asset.hidden
        val corners = IntArray(solid.size) { asset.twin[solid[it].toInt() and 0xFFFF] }
        for (t in corners.indices step 3) for (i in 0..2) {
            val v = corners[t + i]
            for (j in 0..2) if (corners[t + j] != v) (near[v] ?: HashSet<Int>().also { near[v] = it }) += corners[t + j]
        }
        soft = own.filter { asset.relax[it] > 0f && near[it] != null }.toIntArray()
        firstOf = IntArray(soft.size + 1)
        for (i in soft.indices) firstOf[i + 1] = firstOf[i] + near[soft[i]]!!.size
        neighbours = IntArray(firstOf[soft.size])
        for (i in soft.indices) near[soft[i]]!!.sorted().forEachIndexed { k, n -> neighbours[firstOf[i] + k] = n }
        val relaxes = BooleanArray(count)
        for (v in soft) relaxes[v] = true
        triangles = (corners.indices step 3).filter { t -> (0..2).any { relaxes[corners[t + it]] } }
            .flatMap { listOf(corners[it], corners[it + 1], corners[it + 2]) }.toIntArray()

        relief = FloatArray(soft.size * 3)
        reliefNormal = FloatArray(soft.size * 3)
        relaxed(asset.bindPositions)
        for (i in soft.indices) {
            val v = soft[i] * 3
            frameAt(i)
            for (axis in 0..2) for (k in 0..2) {
                relief[i * 3 + axis] += frame[axis * 3 + k] * (asset.bindPositions[v + k] - smooth[v + k])
                reliefNormal[i * 3 + axis] += frame[axis * 3 + k] * asset.bindNormals[v + k]
            }
        }
    }

    /** What [FastSkin] takes, in the order figure_skin.c names them; the last three are four floats per vertex of scratch. */
    private val floats by lazy {
        val scratch = Array(3) { FloatArray(count * 4) }
        arrayOf(
            matrices, asset.bindPositions, asset.bindNormals, asset.weights, asset.relax, relief, reliefNormal,
            FloatArray(0), FloatArray(0), *scratch,
        )
    }
    private val ints by lazy { arrayOf(asset.joints, asset.twin, own, copies, soft, firstOf, neighbours, triangles) }

    /**
     * The skin over the bones at [globals], into [positions] and [normals] (x, y, z per vertex). Without [relax] only
     * the bones' pull is worked out, which is enough to measure how far a pose reaches.
     */
    fun skin(globals: FloatArray, positions: FloatArray, normals: FloatArray, relax: Boolean = true) {
        for (b in asset.bones.indices) Mat4.multiply(matrices, b * 16, globals, b * 16, asset.bones[b].inverseBind, 0)
        if (FastSkin.on) {
            floats[POSITIONS] = positions
            floats[NORMALS] = normals
            check(FastSkin.bend(floats, ints, count, if (relax) ROUNDS else 0, STEP)) { "the skin's arrays could not be held in place" }
            return
        }
        follow(positions, normals)
        if (relax) {
            relaxed(positions)
            for (i in soft.indices) {
                val v = soft[i] * 3
                frameAt(i)
                val r = i * 3
                for (k in 0..2) {
                    positions[v + k] = smooth[v + k] + relief[r] * frame[k] + relief[r + 1] * frame[3 + k] + relief[r + 2] * frame[6 + k]
                    normals[v + k] = reliefNormal[r] * frame[k] + reliefNormal[r + 1] * frame[3 + k] + reliefNormal[r + 2] * frame[6 + k]
                }
            }
        }
        for (v in copies) {
            val from = asset.twin[v] * 3
            for (k in 0..2) {
                positions[v * 3 + k] = positions[from + k]
                normals[v * 3 + k] = normals[from + k]
            }
        }
    }

    private fun follow(positions: FloatArray, normals: FloatArray) {
        val p = asset.bindPositions
        val n = asset.bindNormals
        val m = matrices
        for (v in own) {
            var px = 0f
            var py = 0f
            var pz = 0f
            var nx = 0f
            var ny = 0f
            var nz = 0f
            val i = v * 3
            val x = p[i]
            val y = p[i + 1]
            val z = p[i + 2]
            val ix = n[i]
            val iy = n[i + 1]
            val iz = n[i + 2]
            for (j in v * 4 until v * 4 + 4) {
                val w = asset.weights[j]
                if (w == 0f) continue
                val o = asset.joints[j] * 16
                px += w * (m[o] * x + m[o + 4] * y + m[o + 8] * z + m[o + 12])
                py += w * (m[o + 1] * x + m[o + 5] * y + m[o + 9] * z + m[o + 13])
                pz += w * (m[o + 2] * x + m[o + 6] * y + m[o + 10] * z + m[o + 14])
                nx += w * (m[o] * ix + m[o + 4] * iy + m[o + 8] * iz)
                ny += w * (m[o + 1] * ix + m[o + 5] * iy + m[o + 9] * iz)
                nz += w * (m[o + 2] * ix + m[o + 6] * iy + m[o + 10] * iz)
            }
            positions[i] = px
            positions[i + 1] = py
            positions[i + 2] = pz
            val inv = 1f / max(1e-6f, sqrt(nx * nx + ny * ny + nz * nz))
            normals[i] = nx * inv
            normals[i + 1] = ny * inv
            normals[i + 2] = nz * inv
        }
    }

    /** Relaxes [positions] over the mesh into [smooth], and works out which way the relaxed surface faces. */
    private fun relaxed(positions: FloatArray) {
        for (v in own) for (k in v * 3 until v * 3 + 3) {
            smooth[k] = positions[k]
            next[k] = positions[k]
        }
        repeat(ROUNDS) {
            val s = smooth
            val out = next
            for (i in soft.indices) {
                val from = firstOf[i]
                val to = firstOf[i + 1]
                var x = 0f
                var y = 0f
                var z = 0f
                for (k in from until to) {
                    val n = neighbours[k] * 3
                    x += s[n]
                    y += s[n + 1]
                    z += s[n + 2]
                }
                val v = soft[i] * 3
                val r = asset.relax[soft[i]] * STEP
                val share = r / (to - from)
                out[v] = s[v] * (1f - r) + x * share
                out[v + 1] = s[v + 1] * (1f - r) + y * share
                out[v + 2] = s[v + 2] * (1f - r) + z * share
            }
            smooth = out
            next = s
        }
        val s = smooth
        facing.fill(0f)
        for (t in triangles.indices step 3) {
            val a = triangles[t] * 3
            val b = triangles[t + 1] * 3
            val c = triangles[t + 2] * 3
            val ux = s[b] - s[a]
            val uy = s[b + 1] - s[a + 1]
            val uz = s[b + 2] - s[a + 2]
            val wx = s[c] - s[a]
            val wy = s[c + 1] - s[a + 1]
            val wz = s[c + 2] - s[a + 2]
            val nx = uy * wz - uz * wy
            val ny = uz * wx - ux * wz
            val nz = ux * wy - uy * wx
            facing[a] += nx
            facing[a + 1] += ny
            facing[a + 2] += nz
            facing[b] += nx
            facing[b + 1] += ny
            facing[b + 2] += nz
            facing[c] += nx
            facing[c + 1] += ny
            facing[c + 2] += nz
        }
    }

    /** The relaxed surface's own axes at the [i]-th relaxing vertex, into [frame]: toward its first neighbour, across, and out. */
    private fun frameAt(i: Int) {
        val v = soft[i] * 3
        var nx = facing[v]
        var ny = facing[v + 1]
        var nz = facing[v + 2]
        val n = 1f / max(1e-12f, sqrt(nx * nx + ny * ny + nz * nz))
        nx *= n
        ny *= n
        nz *= n
        val to = neighbours[firstOf[i]] * 3
        var tx = smooth[to] - smooth[v]
        var ty = smooth[to + 1] - smooth[v + 1]
        var tz = smooth[to + 2] - smooth[v + 2]
        val along = tx * nx + ty * ny + tz * nz
        tx -= nx * along
        ty -= ny * along
        tz -= nz * along
        val t = 1f / max(1e-12f, sqrt(tx * tx + ty * ty + tz * tz))
        tx *= t
        ty *= t
        tz *= t
        frame[0] = tx
        frame[1] = ty
        frame[2] = tz
        frame[3] = ny * tz - nz * ty
        frame[4] = nz * tx - nx * tz
        frame[5] = nx * ty - ny * tx
        frame[6] = nx
        frame[7] = ny
        frame[8] = nz
    }

    private companion object {
        /** Rounds of relaxing, and how far each moves a vertex toward the middle of its neighbours. */
        const val ROUNDS = 10
        const val STEP = 0.5f

        /** Where the caller's own arrays go in [floats]. */
        const val POSITIONS = 7
        const val NORMALS = 8
    }
}

/** [FigureSkin]'s work in native code, figure_skin.c. */
internal object FastSkin {
    /** Whether the native code is there to be used. */
    @Volatile
    var on = false
        private set

    /** Throws [UnsatisfiedLinkError] when the native code cannot be loaded; the skin is then bent in Kotlin. */
    fun start(load: () -> Unit = { System.loadLibrary("figure_skin") }) {
        load()
        on = true
    }

    /** Back to Kotlin. */
    fun stop() {
        on = false
    }

    /** False when the arrays could not be reached and nothing was done. */
    external fun bend(floats: Array<FloatArray>, ints: Array<IntArray>, vertices: Int, rounds: Int, step: Float): Boolean
}
