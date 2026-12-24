package com.mapcreator.textures

import com.mapcreator.core.*

/** Atlas de texturas: empaqueta varias imágenes y ajusta los materiales para que sigan mostrando lo mismo. */
object Atlas {
    class Result(val project: Project, val atlasId: String?, val packed: Int, val skipped: List<String>)
    private class Slot(val t: TextureAsset, var x: Int = 0, var y: Int = 0)

    private fun pack(l: List<Slot>, size: Int): Boolean {
        var x = 0; var y = 0; var row = 0
        for (s in l.sortedByDescending { it.t.image.h }) {
            val w = s.t.image.w; val h = s.t.image.h
            if (x + w > size) { x = 0; y += row; row = 0 }
            if (w > size || y + h > size) return false
            s.x = x; s.y = y; x += w; row = maxOf(row, h)
        }
        return true
    }

    /** Rango de UV finales (ya con repetición y desplazamiento) usado por un material en toda la escena. */
    private fun fits(p: Project, m: Material): Boolean {
        for (o in p.objects) { val mesh = p.meshOf(o) ?: continue
            for (part in mesh.parts) if (p.materialOf(o, part.slot)?.id == m.id) for (i in part.idx) { val uv = m.uv(mesh.uv[i * 2], mesh.uv[i * 2 + 1]); if (uv[0] < -.002f || uv[0] > 1.002f || uv[1] < -.002f || uv[1] > 1.002f) return false } }
        return true
    }

    fun build(p: Project, textureIds: Collection<String>, maxSize: Int, gen: Gen): Result {
        val skipped = ArrayList<String>()
        val usable = textureIds.mapNotNull { p.textureMap[it] }.filter { t ->
            val bad = p.materials.filter { it.textureId == t.id }.firstOrNull { !fits(p, it) }
            if (bad != null) skipped.add("${t.name}: el material «${bad.name}» repite la textura; dentro de un atlas mostraría las imágenes vecinas"); bad == null }
        if (usable.size < 2) return Result(p, null, 0, skipped + "Hacen falta al menos 2 texturas sin repetición")
        val slots = usable.map { Slot(it) }
        var size = 32
        while (size <= maxSize && !pack(slots, size)) size *= 2
        if (size > maxSize) return Result(p, null, 0, skipped + "Las texturas elegidas no entran en $maxSize×$maxSize")
        val used = slots.maxOf { it.y + it.t.image.h }; val h = TexOps.pow2Ceil(used)
        val px = IntArray(size * h)
        for (s in slots) for (y in 0 until s.t.image.h) for (x in 0 until s.t.image.w) px[(s.y + y) * size + s.x + x] = s.t.image[x, y]
        val atlas = TextureAsset(newId("tx"), "Atlas ${size}x$h", Image(size, h, px), gen, 32)
        val by = slots.associateBy { it.t.id }
        val mats = p.materials.map { m -> val s = by[m.textureId] ?: return@map m
            val kx = s.t.image.w.toFloat() / size; val ky = s.t.image.h.toFloat() / h
            m.copy(textureId = atlas.id, repeatU = m.repeatU * kx, repeatV = m.repeatV * ky, offsetU = m.offsetU * kx + s.x.toFloat() / size, offsetV = m.offsetV * ky + s.y.toFloat() / h) }
        return Result(p.copy(textures = p.textures + atlas, materials = mats), atlas.id, slots.size, skipped)
    }
}

/** Vista previa de materiales: una esfera iluminada calculada por software. */
object MaterialPreview {
    fun render(m: Material, tex: Image?, size: Int): Image {
        val sun = Vec3(-.5f, .7f, .6f).normalized()
        return Image(size, size, IntArray(size * size) { i ->
            val x = (i % size + .5f) / size * 2 - 1; val y = 1 - (i / size + .5f) / size * 2; val r2 = (x * x + y * y) / .9f
            val bg = if ((i % size * 8 / size + i / size * 8 / size) % 2 == 0) rgb(44, 48, 56) else rgb(56, 61, 70)
            if (r2 > 1) return@IntArray bg
            val z = Math.sqrt(1.0 - r2).toFloat(); var n = Vec3(x, y, z).normalized()
            val u = .5f + (Math.atan2(n.x.toDouble(), n.z.toDouble()) / Math.PI).toFloat(); val v = (Math.acos(n.y.toDouble()) / Math.PI).toFloat()
            if (m.shading == Shading.FLAT) { val k = 6f; val a = (Math.floor((u - .5) * k) + .5) / k * Math.PI; val b = (Math.floor(v * k.toDouble()) + .5) / k * Math.PI; n = Vec3((Math.sin(a) * Math.sin(b)).toFloat(), Math.cos(b).toFloat(), (Math.cos(a) * Math.sin(b)).toFloat()) }
            val uv = m.uv(u, v)
            var c = m.color
            if (tex != null) c = SoftRenderer.mul(tex.wrap(Math.floor(uv[0].toDouble() * tex.w).toInt(), Math.floor(uv[1].toDouble() * tex.h).toInt()), c)
            if (m.alpha == AlphaMode.CUTOUT && c.ca < 128) return@IntArray bg
            val l = if (m.shading == Shading.UNLIT) 1f else .38f + .72f * maxOf(0f, n.dot(sun))
            val a = if (m.alpha == AlphaMode.BLEND) c.ca / 255f else 1f
            rgb((c.cr * l * a + bg.cr * (1 - a)).toInt(), (c.cg * l * a + bg.cg * (1 - a)).toInt(), (c.cb * l * a + bg.cb * (1 - a)).toInt()) })
    }
}
