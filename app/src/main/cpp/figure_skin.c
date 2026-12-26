#include <jni.h>
#include <math.h>

// FigureSkin.kt says what this works out and why, and holds the same steps in Kotlin; FigureSkinTest compares the two.

// Laid over the caller's float arrays, which start on 4 bytes, not 16.
typedef float v4 __attribute__((vector_size(16), aligned(4), may_alias));

enum { MATRICES, BIND_POSITIONS, BIND_NORMALS, WEIGHTS, RELAX, RELIEF, RELIEF_NORMAL, POSITIONS, NORMALS, SMOOTH, NEXT, FACING, FLOATS };
enum { JOINTS, TWIN, OWN, COPIES, SOFT, FIRST_OF, NEIGHBOURS, TRIANGLES, INTS };

static inline v4 load(const float *p) {
    v4 v;
    __builtin_memcpy(&v, p, 16);
    return v;
}

static inline void store3(float *p, v4 v) {
    p[0] = v[0];
    p[1] = v[1];
    p[2] = v[2];
}

static inline float dot3(v4 a, v4 b) {
    v4 m = a * b;
    return m[0] + m[1] + m[2];
}

static inline v4 cross3(v4 a, v4 b) {
    return __builtin_shufflevector(a, a, 1, 2, 0, 3) * __builtin_shufflevector(b, b, 2, 0, 1, 3) -
           __builtin_shufflevector(a, a, 2, 0, 1, 3) * __builtin_shufflevector(b, b, 1, 2, 0, 3);
}

static inline v4 unit3(v4 a, float least) {
    float length = sqrtf(dot3(a, a));
    return a * (1.0f / (length > least ? length : least));
}

static void follow(float *const *f, const int *const *n, int own) {
    for (int i = 0; i < own; i++) {
        int v = n[OWN][i];
        const float *p = f[BIND_POSITIONS] + v * 3, *q = f[BIND_NORMALS] + v * 3;
        v4 m0 = {0}, m1 = {0}, m2 = {0}, m3 = {0};
        for (int j = v * 4; j < v * 4 + 4; j++) {
            float w = f[WEIGHTS][j];
            if (w == 0.0f) continue;
            const float *m = f[MATRICES] + n[JOINTS][j] * 16;
            m0 += load(m) * w;
            m1 += load(m + 4) * w;
            m2 += load(m + 8) * w;
            m3 += load(m + 12) * w;
        }
        store3(f[POSITIONS] + v * 3, m0 * p[0] + m1 * p[1] + m2 * p[2] + m3);
        store3(f[NORMALS] + v * 3, unit3(m0 * q[0] + m1 * q[1] + m2 * q[2], 1e-6f));
    }
}

// Leaves the relaxed surface in the array it returns, four floats a vertex, and the way it faces in FACING.
static const v4 *relaxed(float *const *f, const int *const *n, const int *count, int vertices, int rounds, float step) {
    v4 *s = (v4 *) f[SMOOTH], *out = (v4 *) f[NEXT], *facing = (v4 *) f[FACING];
    const float *p = f[POSITIONS];
    for (int i = 0; i < count[OWN]; i++) {
        int v = n[OWN][i];
        v4 at = {p[v * 3], p[v * 3 + 1], p[v * 3 + 2], 0.0f};
        s[v] = at;
        out[v] = at;
    }
    for (int round = 0; round < rounds; round++) {
        for (int i = 0; i < count[SOFT]; i++) {
            int v = n[SOFT][i], from = n[FIRST_OF][i], to = n[FIRST_OF][i + 1];
            v4 sum = {0};
            for (int k = from; k < to; k++) sum += s[n[NEIGHBOURS][k]];
            float r = f[RELAX][v] * step;
            out[v] = s[v] * (1.0f - r) + sum * (r / (float) (to - from));
        }
        v4 *swap = s;
        s = out;
        out = swap;
    }
    __builtin_memset(facing, 0, (size_t) vertices * 16);
    for (int t = 0; t < count[TRIANGLES]; t += 3) {
        int a = n[TRIANGLES][t], b = n[TRIANGLES][t + 1], c = n[TRIANGLES][t + 2];
        v4 way = cross3(s[b] - s[a], s[c] - s[a]);
        facing[a] += way;
        facing[b] += way;
        facing[c] += way;
    }
    return s;
}

static void bend(float *const *f, const int *const *n, const int *count, int vertices, int rounds, float step) {
    follow(f, n, count[OWN]);
    if (rounds > 0) {
        const v4 *s = relaxed(f, n, count, vertices, rounds, step), *facing = (const v4 *) f[FACING];
        for (int i = 0; i < count[SOFT]; i++) {
            int v = n[SOFT][i];
            v4 out = unit3(facing[v], 1e-12f);
            v4 to = s[n[NEIGHBOURS][n[FIRST_OF][i]]] - s[v];
            v4 along = unit3(to - out * dot3(to, out), 1e-12f);
            v4 across = cross3(out, along);
            const float *r = f[RELIEF] + i * 3, *q = f[RELIEF_NORMAL] + i * 3;
            store3(f[POSITIONS] + v * 3, s[v] + along * r[0] + across * r[1] + out * r[2]);
            store3(f[NORMALS] + v * 3, along * q[0] + across * q[1] + out * q[2]);
        }
    }
    for (int i = 0; i < count[COPIES]; i++) {
        int v = n[COPIES][i] * 3, from = n[TWIN][n[COPIES][i]] * 3;
        for (int k = 0; k < 3; k++) {
            f[POSITIONS][v + k] = f[POSITIONS][from + k];
            f[NORMALS][v + k] = f[NORMALS][from + k];
        }
    }
}

// The arrays come in the order of the enums above; rounds is 0 when the skin is not to be relaxed.
JNIEXPORT jboolean JNICALL
Java_com_activetrainer_game_figure_FastSkin_bend(JNIEnv *env, jobject self, jobjectArray floats, jobjectArray ints,
                                                 jint vertices, jint rounds, jfloat step) {
    jfloatArray fa[FLOATS];
    jintArray na[INTS];
    float *f[FLOATS] = {0};
    int *n[INTS] = {0};
    int count[INTS];
    for (int i = 0; i < FLOATS; i++) fa[i] = (*env)->GetObjectArrayElement(env, floats, i);
    for (int i = 0; i < INTS; i++) {
        na[i] = (*env)->GetObjectArrayElement(env, ints, i);
        count[i] = (*env)->GetArrayLength(env, na[i]);
    }
    // No allocation, blocking or other JNI calls while the arrays are pinned.
    int ready = 1;
    for (int i = 0; i < FLOATS && ready; i++) ready = (f[i] = (*env)->GetPrimitiveArrayCritical(env, fa[i], NULL)) != NULL;
    for (int i = 0; i < INTS && ready; i++) ready = (n[i] = (*env)->GetPrimitiveArrayCritical(env, na[i], NULL)) != NULL;
    if (ready) bend(f, (const int *const *) n, count, vertices, rounds, step);
    for (int i = INTS - 1; i >= 0; i--) if (n[i]) (*env)->ReleasePrimitiveArrayCritical(env, na[i], n[i], JNI_ABORT);
    for (int i = FLOATS - 1; i >= 0; i--) {
        int written = i == POSITIONS || i == NORMALS;
        if (f[i]) (*env)->ReleasePrimitiveArrayCritical(env, fa[i], f[i], written ? 0 : JNI_ABORT);
    }
    return ready ? JNI_TRUE : JNI_FALSE;
}
