package com.mapcreator.objects

import com.mapcreator.core.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Construcción de primitivas. El origen queda en el centro de la base para apoyarlas sobre el suelo. */
object Primitives {
    const val MAIN = "principal"

    fun spec(k: PrimKind, gen: Gen): PrimSpec {
        val seg = when (k) { PrimKind.COLUMN -> if (gen == Gen.PS1) 6 else 14; PrimKind.TERRAIN -> if (gen == Gen.PS1) 10 else 24; PrimKind.STAIRS -> if (gen == Gen.PS1) 6 else 10; else -> k.seg }
        return PrimSpec(k, k.w, k.h, k.d, seg, k.extra)
    }

    fun build(s0: PrimSpec): Mesh {
        val s = s0.copy(w = s0.w.coerceIn(.02f, 1000f), h = s0.h.coerceIn(0f, 500f), d = s0.d.coerceIn(.02f, 1000f), seg = s0.seg.coerceIn(1, 64))
        val b = MeshBuilder(); val x = s.w / 2; val z = s.d / 2; val h = maxOf(s.h, .01f)
        when (s.kind) {
            PrimKind.PLANE -> { val n = s.seg
                for (i in 0 until n) for (j in 0 until n) { val x0 = -x + s.w * i / n; val x1 = -x + s.w * (i + 1) / n; val z0 = -z + s.d * j / n; val z1 = -z + s.d * (j + 1) / n
                    b.quad(MAIN, Vec3(x0, 0f, z1), Vec3(x1, 0f, z1), Vec3(x1, 0f, z0), Vec3(x0, 0f, z0), x1 - x0, z1 - z0, x0 + x, z0 + z) } }
            PrimKind.CUBE -> b.box(MAIN, Vec3(-x, 0f, -z), Vec3(x, h, z), fit = true)
            PrimKind.WALL, PrimKind.FLOOR, PrimKind.CEILING -> b.box(MAIN, Vec3(-x, 0f, -z), Vec3(x, h, z))
            PrimKind.STAIRS -> { val n = s.seg.coerceAtLeast(2)
                for (i in 0 until n) { val y0 = h * i / n; val y1 = h * (i + 1) / n; val z0 = z - s.d * i / n; val z1 = z - s.d * (i + 1) / n
                    b.quad(MAIN, Vec3(-x, y0, z0), Vec3(x, y0, z0), Vec3(x, y1, z0), Vec3(-x, y1, z0), s.w, y1 - y0)
                    b.quad(MAIN, Vec3(-x, y1, z0), Vec3(x, y1, z0), Vec3(x, y1, z1), Vec3(-x, y1, z1), s.w, z0 - z1)
                    b.quad(MAIN, Vec3(x, 0f, z0), Vec3(x, 0f, z1), Vec3(x, y1, z1), Vec3(x, y1, z0), z0 - z1, y1)
                    b.quad(MAIN, Vec3(-x, 0f, z1), Vec3(-x, 0f, z0), Vec3(-x, y1, z0), Vec3(-x, y1, z1), z0 - z1, y1) }
                b.quad(MAIN, Vec3(x, 0f, -z), Vec3(-x, 0f, -z), Vec3(-x, h, -z), Vec3(x, h, -z), s.w, h) }
            PrimKind.PLATFORM -> { val e = s.extra.coerceIn(0f, minOf(x, z) * .8f)
                if (e <= 0f || h <= e) b.box(MAIN, Vec3(-x, 0f, -z), Vec3(x, h, z))
                else { b.box(MAIN, Vec3(-x + e, 0f, -z + e), Vec3(x - e, h - e, z - e), skip = "T"); b.box(MAIN, Vec3(-x, h - e, -z), Vec3(x, h, z)) } }
            PrimKind.RAMP -> { val l = kotlin.math.sqrt(s.d * s.d + h * h)
                b.quad(MAIN, Vec3(-x, 0f, z), Vec3(x, 0f, z), Vec3(x, h, -z), Vec3(-x, h, -z), s.w, l)
                b.quad(MAIN, Vec3(x, 0f, -z), Vec3(-x, 0f, -z), Vec3(-x, h, -z), Vec3(x, h, -z), s.w, h)
                b.quad(MAIN, Vec3(-x, 0f, -z), Vec3(x, 0f, -z), Vec3(x, 0f, z), Vec3(-x, 0f, z), s.w, s.d)
                b.tri(MAIN, Vec3(x, 0f, z), Vec3(x, 0f, -z), Vec3(x, h, -z), 0f, h, s.d, h, s.d, 0f)
                b.tri(MAIN, Vec3(-x, 0f, -z), Vec3(-x, 0f, z), Vec3(-x, h, -z), 0f, h, s.d, h, 0f, 0f) }
            PrimKind.COLUMN -> { val r = x; val k = s.extra.coerceIn(0f, h * .3f)
                b.m = Mat4.trs(Vec3.ZERO, Vec3.ZERO, Vec3(1f, 1f, s.d / s.w))
                if (k > 0f) { val q = r * .8f; b.box(MAIN, Vec3(-r, 0f, -r), Vec3(r, k, r)); b.cylinder(MAIN, 0f, k, 0f, q, q, h - 2 * k, s.seg, cap = null, uRep = 2f); b.box(MAIN, Vec3(-r, h - k, -r), Vec3(r, h, r)) }
                else b.cylinder(MAIN, 0f, 0f, 0f, r, r, h, s.seg, uRep = 2f)
                b.m = null }
            PrimKind.BUILDING -> building(b, s)
            PrimKind.TERRAIN -> return terrain(s)
            PrimKind.ROAD -> road(b, s)
        }
        return MeshOps.compact(b.build())
    }

    private fun building(b: MeshBuilder, s: PrimSpec) {
        val x = s.w / 2; val z = s.d / 2; val h = maxOf(s.h, 2f); val floors = s.seg.coerceIn(1, 20); val fh = h / floors; val pr = .35f
        b.box(MAIN, Vec3(-x, 0f, -z), Vec3(x, h, z), skip = "TB")
        // Pretil y azotea
        b.quad("techo", Vec3(-x + .2f, h - pr, z - .2f), Vec3(x - .2f, h - pr, z - .2f), Vec3(x - .2f, h - pr, -z + .2f), Vec3(-x + .2f, h - pr, -z + .2f), s.w, s.d)
        val o = listOf(Vec3(-x, h, z), Vec3(x, h, z), Vec3(x, h, -z), Vec3(-x, h, -z)); val i = listOf(Vec3(-x + .2f, h, z - .2f), Vec3(x - .2f, h, z - .2f), Vec3(x - .2f, h, -z + .2f), Vec3(-x + .2f, h, -z + .2f))
        for (k in 0..3) { val n = (k + 1) % 4; val l = (o[n] - o[k]).length(); b.quad("techo", o[k], o[n], i[n], i[k], l, .2f); val dn = Vec3(0f, pr, 0f); b.quad(MAIN, i[k], i[n], i[n] - dn, i[k] - dn, l, pr) }
        // Ventanas y puerta: paneles apenas separados de la fachada
        val e = .03f
        for (side in 0..3) {
            val len = if (side % 2 == 0) s.w else s.d; val n = floor(len / 2.4f).toInt().coerceAtLeast(1)
            for (f in 0 until floors) for (c in 0 until n) {
                val u = -len / 2 + len * (c + .5f) / n; val door = side == 0 && f == 0 && c == n / 2
                val hw = if (door) .55f else minOf(.6f, len / n * .35f); val y0 = f * fh + if (door) 0f else fh * .35f; val y1 = f * fh + if (door) minOf(2.1f, fh * .9f) else fh * .8f
                fun q(a: Float, y: Float) = when (side) { 0 -> Vec3(a, y, z + e); 1 -> Vec3(x + e, y, -a); 2 -> Vec3(-a, y, -z - e); else -> Vec3(-x - e, y, a) }
                b.quad(if (door) "puerta" else "ventana", q(u - hw, y0), q(u + hw, y0), q(u + hw, y1), q(u - hw, y1))
            }
        }
    }

    private fun hash(x: Int, y: Int, s: Int): Float { var h = x * 374761393 + y * 668265263 + s * 1274126177; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xFFFF) / 65535f }
    private fun noise(x: Float, y: Float, s: Int): Float { val xi = floor(x).toInt(); val yi = floor(y).toInt(); val a = x - xi; val b = y - yi; val u = a * a * (3 - 2 * a); val v = b * b * (3 - 2 * b)
        return (hash(xi, yi, s) * (1 - u) + hash(xi + 1, yi, s) * u) * (1 - v) + (hash(xi, yi + 1, s) * (1 - u) + hash(xi + 1, yi + 1, s) * u) * v }

    private fun terrain(s: PrimSpec): Mesh {
        val n = s.seg.coerceAtLeast(2); val seed = s.extra.toInt(); val b = MeshBuilder()
        fun y(i: Int, j: Int): Float { val u = i * 5f / n; val v = j * 5f / n; return (noise(u, v, seed) * .7f + noise(u * 2.3f, v * 2.3f, seed + 3) * .3f) * s.h }
        for (j in 0..n) for (i in 0..n) b.v(Vec3(-s.w / 2 + s.w * i / n, y(i, j), -s.d / 2 + s.d * j / n), Vec3(0f, 1f, 0f), s.w * i / n, s.d * j / n)
        for (j in 0 until n) for (i in 0 until n) { val a = j * (n + 1) + i; val c = a + n + 1
            if ((i + j) % 2 == 0) { b.idx(MAIN, a, c, c + 1); b.idx(MAIN, a, c + 1, a + 1) } else { b.idx(MAIN, a, c, a + 1); b.idx(MAIN, a + 1, c, c + 1) } }
        return MeshOps.recomputeNormals(b.build(), 60f)
    }

    private fun road(b: MeshBuilder, s: PrimSpec) {
        val ang = Math.toRadians(s.extra.toDouble().coerceIn(-180.0, 180.0)); val n = if (abs(ang) < .01) 1 else s.seg.coerceAtLeast(2); val h = maxOf(s.h, .01f)
        fun at(t: Float, side: Float, y: Float): Vec3 {
            if (abs(ang) < .01) return Vec3(side, y, s.d / 2 - s.d * t)
            val r = s.d / ang; val a = ang * t; return Vec3((r - (r - side) * cos(a)).toFloat(), y, (-(r - side) * sin(a) + s.d / 2).toFloat())
        }
        val w = s.w / 2; val c = minOf(.25f, w * .2f)
        for (i in 0 until n) { val t0 = i.toFloat() / n; val t1 = (i + 1f) / n; val l = s.d / n; val v0 = s.d - l * (i + 1)
            b.quad(MAIN, at(t0, -w + c, h), at(t0, w - c, h), at(t1, w - c, h), at(t1, -w + c, h), 1f, l / s.w, 0f, v0 / s.w)
            for (g in intArrayOf(-1, 1)) { val a = if (g < 0) -w else w - c; val e = a + c; val y = h + .1f
                b.quad("borde", at(t0, a, y), at(t0, e, y), at(t1, e, y), at(t1, a, y), c, l)
                b.quad("borde", at(t1, a, 0f), at(t0, a, 0f), at(t0, a, y), at(t1, a, y), l, y)
                b.quad("borde", at(t0, e, 0f), at(t1, e, 0f), at(t1, e, y), at(t0, e, y), l, y) } }
    }
}
