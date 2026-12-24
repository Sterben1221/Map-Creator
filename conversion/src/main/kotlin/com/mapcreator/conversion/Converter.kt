package com.mapcreator.conversion

import com.mapcreator.core.*
import com.mapcreator.objects.ObjectOps
import com.mapcreator.textures.TexOps

enum class UpscaleMode(val label: String) { PIXEL("Bordes nítidos (Scale2x)"), SMOOTH("Suavizado"), NONE("Sin ampliar") }

/** Ajustes para llevar recursos de PS1 a PS2. */
data class ToPs2(val upscale: UpscaleMode = UpscaleMode.PIXEL, val factor: Int = 2, val maxSide: Int = 512, val deband: Boolean = true, val subdivide: Int = 1, val round: Float = .5f, val crease: Float = 35f, val weld: Float = .002f, val scale: Float = 1f)
/** Ajustes para reducir recursos a PS1. */
data class ToPs1(val maxSide: Int = 64, val bits: Int = 4, val dither: Boolean = true, val triRatio: Float = .5f, val minTris: Int = 12, val grid: Float = 1f / 64)

class ConversionReport(val project: Project, val lines: List<String>)

/** Conversión real entre generaciones: cambia píxeles, paletas, vértices, normales y materiales. */
object Converter {
    fun textureToPs2(t: TextureAsset, o: ToPs2): TextureAsset {
        var i = t.image
        if (o.deband && t.bits <= 16) i = TexOps.deband(i)
        var f = o.factor
        while (f >= 2 && o.upscale != UpscaleMode.NONE && maxOf(i.w, i.h) * 2 <= o.maxSide) { i = if (o.upscale == UpscaleMode.PIXEL) TexOps.scale2x(i) else TexOps.smooth(i, i.w * 2, i.h * 2); f /= 2 }
        val w = TexOps.pow2Ceil(i.w).coerceAtMost(o.maxSide); val h = TexOps.pow2Ceil(i.h).coerceAtMost(o.maxSide)
        if (w != i.w || h != i.h) i = TexOps.smooth(i, w, h)
        return t.copy(id = newId("tx"), image = i, gen = Gen.PS2, bits = 32)
    }
    fun textureToPs1(t: TextureAsset, o: ToPs1): TextureAsset {
        val m = o.maxSide.coerceIn(8, 256); val k = minOf(1f, m.toFloat() / maxOf(t.image.w, t.image.h))
        val w = TexOps.pow2Floor(maxOf(8, (t.image.w * k).toInt())); val h = TexOps.pow2Floor(maxOf(8, (t.image.h * k).toInt()))
        val i = if (w == t.image.w && h == t.image.h) t.image else TexOps.smooth(t.image, w, h)
        return t.copy(id = newId("tx"), image = TexOps.toBits(i, o.bits, true, o.dither), gen = Gen.PS1, bits = o.bits)
    }
    fun meshToPs2(m: Mesh, o: ToPs2): Mesh {
        // Los colores por vértice iguales en toda la malla no impiden soldar; las normales se rehacen con suavizado por ángulo.
        var r = MeshOps.weld(m, maxOf(o.weld, 1e-4f), o.crease)
        repeat(o.subdivide.coerceIn(0, 3)) { if (r.triCount < 60000) r = MeshOps.recomputeNormals(MeshOps.subdivide(r, o.round), o.crease) }
        return r
    }
    fun meshToPs1(m: Mesh, o: ToPs1): Mesh {
        val s = MeshOps.simplify(m, maxOf(minOf(o.minTris, m.triCount), (m.triCount * o.triRatio).toInt()))
        val g = maxOf(o.grid, 1e-4f)
        return MeshOps.recomputeNormals(s.with(pos = FloatArray(s.pos.size) { Math.round(s.pos[it] / g) * g }), 0f)
    }

    private fun convert(p: Project, ids: Set<String>, gen: Gen, tex: (TextureAsset) -> TextureAsset, mesh: (Mesh) -> Mesh, mat: (Material) -> Material, scale: Float): ConversionReport {
        val tm = HashMap<String, String>(); val mm = HashMap<String, String>(); val gm = HashMap<String, String>(); val nt = ArrayList<TextureAsset>(); val nm = ArrayList<Material>(); val ng = ArrayList<MeshAsset>(); val lines = ArrayList<String>()
        val objs = p.objects.filter { it.id in ids && it.gen != gen }
        if (objs.isEmpty()) return ConversionReport(p, listOf("La selección no tiene recursos para convertir: ya son de ${gen.name}"))
        fun tx(id: String): String = tm.getOrPut(id) { val t = p.textureMap[id] ?: return@getOrPut id; if (t.gen == gen) return@getOrPut id; val n = tex(t); nt.add(n); lines.add("Textura «${t.name}»: ${t.image.w}×${t.image.h} de ${t.bits} bits → ${n.image.w}×${n.image.h} de ${n.bits} bits"); n.id }
        fun mt(id: String): String = mm.getOrPut(id) { val m = p.materialMap[id] ?: return@getOrPut id; if (m.gen == gen && m.textureId?.let { p.textureMap[it]?.gen } != (if (gen == Gen.PS1) Gen.PS2 else Gen.PS1)) return@getOrPut id; val n = mat(m).copy(id = newId("mt"), gen = gen, textureId = m.textureId?.let { tx(it) }); nm.add(n); n.id }
        fun ms(id: String): String = gm.getOrPut(id) { val a = p.meshMap[id] ?: return@getOrPut id; if (a.gen == gen) return@getOrPut id; val n = MeshAsset(newId("me"), a.name, mesh(a.mesh), gen); ng.add(n); lines.add("Malla «${a.name}»: ${a.mesh.triCount} → ${n.mesh.triCount} triángulos, ${a.mesh.vertexCount} → ${n.mesh.vertexCount} vértices"); n.id }
        val conv = objs.map { it.id }.toSet()
        val no = p.objects.map { o -> if (o.id !in conv) o else o.copy(meshId = ms(o.meshId), materials = o.materials.mapValues { mt(it.value) }, gen = gen, prim = null, scale = o.scale * scale, lods = emptyList()) }
        val q = ObjectOps.prune(p.copy(objects = no, meshes = p.meshes + ng, textures = p.textures + nt, materials = p.materials + nm))
        lines.add(0, "${objs.size} objetos convertidos a ${gen.name}: ${ng.size} mallas, ${nm.size} materiales y ${nt.size} texturas")
        return ConversionReport(dropUnused(q, mm.keys + tm.keys), lines)
    }
    /** Elimina los recursos originales que ya nadie usa tras convertir. */
    private fun dropUnused(p: Project, cand: Set<String>): Project {
        val um = p.objects.flatMap { it.materials.values }.toSet(); val mats = p.materials.filter { it.id !in cand || it.id in um }
        val ut = mats.mapNotNull { it.textureId }.toSet() + p.map2d.tiles.mapNotNull { it.textureId } + listOfNotNull(p.map2d.refTextureId)
        return p.copy(materials = mats, textures = p.textures.filter { it.id !in cand || it.id in ut })
    }

    fun toPs2(p: Project, ids: Set<String>, o: ToPs2 = ToPs2()) = convert(p, ids, Gen.PS2, { textureToPs2(it, o) }, { meshToPs2(it, o) }, { it.copy(shading = if (it.shading == Shading.FLAT) Shading.GOURAUD else it.shading) }, o.scale)
    fun toPs1(p: Project, ids: Set<String>, o: ToPs1 = ToPs1()) = convert(p, ids, Gen.PS1, { textureToPs1(it, o) }, { meshToPs1(it, o) }, { it.copy(shading = if (it.shading == Shading.GOURAUD) Shading.FLAT else it.shading) }, 1f)

    /** Genera dos niveles de detalle reducidos para verse a distancia. */
    fun makeLods(p: Project, ids: Set<String>, d1: Float, d2: Float): Project {
        val ng = ArrayList<MeshAsset>(); val cache = HashMap<String, List<LodLevel>>()
        val no = p.objects.map { o -> if (o.id !in ids) o else { val a = p.meshMap[o.meshId]
            if (a == null || a.mesh.triCount < 16) o.copy(lods = emptyList()) else o.copy(lods = cache.getOrPut(o.meshId) {
                listOf(.5f to d1, .2f to d2).mapNotNull { (k, d) -> val m = MeshOps.simplify(a.mesh, maxOf(6, (a.mesh.triCount * k).toInt())); if (m.triCount >= a.mesh.triCount * .95f) null else MeshAsset(newId("me"), "${a.name} LOD", m, a.gen).let { ng.add(it); LodLevel(it.id, d) } } }) } }
        return ObjectOps.prune(p.copy(objects = no, meshes = p.meshes + ng))
    }

    /** Calcula sol, ambiente y luces puntuales y los guarda como color por vértice (técnica habitual de ambas consolas). */
    fun bakeLight(p: Project, ids: Set<String>, shadows: Boolean): ConversionReport {
        val s = p.settings; val sun = s.sunDir(); val lights = p.markers.filter { it.type == MarkerType.LIGHT }; val mats = HashMap<String, String>(); val nm = ArrayList<Material>(); val ng = ArrayList<MeshAsset>()
        val sel = p.objects.filter { it.id in ids && p.meshOf(it) != null }; val verts = sel.sumOf { p.meshOf(it)!!.vertexCount }; val occ = p.copy(objects = p.objects.filter { p.isVisible(it) }, layers = p.layers)
        if (sel.isEmpty()) return ConversionReport(p, listOf("Elegí al menos un objeto"))
        if (shadows && verts.toLong() * p.triCount > 60_000_000L) return ConversionReport(p, listOf("La escena es muy grande para calcular sombras en el teléfono ($verts vértices). Elegí menos objetos o desactivá las sombras"))
        val map = HashMap<String, SceneObject>()
        for (o in sel) {
            val m = p.meshOf(o)!!; val inv = Mat4.invert(o.matrix) ?: continue
            val col = IntArray(m.vertexCount) { i ->
                val w = Mat4.point(o.matrix, m.p(i)); val n0 = m.n(i); val n = Vec3(inv[0] * n0.x + inv[1] * n0.y + inv[2] * n0.z, inv[4] * n0.x + inv[5] * n0.y + inv[6] * n0.z, inv[8] * n0.x + inv[9] * n0.y + inv[10] * n0.z).normalized()
                var r = s.ambient.cr.toFloat(); var g = s.ambient.cg.toFloat(); var b = s.ambient.cb.toFloat(); val start = w + n * .02f
                val d = n.dot(sun); if (d > 0 && !(shadows && Picking.objects(Ray(start, sun), occ, true) != null)) { r += s.sunColor.cr * d; g += s.sunColor.cg * d; b += s.sunColor.cb * d }
                for (l in lights) { val v = l.pos - w; val dist = v.length(); val a = (1 - dist / maxOf(l.value, .1f)).coerceAtLeast(0f) * maxOf(0f, n.dot(v.normalized())); if (a <= 0) continue
                    if (shadows) { val h = Picking.objects(Ray(start, v.normalized()), occ, true); if (h != null && h.t < dist - .05f) continue }; r += l.color.cr * a; g += l.color.cg * a; b += l.color.cb * a }
                argb(m.col?.get(i)?.ca ?: 255, r.toInt(), g.toInt(), b.toInt()) }
            val a = MeshAsset(newId("me"), "${o.name} iluminado", m.with(col = col), o.gen); ng.add(a)
            val slots = o.materials.mapValues { (_, id) -> mats.getOrPut(id) { val x = p.materialMap[id] ?: return@getOrPut id; if (x.shading == Shading.UNLIT) id else x.copy(id = newId("mt"), name = "${x.name} (luz fija)", shading = Shading.UNLIT).also { nm.add(it) }.id } }
            map[o.id] = o.copy(meshId = a.id, materials = slots, prim = null, lods = emptyList())
        }
        return ConversionReport(ObjectOps.prune(p.copy(objects = p.objects.map { map[it.id] ?: it }, meshes = p.meshes + ng, materials = p.materials + nm)), listOf("Luz calculada en ${map.size} objetos y $verts vértices" + if (shadows) ", con sombras" else ""))
    }
}
