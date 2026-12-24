package com.mapcreator.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Vector inmutable de 3 componentes. Unidad del editor: 1.0 = 1 metro. Eje Y hacia arriba. */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun times(o: Vec3) = Vec3(x * o.x, y * o.y, z * o.z)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(dot(this))
    fun normalized(): Vec3 { val l = length(); return if (l < 1e-8f) Vec3(0f, 1f, 0f) else this * (1f / l) }
    operator fun get(axis: Int) = when (axis) { 0 -> x; 1 -> y; else -> z }
    fun with(axis: Int, v: Float) = when (axis) { 0 -> copy(x = v); 1 -> copy(y = v); else -> copy(z = v) }
    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val ONE = Vec3(1f, 1f, 1f)
        fun min(a: Vec3, b: Vec3) = Vec3(minOf(a.x, b.x), minOf(a.y, b.y), minOf(a.z, b.z))
        fun max(a: Vec3, b: Vec3) = Vec3(maxOf(a.x, b.x), maxOf(a.y, b.y), maxOf(a.z, b.z))
    }
}

/** Caja alineada a los ejes. */
data class Aabb(val min: Vec3, val max: Vec3) {
    val center get() = (min + max) * 0.5f
    val size get() = max - min
    fun union(o: Aabb) = Aabb(Vec3.min(min, o.min), Vec3.max(max, o.max))
    companion object {
        fun of(points: Iterable<Vec3>): Aabb? {
            var lo: Vec3? = null
            var hi: Vec3? = null
            for (p in points) { lo = lo?.let { Vec3.min(it, p) } ?: p; hi = hi?.let { Vec3.max(it, p) } ?: p }
            return if (lo == null || hi == null) null else Aabb(lo, hi)
        }
    }
}

/** Matrices 4x4 en orden por columnas (igual que OpenGL). */
object Mat4 {
    fun identity() = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }

    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (c in 0..3) for (row in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[k * 4 + row] * b[c * 4 + k]
            r[c * 4 + row] = s
        }
        return r
    }

    fun point(m: FloatArray, p: Vec3) = Vec3(
        m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12],
        m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13],
        m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14])

    fun dir(m: FloatArray, p: Vec3) = Vec3(
        m[0] * p.x + m[4] * p.y + m[8] * p.z,
        m[1] * p.x + m[5] * p.y + m[9] * p.z,
        m[2] * p.x + m[6] * p.y + m[10] * p.z)

    /** Coordenada W de recorte del punto. */
    fun w(m: FloatArray, p: Vec3) = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15]

    /** Traslación * rotación (Y * X * Z, en grados) * escala. */
    fun trs(t: Vec3, rotDeg: Vec3, s: Vec3): FloatArray {
        val d = (Math.PI / 180.0).toFloat()
        val cx = cos(rotDeg.x * d); val sx = sin(rotDeg.x * d)
        val cy = cos(rotDeg.y * d); val sy = sin(rotDeg.y * d)
        val cz = cos(rotDeg.z * d); val sz = sin(rotDeg.z * d)
        val m = FloatArray(16)
        m[0] = (cy * cz + sy * sx * sz) * s.x; m[1] = (cx * sz) * s.x; m[2] = (-sy * cz + cy * sx * sz) * s.x
        m[4] = (-cy * sz + sy * sx * cz) * s.y; m[5] = (cx * cz) * s.y; m[6] = (sy * sz + cy * sx * cz) * s.y
        m[8] = (sy * cx) * s.z; m[9] = (-sx) * s.z; m[10] = (cy * cx) * s.z
        m[12] = t.x; m[13] = t.y; m[14] = t.z; m[15] = 1f
        return m
    }

    fun determinant3(m: FloatArray) =
        m[0] * (m[5] * m[10] - m[6] * m[9]) - m[4] * (m[1] * m[10] - m[2] * m[9]) + m[8] * (m[1] * m[6] - m[2] * m[5])

    fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(fovYDeg * Math.PI.toFloat() / 360f)
        val m = FloatArray(16)
        m[0] = f / aspect; m[5] = f; m[10] = (far + near) / (near - far); m[11] = -1f; m[14] = 2f * far * near / (near - far)
        return m
    }

    fun ortho(halfW: Float, halfH: Float, near: Float, far: Float): FloatArray {
        val m = identity()
        m[0] = 1f / halfW; m[5] = 1f / halfH; m[10] = -2f / (far - near); m[14] = -(far + near) / (far - near)
        return m
    }

    fun lookAt(eye: Vec3, target: Vec3, up: Vec3): FloatArray {
        val f = (target - eye).normalized()
        val s = f.cross(up).normalized()
        val u = s.cross(f)
        val m = identity()
        m[0] = s.x; m[4] = s.y; m[8] = s.z
        m[1] = u.x; m[5] = u.y; m[9] = u.z
        m[2] = -f.x; m[6] = -f.y; m[10] = -f.z
        m[12] = -s.dot(eye); m[13] = -u.dot(eye); m[14] = f.dot(eye)
        return m
    }

    /** Inversa general; devuelve null si la matriz es singular (por ejemplo, escala 0). */
    fun invert(m: FloatArray): FloatArray? {
        val a = Array(4) { r -> DoubleArray(8) { c -> if (c < 4) m[c * 4 + r].toDouble() else if (c - 4 == r) 1.0 else 0.0 } }
        for (c in 0..3) {
            var p = c
            for (r in c + 1..3) if (Math.abs(a[r][c]) > Math.abs(a[p][c])) p = r
            if (Math.abs(a[p][c]) < 1e-12) return null
            val t = a[c]; a[c] = a[p]; a[p] = t
            val d = a[c][c]
            for (k in 0..7) a[c][k] /= d
            for (r in 0..3) if (r != c) { val f = a[r][c]; if (f != 0.0) for (k in 0..7) a[r][k] -= f * a[c][k] }
        }
        return FloatArray(16) { i -> a[i % 4][4 + i / 4].toFloat() }
    }
}
