package com.mapcreator.importers

import com.mapcreator.core.*

/** TIM: imagen estándar del SDK de PlayStation (4, 8, 16 y 24 bits por píxel). */
class Tim(val bpp: Int, val imgX: Int, val imgY: Int, val w: Int, val h: Int, private val data: ByteArray, val clutX: Int, val clutY: Int, val clutW: Int, val clutH: Int, private val clut: IntArray) {
    /** Decodifica con la fila de paleta indicada. */
    fun image(clutRow: Int): Image {
        fun u8(i: Int) = data[i].toInt() and 255
        val stride = ((w * bpp + 15) / 16) * 2; val row = clutRow.coerceIn(0, maxOf(0, clutH - 1)) * clutW
        return Image(w, h, IntArray(w * h) { k -> val x = k % w; val y = k / w; val o = y * stride
            when (bpp) { 4 -> col(clut.getOrElse(row + ((u8(o + x / 2) shr (x % 2 * 4)) and 15)) { 0 }); 8 -> col(clut.getOrElse(row + u8(o + x)) { 0 }); 16 -> col(u8(o + x * 2) or (u8(o + x * 2 + 1) shl 8)); else -> rgb(u8(o + x * 3), u8(o + x * 3 + 1), u8(o + x * 3 + 2)) } })
    }
    companion object {
        /** Color de 15 bits: 0x0000 es transparente. */
        fun col(c: Int): Int { if (c == 0) return 0; fun e(v: Int) = (v shl 3) or (v shr 2)
        return rgb(e(c and 31), e((c shr 5) and 31), e((c shr 10) and 31)) }
        fun isTim(b: ByteArray) = b.size > 20 && b[0].toInt() == 0x10 && b[1].toInt() == 0 && b[2].toInt() == 0 && b[3].toInt() == 0 && (b[4].toInt() and 0xF0) == 0 && (b[4].toInt() and 7) <= 3
        fun read(b: ByteArray): Tim {
            if (!isTim(b)) throw ImportException("No es un archivo TIM")
            fun u16(o: Int): Int { if (o + 2 > b.size) throw ImportException("TIM truncado"); return (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) }
            fun u32(o: Int) = u16(o) or (u16(o + 2) shl 16)
            val fl = u32(4); val bpp = intArrayOf(4, 8, 16, 24)[fl and 3]; var o = 8; var cx = 0; var cy = 0; var cw = 0; var ch = 0; var cl = IntArray(0)
            if (fl and 8 != 0) { cx = u16(o + 4); cy = u16(o + 6); cw = u16(o + 8); ch = u16(o + 10); val c0 = o + 12; if (c0 + cw * ch * 2 > b.size) throw ImportException("TIM truncado"); cl = IntArray(cw * ch) { u16(c0 + it * 2) }; o += u32(o) }
            else if (bpp <= 8) cl = IntArray(1 shl bpp) { val v = it * 31 / ((1 shl bpp) - 1); (v or (v shl 5) or (v shl 10)).coerceAtLeast(1) }
            val w16 = u16(o + 8); val h = u16(o + 10); val w = w16 * 16 / bpp; val d0 = o + 12
            if (w !in 1..2048 || h !in 1..1024 || d0 + w16 * 2 * h > b.size) throw ImportException("TIM con dimensiones inválidas")
            return Tim(bpp, u16(o + 4), u16(o + 6), w, h, b.copyOfRange(d0, d0 + w16 * 2 * h), cx, cy, if (cw == 0) 1 shl minOf(bpp, 8) else cw, maxOf(ch, 1), cl)
        }
    }
}

/**
 * TMD: modelo estándar del SDK de PlayStation. Lee triángulos y cuadriláteros planos, Gouraud y texturizados, con y sin luz.
 * Las texturas se resuelven con los TIM elegidos junto al modelo, según la página y la paleta de VRAM de cada cara.
 * Muchos juegos comerciales usan formatos propios que no son TMD; esos no se pueden leer sin conocer su estructura.
 */
object TmdImporter {
    /** Un metro del editor = 256 unidades de TMD (ajustable después con la escala del objeto). */
    const val UNITS = 256f

    fun read(name: String, files: Map<String, ByteArray>, gen: Gen): ImportResult {
        val b = files[name]!!; val sb = SceneBuilder(Importers.base(name).substringBeforeLast('.'), gen)
        fun u8(o: Int): Int { if (o < 0 || o >= b.size) throw ImportException("TMD truncado o dañado"); return b[o].toInt() and 255 }
        fun u16(o: Int) = u8(o) or (u8(o + 1) shl 8)
        fun s16(o: Int) = u16(o).toShort().toInt()
        fun u32(o: Int) = u16(o) or (u16(o + 2) shl 16)
        if (b.size < 12 || u32(0) != 0x41) throw ImportException("«${Importers.base(name)}» no es un TMD estándar del SDK de PS1. Si viene de un juego comercial, probablemente use un formato propio")
        val abs = u32(4) and 1 != 0; val nObj = u32(8); if (nObj !in 1..4096) throw ImportException("TMD con cantidad de objetos inválida")
        if (abs) throw ImportException("El TMD tiene punteros de memoria ya resueltos (volcado de RAM) y no se puede reubicar")
        val tims = files.filter { Tim.isTim(it.value) }.map { Importers.base(it.key).substringBeforeLast('.') to Tim.read(it.value) }
        val texIds = HashMap<String, String>(); val matIds = HashMap<String, String>()

        fun material(key: String, tim: Int, row: Int, semi: Boolean, dbl: Boolean) = matIds.getOrPut(key) {
            val t = if (tim >= 0) texIds.getOrPut("$tim/$row") { val (n, x) = tims[tim]; sb.texture(if (x.clutH > 1) "$n paleta $row" else n, x.image(row), if (x.bpp == 24) 32 else x.bpp) } else null
            sb.material(Material("", if (tim >= 0) tims[tim].first + (if (semi) " semitransparente" else "") else if (semi) "Color semitransparente" else "Color por vértice", t, if (semi) argb(128, 255, 255, 255) else -1, shading = Shading.FLAT,
                alpha = if (semi) AlphaMode.BLEND else if (t != null) AlphaMode.CUTOUT else AlphaMode.OPAQUE, doubleSided = dbl)) }

        for (oi in 0 until nObj) {
            val h = 12 + oi * 28; val vt = 12 + u32(h); val nv = u32(h + 4); val pt = 12 + u32(h + 16); val np = u32(h + 20); val scale = u32(h + 24)
            if (nv !in 0..65535 || np !in 0..200000) throw ImportException("TMD dañado")
            val k = Math.pow(2.0, scale.toDouble().coerceIn(-16.0, 16.0)).toFloat() / UNITS
            // PS1 usa Y hacia abajo y Z hacia adelante: girar 180° sobre X conserva el sentido de las caras.
            fun vert(i: Int): Vec3 { if (i >= nv) throw ImportException("TMD con vértices fuera de rango"); val o = vt + i * 8; return Vec3(s16(o) * k, -s16(o + 2) * k, -s16(o + 4) * k) }
            val mb = MeshBuilder(); val used = LinkedHashMap<String, String>(); var o = pt; var skipped = 0
            for (pi in 0 until np) {
                val ilen = u8(o + 1); val flag = u8(o + 2); val mode = u8(o + 3); var q = o + 4; o = q + ilen * 4
                if (mode shr 5 != 1) { skipped++; continue }
                val gou = mode and 16 != 0; val n = if (mode and 8 != 0) 4 else 3; val tex = mode and 4 != 0; val semi = mode and 2 != 0; val nolight = flag and 1 != 0; val dbl = flag and 2 != 0; val grad = flag and 4 != 0
                val u = IntArray(4); val v = IntArray(4); var cba = 0; var tsb = 0; val c = IntArray(4) { -1 }
                if (tex) for (i in 0 until n) { u[i] = u8(q); v[i] = u8(q + 1); if (i == 0) cba = u16(q + 2); if (i == 1) tsb = u16(q + 2); q += 4 }
                // Colores: en caras texturizadas 128 = brillo normal.
                val nc = if (nolight) (if (gou) n else 1) else if (tex) 0 else if (grad) n else 1
                for (i in 0 until nc) { fun f(x: Int) = if (tex) minOf(255, x * 2) else x
                c[i] = rgb(f(u8(q)), f(u8(q + 1)), f(u8(q + 2))); q += 4 }
                if (nc == 1) for (i in 1..3) c[i] = c[0]
                val vi = IntArray(4)
                if (nolight) for (i in 0 until n) { vi[i] = u16(q); q += 2 }
                else if (gou) for (i in 0 until n) { vi[i] = u16(q + 2); q += 4 }
                else { q += 2; for (i in 0 until n) { vi[i] = u16(q); q += 2 } }
                if (q > o) throw ImportException("TMD con primitivas incoherentes")
                var ti = -1; var row = 0; val uu = FloatArray(4); val vv = FloatArray(4)
                if (tex) {
                    val px = (tsb and 15) * 64; val py = ((tsb shr 4) and 1) * 256; val bpp = intArrayOf(4, 8, 16, 16)[(tsb shr 7) and 3]; val per = 16 / bpp; val clx = (cba and 63) * 16; val cly = (cba shr 6) and 511
                    val mu = (0 until n).minOf { u[it] }; val mv = (0 until n).minOf { v[it] }; val x = px + mu / per; val y = py + mv
                    ti = tims.indexOfFirst { (_, t) -> t.bpp == bpp && x >= t.imgX && x < t.imgX + t.w * t.bpp / 16 && y >= t.imgY && y < t.imgY + t.h }
                    if (ti < 0 && tims.size == 1) ti = 0
                    if (ti >= 0) { val t = tims[ti].second; val inside = x >= t.imgX && y >= t.imgY; row = if (t.clutH > 1 && clx == t.clutX && cly in t.clutY until t.clutY + t.clutH) cly - t.clutY else 0
                        for (i in 0 until n) { uu[i] = (u[i] + .5f + if (inside) (px - t.imgX) * per.toFloat() else 0f) / t.w; vv[i] = (v[i] + .5f + if (inside) (py - t.imgY).toFloat() else 0f) / t.h } }
                    else sb.warnings.add("Hay caras con textura sin su TIM: elegí también los archivos .TIM que usa el modelo")
                }
                val slot = "t$ti/$row/$semi/$dbl"; used[slot] = material(slot, ti, row, semi, dbl)
                val a = IntArray(n) { mb.v(vert(vi[it]), Vec3(0f, 1f, 0f), uu[it], vv[it], c[it]) }
                mb.idx(slot, a[0], a[1], a[2]); if (n == 4) mb.idx(slot, a[1], a[3], a[2])
            }
            if (skipped > 0) sb.warnings.add("Se ignoraron $skipped primitivas de línea o sprite")
            // El orden de vértices de PS1 es horario visto de frente; se invierte para el editor.
            if (mb.vertexCount > 0) sb.obj("${Importers.base(name).substringBeforeLast('.')} ${oi + 1}", MeshOps.recomputeNormals(MeshOps.flip(mb.build()), 0f), used)
        }
        return sb.result()
    }
}
