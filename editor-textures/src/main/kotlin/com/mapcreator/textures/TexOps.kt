package com.mapcreator.textures

import com.mapcreator.core.*
import kotlin.math.max
import kotlin.math.min

/** Operaciones reales sobre píxeles. Todas devuelven una imagen nueva. */
object TexOps {
    fun nearest(i: Image, w: Int, h: Int) = Image(w, h, IntArray(w * h) { i[(it % w) * i.w / w, (it / w) * i.h / h] })

    /** Promedio por área al reducir, interpolación bilineal al ampliar. Pondera por alfa para no ensuciar bordes. */
    fun smooth(i: Image, w: Int, h: Int): Image {
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var a = 0.0; var r = 0.0; var g = 0.0; var b = 0.0; var s = 0.0
            fun add(p: Int, k: Double) { val al = p.ca * k; a += al; r += p.cr * al; g += p.cg * al; b += p.cb * al; s += k }
            val sx = i.w.toDouble() / w; val sy = i.h.toDouble() / h
            val xs = span(x, sx, i.w); val ys = span(y, sy, i.h)
            for ((yy, ky) in ys) for ((xx, kx) in xs) add(i[xx, yy], kx * ky)
            out[y * w + x] = if (a <= 0) 0 else argb(Math.round(a / s).toInt(), Math.round(r / a).toInt(), Math.round(g / a).toInt(), Math.round(b / a).toInt())
        }
        return Image(w, h, out)
    }
    private fun span(x: Int, s: Double, n: Int): List<Pair<Int, Double>> {
        if (s >= 1) { val a = x * s; val b = (x + 1) * s; return (a.toInt()..min(n - 1, Math.ceil(b).toInt() - 1)).map { it to (min(b, it + 1.0) - max(a, it.toDouble())) }.filter { it.second > 1e-9 } }
        val c = (x + .5) * s - .5; val f = Math.floor(c); val t = c - f
        return listOf(f.toInt().coerceIn(0, n - 1) to 1 - t, (f.toInt() + 1).coerceIn(0, n - 1) to t)
    }

    /** Escala al doble con el algoritmo Scale2x: conserva los bordes nítidos del pixel art. */
    fun scale2x(i: Image): Image {
        val out = IntArray(i.w * i.h * 4); val w = i.w * 2
        for (y in 0 until i.h) for (x in 0 until i.w) {
            val e = i[x, y]; val b = i.wrap(x, y - 1); val d = i.wrap(x - 1, y); val f = i.wrap(x + 1, y); val h = i.wrap(x, y + 1)
            var e0 = e; var e1 = e; var e2 = e; var e3 = e
            if (b != h && d != f) { if (d == b) e0 = d; if (b == f) e1 = f; if (d == h) e2 = d; if (h == f) e3 = f }
            val o = y * 2 * w + x * 2; out[o] = e0; out[o + 1] = e1; out[o + w] = e2; out[o + w + 1] = e3
        }
        return Image(w, i.h * 2, out)
    }

    fun rotate90(i: Image) = Image(i.h, i.w, IntArray(i.w * i.h) { val x = it % i.h; val y = it / i.h; i[y, i.h - 1 - x] })
    fun flipH(i: Image) = Image(i.w, i.h, IntArray(i.px.size) { i[i.w - 1 - it % i.w, it / i.w] })
    fun flipV(i: Image) = Image(i.w, i.h, IntArray(i.px.size) { i[it % i.w, i.h - 1 - it / i.w] })
    /** Desplaza media imagen: deja las costuras a la vista para corregirlas. */
    fun offsetHalf(i: Image) = Image(i.w, i.h, IntArray(i.px.size) { i.wrap(it % i.w + i.w / 2, it / i.w + i.h / 2) })
    fun map(i: Image, f: (Int) -> Int) = Image(i.w, i.h, IntArray(i.px.size) { f(i.px[it]) })
    /** brightness -100..100, contrast -100..100, saturation -100..100 */
    fun adjust(i: Image, brightness: Int, contrast: Int, saturation: Int): Image {
        val c = (100 + contrast) / 100f; val s = (100 + saturation) / 100f
        return map(i) { p -> val l = p.cr * .3f + p.cg * .59f + p.cb * .11f
            fun ch(v: Int) = (((l + (v - l) * s) - 128) * c + 128 + brightness * 2.55f).toInt()
            argb(p.ca, ch(p.cr), ch(p.cg), ch(p.cb)) }
    }
    fun crop(i: Image, x: Int, y: Int, w: Int, h: Int) = Image(w, h, IntArray(w * h) { val sx = x + it % w; val sy = y + it / w; if (sx in 0 until i.w && sy in 0 until i.h) i[sx, sy] else 0 })

    private val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    /** Reduce a 5 bits por canal, como la memoria de video de PS1. El alfa queda en 0 o 255. */
    fun to15bit(i: Image, dither: Boolean) = Image(i.w, i.h, IntArray(i.px.size) { k ->
        val p = i.px[k]; if (p.ca < 128) 0 else { val d = if (dither) BAYER[(k / i.w % 4) * 4 + k % i.w % 4] / 2 else 0
            fun q(v: Int) = min(255, v + d).shr(3).let { (it shl 3) or (it shr 2) }
            rgb(q(p.cr), q(p.cg), q(p.cb)) } })

    class Indexed(val w: Int, val h: Int, val palette: IntArray, val idx: ByteArray) { fun image() = Image(w, h, IntArray(w * h) { palette[idx[it].toInt() and 255] }) }

    /** Paleta por corte de mediana. Si hay transparencia, reserva el índice 0. */
    fun indexed(i: Image, colors: Int, dither: Boolean = false): Indexed {
        val hist = HashMap<Int, Int>(); var tr = false
        for (p in i.px) if (p.ca < 128) tr = true else { val c = p or (255 shl 24); hist[c] = (hist[c] ?: 0) + 1 }
        val room = (colors - if (tr) 1 else 0).coerceAtLeast(1)
        var pal: List<Int>
        if (hist.size <= room) pal = hist.keys.sorted()
        else {
            class Box(val c: List<Int>) {
                fun rng(f: (Int) -> Int): Int { var a = 255; var b = 0; for (x in c) { val v = f(x); if (v < a) a = v; if (v > b) b = v }; return b - a }
                val r = rng { it.cr }; val g = rng { it.cg }; val b = rng { it.cb }
                val span = max(r * 2, max(g * 3, b)); val n = c.sumOf { hist[it]!!.toLong() }
                val score = if (c.size < 2) -1.0 else span * Math.sqrt(n.toDouble())
            }
            val boxes = arrayListOf(Box(hist.keys.toList()))
            while (boxes.size < room) {
                val b = boxes.maxByOrNull { it.score }!!; if (b.score < 0) break
                val key: (Int) -> Int = if (b.g * 3 >= b.r * 2 && b.g * 3 >= b.b) { c -> c.cg } else if (b.r * 2 >= b.b) { c -> c.cr } else { c -> c.cb }
                val s = b.c.sortedBy(key); var acc = 0L; var cut = 1
                for (k in 0 until s.size - 1) { acc += hist[s[k]]!!; if (acc * 2 >= b.n) { cut = k + 1; break }; cut = k + 1 }
                boxes.remove(b); boxes.add(Box(s.subList(0, cut))); boxes.add(Box(s.subList(cut, s.size)))
            }
            pal = boxes.map { b -> var r = 0L; var g = 0L; var bl = 0L; for (c in b.c) { val k = hist[c]!!; r += c.cr * k.toLong(); g += c.cg * k.toLong(); bl += c.cb * k.toLong() }; rgb((r / b.n).toInt(), (g / b.n).toInt(), (bl / b.n).toInt()) }.distinct()
        }
        val full = IntArray(colors); if (tr) full[0] = 0
        val off = if (tr) 1 else 0
        pal.forEachIndexed { k, c -> if (k + off < colors) full[k + off] = c }
        for (k in pal.size + off until colors) full[k] = rgb(0, 0, 0)
        val cache = HashMap<Int, Int>()
        fun near(c: Int) = cache.getOrPut(c) { var best = off; var bd = Int.MAX_VALUE; for (k in pal.indices) { val q = pal[k]; val dr = q.cr - c.cr; val dg = q.cg - c.cg; val db = q.cb - c.cb; val d = dr * dr * 2 + dg * dg * 4 + db * db; if (d < bd) { bd = d; best = k + off } }; best }
        val spread = if (dither) 256 / max(4, Math.cbrt(colors.toDouble()).toInt() * 4) else 0
        return Indexed(i.w, i.h, full, ByteArray(i.px.size) { k -> val p = i.px[k]
            if (p.ca < 128) 0 else { val d = if (dither) (BAYER[(k / i.w % 4) * 4 + k % i.w % 4] - 8) * spread / 16 else 0; near(rgb(p.cr + d, p.cg + d, p.cb + d)).toByte() } })
    }

    /** Adapta los colores a la profundidad pedida: 4 y 8 usan paleta; 16 usa 15 bits; 32 no cambia. */
    fun toBits(i: Image, bits: Int, ps1: Boolean, dither: Boolean): Image = when (bits) {
        4, 8 -> { val q = indexed(i, if (bits == 4) 16 else 256, dither); if (ps1) to15bit(q.image(), false) else q.image() }
        16 -> to15bit(i, dither)
        else -> i
    }

    fun pow2Floor(v: Int): Int { var p = 1; while (p * 2 <= v) p *= 2; return p }
    fun pow2Ceil(v: Int): Int { var p = 1; while (p < v) p *= 2; return p }
    fun isPow2(v: Int) = v > 0 && v and (v - 1) == 0

    /** Suaviza escalones de color de texturas de 15 bits al ampliarlas, sin cruzar bordes marcados. */
    fun deband(i: Image, threshold: Int = 20): Image = Image(i.w, i.h, IntArray(i.px.size) { k ->
        val x = k % i.w; val y = k / i.w; val c = i.px[k]
        if (c.ca < 128) c else { var r = 0; var g = 0; var b = 0; var n = 0
            for (dy in -1..1) for (dx in -1..1) { val q = i.wrap(x + dx, y + dy); if (q.ca >= 128 && Math.abs(q.cr - c.cr) <= threshold && Math.abs(q.cg - c.cg) <= threshold && Math.abs(q.cb - c.cb) <= threshold) { r += q.cr; g += q.cg; b += q.cb; n++ } }
            argb(c.ca, r / n, g / n, b / n) } })

    // ---- Pintura ----
    fun stroke(i: Image, x0: Int, y0: Int, x1: Int, y1: Int, size: Int, color: Int): Image {
        val px = i.px.copyOf(); val n = max(1, max(Math.abs(x1 - x0), Math.abs(y1 - y0)))
        for (s in 0..n) { val cx = x0 + (x1 - x0) * s / n; val cy = y0 + (y1 - y0) * s / n
            for (dy in 0 until size) for (dx in 0 until size) { val x = cx + dx - size / 2; val y = cy + dy - size / 2; if (x in 0 until i.w && y in 0 until i.h) px[y * i.w + x] = color } }
        return Image(i.w, i.h, px)
    }
    fun fill(i: Image, x: Int, y: Int, color: Int): Image {
        if (x !in 0 until i.w || y !in 0 until i.h) return i
        val from = i[x, y]; if (from == color) return i
        val px = i.px.copyOf(); val st = IntList(); st.add(y * i.w + x)
        while (st.size > 0) { val k = st.a[--st.size]; if (px[k] != from) continue; px[k] = color; val cx = k % i.w; val cy = k / i.w
            if (cx > 0) st.add(k - 1); if (cx < i.w - 1) st.add(k + 1); if (cy > 0) st.add(k - i.w); if (cy < i.h - 1) st.add(k + i.w) }
        return Image(i.w, i.h, px)
    }
}
