package com.mapcreator.exporters

import com.mapcreator.collision.Solid
import com.mapcreator.collision.Solids
import com.mapcreator.core.*
import com.mapcreator.map.PlayWorld
import com.mapcreator.objects.Prefabs
import com.mapcreator.textures.TexOps

/** err: desvío máximo en metros. rel: el mismo límite como parte del tamaño del objeto, para no deformar los chicos. */
enum class OptLevel(val label: String, val hint: String, val err: Float, val rel: Float, val texPs2: Int, val texPs1: Int, val tile: Float) {
    EXACT("Sin pérdida", "Se ve igual: quita caras tapadas, une caras planas y junta texturas repetidas.", 0f, 0f, 4096, 4096, 2f),
    MEDIUM("Media", "Además simplifica curvas y relieve hasta 2 cm, y reduce texturas a 128 (64 en PS1).", .02f, .015f, 128, 64, 2.6f),
    STRONG("Fuerte", "Simplifica hasta 6 cm y reduce texturas a 64 (32 en PS1). De cerca se nota.", .06f, .03f, 64, 32, 3.6f) }

class OptStats(val tris: Int, val verts: Int, val textures: Int, val texBytes: Long)
/** Copia optimizada del proyecto. El original no cambia. */
class OptResult(val project: Project, val level: OptLevel, val before: OptStats, val after: OptStats, val hidden: Int, val top: List<String>) {
    private fun pct(a: Long, b: Long) = if (a <= 0 || b >= a) "" else " (−${(100 * (a - b) / a)} %)"
    val lines get() = listOf("Triángulos: ${before.tris} → ${after.tris}${pct(before.tris.toLong(), after.tris.toLong())}", "Vértices: ${before.verts} → ${after.verts}${pct(before.verts.toLong(), after.verts.toLong())}",
        "Texturas: ${before.textures} → ${after.textures}, ${before.texBytes / 1024} → ${after.texBytes / 1024} KB${pct(before.texBytes, after.texBytes)}") + (if (hidden > 0) listOf("$hidden eran caras que no se ven porque algo las tapa") else emptyList()) + top
}

/** Prepara un mapa para exportar gastando menos memoria y dibujo. Trabaja sobre una copia. */
object Optimizer {
    fun stats(p: Project): OptStats { val l = Bake.objects(p, ExportOptions()); val tx = Bake.usedTextures(p, l); return OptStats(l.sumOf { p.meshOf(it)!!.triCount }, l.sumOf { p.meshOf(it)!!.vertexCount }, tx.size, tx.sumOf { it.image.w.toLong() * it.image.h * it.bits / 8 }) }

    fun run(p: Project, level: OptLevel): OptResult {
        val hide = hidden(p); val scaleOf = HashMap<String, Float>(); for (o in p.objects) { val s = maxOf(kotlin.math.abs(o.scale.x), kotlin.math.abs(o.scale.y), kotlin.math.abs(o.scale.z)); scaleOf[o.meshId] = maxOf(scaleOf[o.meshId] ?: 0f, s) }
        // Objetos iguales con las mismas caras tapadas siguen compartiendo la malla.
        val made = HashMap<Pair<String, Set<Int>>, MeshAsset>(); val gain = HashMap<String, Int>()
        val objs = p.objects.map { o -> val a = p.meshMap[o.meshId] ?: return@map o; if (a.mesh.triCount == 0) return@map o; val h = hide[o.id] ?: emptySet()
            if (h.size == a.mesh.triCount) return@map o.copy(visible = false).also { gain[o.name] = (gain[o.name] ?: 0) + h.size }
            val n = made.getOrPut(o.meshId to h) { val base = if (h.isEmpty()) a.mesh else MeshOps.deleteFaces(a.mesh, h); val s = maxOf(1e-4f, scaleOf[o.meshId]!!); val diag = a.mesh.bounds.size.length()
                val edge = (if (p.platform == Platform.PS1) 4f else 8f) / s; var m = MeshReduce.reduce(base, 0f, edge); if (level.err > 0f) m = MeshReduce.reduce(m, minOf(level.err / s, diag * level.rel), edge)
                if (m.triCount == a.mesh.triCount) a else MeshAsset(a.id + "_op" + made.size, a.name, m, a.gen) }
            if (n === a) o else { gain[o.name] = (gain[o.name] ?: 0) + a.mesh.triCount - n.mesh.triCount; o.copy(meshId = n.id, prim = null, lods = o.lods.filter { l -> (p.meshMap[l.meshId]?.mesh?.triCount ?: 0) < n.mesh.triCount }) } }
        var q = p.copy(objects = objs, meshes = p.meshes + made.values.filter { it.id !in p.meshMap }); q = textures(q, level); q = com.mapcreator.objects.ObjectOps.prune(q)
        val top = gain.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(4).map { "${it.key}: −${it.value} triángulos" }
        return OptResult(q, level, stats(p), stats(q), hide.values.sumOf { it.size }, top)
    }

    /** Triángulos de cada objeto que no se pueden ver: quedan dentro de una caja opaca, apoyados sobre un suelo o debajo de todo el mapa. */
    private fun hidden(p: Project): Map<String, Set<Int>> {
        val vis = p.objects.filter { p.isVisible(it) && p.meshOf(it) != null }; fun solid(o: SceneObject) = p.meshOf(o)!!.parts.all { p.materialOf(o, it.slot)?.alpha.let { a -> a == null || a == AlphaMode.OPAQUE } }
        val exact = HashMap<String, Boolean>()
        class Box(val s: Solid) { val ux = kotlin.math.cos(Math.toRadians(s.yaw.toDouble())).toFloat(); val r = kotlin.math.hypot(s.hx, s.hz)
            fun has(v: Vec3): Boolean { if (v.y < s.bottom - EPS || v.y > s.top + EPS) return false; val dx = v.x - s.cx; val dz = v.z - s.cz; if (kotlin.math.abs(dx) > r || kotlin.math.abs(dz) > r) return false; val z = s.uz; return kotlin.math.abs(dx * z.z - dz * z.x) <= s.hx + EPS && kotlin.math.abs(dx * z.x + dz * z.z) <= s.hz + EPS } }
        // Las puertas no tapan nada porque se abren. Solo cuentan las piezas que son cajas exactas.
        val boxes = vis.filter { it.category != Prefabs.DOORS && it.prim?.kind != PrimKind.RAMP && exact.getOrPut(it.meshId) { Solids.boxes(p.meshOf(it)!!) != null } && solid(it) }.flatMap { o -> Solids.of(p, o).let { (l, approx) -> if (approx) emptyList() else l }.filter { it.top == it.topEnd && it.hx > .01f && it.hz > .01f && it.height > .01f }.map { Box(it) } }
        val grounds = PlayWorld(p.copy(objects = vis.filter { solid(it) }, collisions = emptyList())); var low = Float.MAX_VALUE
        for (o in vis) { val m = p.meshOf(o)!!; val f = MeshOps.flat(m); val flip = Mat4.determinant3(o.matrix) < 0; for (t in f.indices step 3) { val a = Mat4.point(o.matrix, m.p(f[t])); val b = Mat4.point(o.matrix, m.p(f[t + 1])); val c = Mat4.point(o.matrix, m.p(f[t + 2])); val n = (b - a).cross(c - a) * if (flip) -1f else 1f; if (n.length() > 1e-9f && n.normalized().y > .7f) low = minOf(low, a.y, b.y, c.y) } }
        val out = HashMap<String, Set<Int>>()
        for (o in vis) { if (o.category == Prefabs.DOORS) continue; val m = p.meshOf(o)!!; val f = MeshOps.flat(m); val flip = Mat4.determinant3(o.matrix) < 0; val two = m.parts.flatMap { q -> val d = p.materialOf(o, q.slot)?.doubleSided == true; List(q.idx.size / 3) { d } }
            // Incluye las cajas del propio objeto: la punta de una pata contra el asiento tampoco se ve.
            val bb = p.bounds(o)!!; val near = boxes.filter { it.s.cx + it.r > bb.min.x - .1f && it.s.cx - it.r < bb.max.x + .1f && it.s.cz + it.r > bb.min.z - .1f && it.s.cz - it.r < bb.max.z + .1f }; val set = HashSet<Int>()
            for (t in f.indices step 3) { if (two[t / 3]) continue; val a = Mat4.point(o.matrix, m.p(f[t])); val b = Mat4.point(o.matrix, m.p(f[t + 1])); val c = Mat4.point(o.matrix, m.p(f[t + 2])); val nn = (b - a).cross(c - a) * if (flip) -1f else 1f; if (nn.length() < 1e-9f) continue; val n = nn.normalized()
                val push = n * GAP; if (near.any { it.has(a + push) && it.has(b + push) && it.has(c + push) }) { set.add(t / 3); continue }
                if (n.y < -.99f) { val mid = (a + b + c) * (1 / 3f); val pts = listOf(a, b, c, (a + b) * .5f, (b + c) * .5f, (c + a) * .5f, mid).map { it + (mid - it) * .02f }
                    if (pts.all { q -> val g = grounds.ground(q.x, q.z, q.y + GAP); if (g != null) g > q.y - GAP else q.y <= low + .02f }) set.add(t / 3) } }
            if (set.isNotEmpty()) out[o.id] = set }
        return out
    }
    private const val EPS = 1e-3f; private const val GAP = .006f

    /** Junta texturas y materiales iguales y reduce las que superan el tamaño del nivel. */
    private fun textures(p: Project, level: OptLevel): Project {
        val seen = HashMap<String, String>(); val tm = HashMap<String, String>(); val keep = ArrayList<TextureAsset>()
        for (t in p.textures) { val k = "${t.image.w}x${t.image.h}|${t.bits}|${t.gen}|${t.image.px.contentHashCode()}|${t.image.px.sumOf { it.toLong() * 31 }}"; val f = seen.getOrPut(k) { t.id }; tm[t.id] = f; if (f != t.id) continue
            val max = if (t.gen == Gen.PS1) level.texPs1 else level.texPs2; val side = maxOf(t.image.w, t.image.h)
            keep.add(if (side <= max) t else { val r = max.toFloat() / side; val i = TexOps.smooth(t.image, TexOps.pow2Ceil(maxOf(8, (t.image.w * r).toInt())), TexOps.pow2Ceil(maxOf(8, (t.image.h * r).toInt()))); t.copy(image = if (t.bits < 32) TexOps.toBits(i, t.bits, true, false) else i) }) }
        val mats = p.materials.map { it.copy(textureId = it.textureId?.let { t -> tm[t] ?: t }) }; val ms = HashMap<Material, String>(); val mm = HashMap<String, String>(); for (m in mats) mm[m.id] = ms.getOrPut(m.copy(id = "", name = "")) { m.id }
        val used = keep.map { it.id }.toSet()
        return p.copy(textures = keep, materials = mats.filter { mm[it.id] == it.id }, objects = p.objects.map { o -> o.copy(materials = o.materials.mapValues { mm[it.value] ?: it.value }) }, map2d = p.map2d.copy(tiles = p.map2d.tiles.map { t -> t.copy(textureId = t.textureId?.let { tm[it] ?: it }) }, refTextureId = p.map2d.refTextureId?.let { (tm[it] ?: it).takeIf { x -> x in used } }))
    }
}
