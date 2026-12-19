package com.activetrainer.game.figure

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A 3D vector in the figure's model space: x to the screen's right, y up, z toward the viewer. */
internal data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length: Float get() = sqrt(dot(this))
    fun normalized(): Vec3 {
        val l = length
        return if (l < 1e-8f) this else this * (1f / l)
    }

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
    }
}

/** A unit rotation quaternion (x, y, z, w), the glTF component order. */
internal data class Quat(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun times(o: Quat) = Quat(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z,
    )

    fun conjugate() = Quat(-x, -y, -z, w)

    fun normalized(): Quat {
        val l = sqrt(x * x + y * y + z * z + w * w)
        return if (l < 1e-8f) IDENTITY else Quat(x / l, y / l, z / l, w / l)
    }

    fun rotate(v: Vec3): Vec3 {
        // v' = v + 2w(q × v) + 2 q × (q × v)
        val q = Vec3(x, y, z)
        val t = q.cross(v) * 2f
        return v + t * w + q.cross(t)
    }

    fun dot(o: Quat) = x * o.x + y * o.y + z * o.z + w * o.w

    /** This rotation scaled to [t] of its angle (t = 1/3 gives a third of the turn). */
    fun fraction(t: Float): Quat = slerp(IDENTITY, this, t)

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        /** The shortest rotation that turns direction [from] onto direction [to]. */
        fun fromTo(from: Vec3, to: Vec3): Quat {
            val a = from.normalized()
            val b = to.normalized()
            val d = a.dot(b)
            if (d > 0.999999f) return IDENTITY
            if (d < -0.999999f) {
                // Opposite directions: turn half way round any axis perpendicular to [a].
                var axis = Vec3(1f, 0f, 0f).cross(a)
                if (axis.length < 1e-4f) axis = Vec3(0f, 1f, 0f).cross(a)
                axis = axis.normalized()
                return Quat(axis.x, axis.y, axis.z, 0f)
            }
            val c = a.cross(b)
            return Quat(c.x, c.y, c.z, 1f + d).normalized()
        }

        fun slerp(a: Quat, bIn: Quat, t: Float): Quat {
            var b = bIn
            var d = a.dot(b)
            if (d < 0f) {
                b = Quat(-b.x, -b.y, -b.z, -b.w)
                d = -d
            }
            if (d > 0.9995f) {
                return Quat(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t, a.w + (b.w - a.w) * t).normalized()
            }
            val theta = acos(d.coerceIn(-1f, 1f))
            val s = sin(theta)
            val wa = sin((1f - t) * theta) / s
            val wb = sin(t * theta) / s
            return Quat(a.x * wa + b.x * wb, a.y * wa + b.y * wb, a.z * wa + b.z * wb, a.w * wa + b.w * wb)
        }

        fun axisAngle(axis: Vec3, radians: Float): Quat {
            val n = axis.normalized()
            val s = sin(radians / 2f)
            return Quat(n.x * s, n.y * s, n.z * s, cos(radians / 2f))
        }
    }
}

/** Column-major 4×4 matrices stored in a FloatArray at an offset, as glTF stores them. */
internal object Mat4 {
    fun compose(out: FloatArray, o: Int, t: Vec3, r: Quat, s: Vec3) {
        val xx = r.x * r.x
        val yy = r.y * r.y
        val zz = r.z * r.z
        val xy = r.x * r.y
        val xz = r.x * r.z
        val yz = r.y * r.z
        val wx = r.w * r.x
        val wy = r.w * r.y
        val wz = r.w * r.z
        out[o + 0] = (1f - 2f * (yy + zz)) * s.x
        out[o + 1] = (2f * (xy + wz)) * s.x
        out[o + 2] = (2f * (xz - wy)) * s.x
        out[o + 3] = 0f
        out[o + 4] = (2f * (xy - wz)) * s.y
        out[o + 5] = (1f - 2f * (xx + zz)) * s.y
        out[o + 6] = (2f * (yz + wx)) * s.y
        out[o + 7] = 0f
        out[o + 8] = (2f * (xz + wy)) * s.z
        out[o + 9] = (2f * (yz - wx)) * s.z
        out[o + 10] = (1f - 2f * (xx + yy)) * s.z
        out[o + 11] = 0f
        out[o + 12] = t.x
        out[o + 13] = t.y
        out[o + 14] = t.z
        out[o + 15] = 1f
    }

    /** out = a × b. [out] must not overlap [a] or [b]. */
    fun multiply(out: FloatArray, oo: Int, a: FloatArray, ao: Int, b: FloatArray, bo: Int) {
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) sum += a[ao + k * 4 + row] * b[bo + col * 4 + k]
                out[oo + col * 4 + row] = sum
            }
        }
    }

    fun translation(m: FloatArray, o: Int) = Vec3(m[o + 12], m[o + 13], m[o + 14])
}
