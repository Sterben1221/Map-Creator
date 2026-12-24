package com.mapcreator.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

/** Imagen ARGB de 8 bits por canal. Se trata como inmutable: editar = crear una copia. */
class Image(val w: Int, val h: Int, val px: IntArray) {
    constructor(w: Int, h: Int, fill: Int) : this(w, h, IntArray(w * h) { fill })
    init { require(w > 0 && h > 0 && px.size == w * h) { "Imagen de tamaño inválido" } }
    operator fun get(x: Int, y: Int) = px[y * w + x]
    fun wrap(x: Int, y: Int) = px[Math.floorMod(y, h) * w + Math.floorMod(x, w)]
    fun copy() = Image(w, h, px.copyOf())
    val hasAlpha: Boolean by lazy { px.any { (it ushr 24) != 255 } }
    fun colorCount(limit: Int = Int.MAX_VALUE): Int {
        val s = HashSet<Int>()
        for (p in px) { s.add(p); if (s.size > limit) return s.size }
        return s.size
    }
}

fun argb(a: Int, r: Int, g: Int, b: Int) =
    (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
fun rgb(r: Int, g: Int, b: Int) = argb(255, r, g, b)
val Int.ca get() = this ushr 24
val Int.cr get() = (this shr 16) and 255
val Int.cg get() = (this shr 8) and 255
val Int.cb get() = this and 255

/** Decodificador externo para formatos que el núcleo no lee (JPG): en Android lo aporta BitmapFactory. */
fun interface ImageDecoder { fun decode(bytes: ByteArray): Image? }

object ImageCodec {
    /** Lado máximo aceptado al importar; las imágenes más grandes deben reducirse antes de entrar al proyecto. */
    const val MAX_SIDE = 4096

    fun decode(bytes: ByteArray, fallback: ImageDecoder? = null): Image? = try {
        when {
            isPng(bytes) -> try { Png.decode(bytes) } catch (e: Exception) { fallback?.decode(bytes) }
            isBmp(bytes) -> try { Bmp.decode(bytes) } catch (e: Exception) { fallback?.decode(bytes) }
            else -> fallback?.decode(bytes)
        }
    } catch (e: Exception) { null }

    fun isPng(b: ByteArray) = b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte()
    fun isBmp(b: ByteArray) = b.size > 54 && b[0] == 'B'.code.toByte() && b[1] == 'M'.code.toByte()
}

object Png {
    fun encode(img: Image): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val alpha = img.hasAlpha
        val bpp = if (alpha) 4 else 3
        val raw = ByteArray((img.w * bpp + 1) * img.h)
        var o = 0
        for (y in 0 until img.h) {
            raw[o++] = 0
            for (x in 0 until img.w) {
                val p = img[x, y]
                raw[o++] = p.cr.toByte(); raw[o++] = p.cg.toByte(); raw[o++] = p.cb.toByte()
                if (alpha) raw[o++] = p.ca.toByte()
            }
        }
        val hd = ByteArray(13)
        be(hd, 0, img.w); be(hd, 4, img.h); hd[8] = 8; hd[9] = if (alpha) 6 else 2
        chunk(out, "IHDR", hd)
        val df = Deflater(6); df.setInput(raw); df.finish()
        val zo = ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (!df.finished()) { val n = df.deflate(buf); zo.write(buf, 0, n) }
        df.end()
        chunk(out, "IDAT", zo.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun be(b: ByteArray, o: Int, v: Int) { for (k in 0..3) b[o + k] = (v ushr (24 - 8 * k)).toByte() }
    private fun rd(b: ByteArray, o: Int) = ((b[o].toInt() and 255) shl 24) or ((b[o + 1].toInt() and 255) shl 16) or ((b[o + 2].toInt() and 255) shl 8) or (b[o + 3].toInt() and 255)

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val l = ByteArray(4); be(l, 0, data.size); out.write(l)
        val t = type.toByteArray(Charsets.US_ASCII); out.write(t); out.write(data)
        val c = CRC32(); c.update(t); c.update(data)
        be(l, 0, c.value.toInt()); out.write(l)
    }

    /** PNG de 1 a 16 bits por canal, todos los tipos de color. No admite entrelazado (en ese caso decide el decodificador externo). */
    fun decode(b: ByteArray): Image {
        require(ImageCodec.isPng(b)) { "No es PNG" }
        var o = 8; var w = 0; var h = 0; var depth = 8; var type = 2
        var pal = IntArray(0); var trns: ByteArray? = null
        val idat = ByteArrayOutputStream()
        while (o + 8 <= b.size) {
            val len = rd(b, o); val t = String(b, o + 4, 4, Charsets.US_ASCII); val d = o + 8
            require(len >= 0 && d + len <= b.size) { "PNG truncado" }
            when (t) {
                "IHDR" -> { w = rd(b, d); h = rd(b, d + 4); depth = b[d + 8].toInt(); type = b[d + 9].toInt(); require(b[d + 12].toInt() == 0) { "PNG entrelazado" } }
                "PLTE" -> pal = IntArray(len / 3) { rgb(b[d + it * 3].toInt() and 255, b[d + it * 3 + 1].toInt() and 255, b[d + it * 3 + 2].toInt() and 255) }
                "tRNS" -> trns = b.copyOfRange(d, d + len)
                "IDAT" -> idat.write(b, d, len)
                "IEND" -> o = b.size
            }
            o += len + 12
        }
        require(w in 1..ImageCodec.MAX_SIDE && h in 1..ImageCodec.MAX_SIDE) { "Tamaño de PNG no admitido" }
        val ch = when (type) { 0, 3 -> 1; 2 -> 3; 4 -> 2; 6 -> 4; else -> error("Tipo de color PNG") }
        val stride = (w * ch * depth + 7) / 8
        val bpp = maxOf(1, ch * depth / 8)
        val raw = ByteArray((stride + 1) * h)
        val inf = Inflater(); inf.setInput(idat.toByteArray())
        var n = 0
        while (n < raw.size) { val k = inf.inflate(raw, n, raw.size - n); if (k == 0) break; n += k }
        inf.end()
        require(n == raw.size) { "PNG con datos incompletos" }
        val px = IntArray(w * h)
        var prev = ByteArray(stride); var cur = ByteArray(stride)
        for (y in 0 until h) {
            val st = y * (stride + 1); val f = raw[st].toInt()
            for (x in 0 until stride) {
                val v = raw[st + 1 + x].toInt() and 255
                val a = if (x >= bpp) cur[x - bpp].toInt() and 255 else 0
                val up = prev[x].toInt() and 255
                val c = if (x >= bpp) prev[x - bpp].toInt() and 255 else 0
                cur[x] = (v + when (f) {
                    0 -> 0; 1 -> a; 2 -> up; 3 -> (a + up) / 2
                    4 -> { val p = a + up - c; val pa = Math.abs(p - a); val pb = Math.abs(p - up); val pc = Math.abs(p - c); if (pa <= pb && pa <= pc) a else if (pb <= pc) up else c }
                    else -> error("Filtro PNG")
                }).toByte()
            }
            fun smp(i: Int): Int = when (depth) {
                8 -> cur[i].toInt() and 255
                16 -> cur[i * 2].toInt() and 255
                else -> (cur[i * depth / 8].toInt() and 255 shr (8 - depth - (i * depth) % 8)) and ((1 shl depth) - 1)
            }
            val mx = if (depth < 8) (1 shl depth) - 1 else 255
            for (x in 0 until w) px[y * w + x] = when (type) {
                0 -> { val g = smp(x) * 255 / mx; val tr = trns; val a = if (tr != null && depth <= 8 && tr.size >= 2 && smp(x) == (tr[1].toInt() and 255)) 0 else 255; argb(a, g, g, g) }
                2 -> { val r = smp(x * 3); val g = smp(x * 3 + 1); val bl = smp(x * 3 + 2); val tr = trns
                    val a = if (tr != null && depth == 8 && tr.size >= 6 && r == (tr[1].toInt() and 255) && g == (tr[3].toInt() and 255) && bl == (tr[5].toInt() and 255)) 0 else 255; argb(a, r, g, bl) }
                3 -> { val i = smp(x); val c = pal.getOrElse(i) { rgb(255, 0, 255) }; val tr = trns; if (tr != null && i < tr.size) (c and 0xFFFFFF) or ((tr[i].toInt() and 255) shl 24) else c }
                4 -> { val g = smp(x * 2); argb(smp(x * 2 + 1), g, g, g) }
                else -> argb(smp(x * 4 + 3), smp(x * 4), smp(x * 4 + 1), smp(x * 4 + 2))
            }
            val t = prev; prev = cur; cur = t
        }
        return Image(w, h, px)
    }
}

object Bmp {
    /** BMP de 24 bits sin compresión (sin canal alfa: lo transparente se escribe como magenta 255,0,255). */
    fun encode(img: Image): ByteArray {
        val row = (img.w * 3 + 3) / 4 * 4
        val b = ByteArray(54 + row * img.h)
        fun le(o: Int, v: Int) { for (k in 0..3) b[o + k] = (v ushr (8 * k)).toByte() }
        b[0] = 'B'.code.toByte(); b[1] = 'M'.code.toByte()
        le(2, b.size); le(10, 54); le(14, 40); le(18, img.w); le(22, img.h); b[26] = 1; b[28] = 24; le(34, row * img.h); le(38, 2835); le(42, 2835)
        for (y in 0 until img.h) for (x in 0 until img.w) {
            val p0 = img[x, img.h - 1 - y]; val p = if (p0.ca < 128) rgb(255, 0, 255) else p0
            val o = 54 + y * row + x * 3
            b[o] = p.cb.toByte(); b[o + 1] = p.cg.toByte(); b[o + 2] = p.cr.toByte()
        }
        return b
    }

    fun decode(b: ByteArray): Image {
        fun u8(o: Int) = b[o].toInt() and 255
        fun le(o: Int) = u8(o) or (u8(o + 1) shl 8) or (u8(o + 2) shl 16) or (u8(o + 3) shl 24)
        val off = le(10); val hs = le(14); val w = le(18); val h0 = le(22); val h = Math.abs(h0)
        val bits = u8(28); val comp = le(30)
        require(w in 1..ImageCodec.MAX_SIDE && h in 1..ImageCodec.MAX_SIDE) { "Tamaño de BMP no admitido" }
        require(comp == 0 && bits in intArrayOf(1, 4, 8, 24, 32)) { "Variante de BMP no admitida" }
        val row = (w * bits + 31) / 32 * 4
        val nc = if (bits <= 8) (le(46).takeIf { it > 0 } ?: (1 shl bits)) else 0
        val pal = IntArray(nc) { val o = 14 + hs + it * 4; rgb(u8(o + 2), u8(o + 1), u8(o)) }
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val src = off + row * (if (h0 > 0) h - 1 - y else y)
            for (x in 0 until w) px[y * w + x] = when (bits) {
                32 -> rgb(u8(src + x * 4 + 2), u8(src + x * 4 + 1), u8(src + x * 4))
                24 -> rgb(u8(src + x * 3 + 2), u8(src + x * 3 + 1), u8(src + x * 3))
                else -> pal.getOrElse((u8(src + x * bits / 8) shr (8 - bits - (x * bits) % 8)) and ((1 shl bits) - 1)) { rgb(0, 0, 0) }
            }
        }
        return Image(w, h, px)
    }
}
