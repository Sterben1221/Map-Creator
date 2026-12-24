package com.mapcreator.importers

import com.mapcreator.core.*

/** OBJ + MTL: polígonos de cualquier cantidad de lados, índices negativos, color por vértice y texturas map_Kd. */
object ObjImporter {
    private class Group(val name: String) { val b = MeshBuilder(); val cache = HashMap<String, Int>(); val slots = LinkedHashSet<String>() }

    fun read(name: String, files: Map<String, ByteArray>, gen: Gen, dec: ImageDecoder?): ImportResult {
        val sb = SceneBuilder(Importers.base(name).substringBeforeLast('.'), gen)
        val v = FloatList(1024); val vc = IntList(); var hasCol = false; val vt = FloatList(1024); val vn = FloatList(1024); val mats = HashMap<String, String>(); val groups = ArrayList<Group>()
        var cur = Group(sb.let { Importers.base(name).substringBeforeLast('.') }); groups.add(cur); var mat = ""; var noNormals = false; var hasO = false
        fun idx(s: String, n: Int): Int { val i = s.toIntOrNull() ?: throw ImportException("OBJ con índices inválidos"); val r = if (i < 0) n + i else i - 1; if (r !in 0 until n) throw ImportException("OBJ con índices fuera de rango"); return r }
        var carry = ""
        String(files[name]!!, Charsets.UTF_8).lineSequence().forEach { raw ->
            val line = (carry + raw.substringBefore('#')).trim(); carry = ""
            if (line.endsWith("\\")) { carry = line.dropLast(1) + " "; return@forEach }
            if (line.isEmpty()) return@forEach
            val t = line.split(' ', '\t').filter { it.isNotEmpty() }
            fun f(i: Int) = t.getOrNull(i)?.toFloatOrNull() ?: 0f
            when (t[0]) {
                "v" -> { v.add(f(1)); v.add(f(2)); v.add(f(3)); if (t.size >= 7) { hasCol = true; vc.add(rgb((f(4) * 255).toInt(), (f(5) * 255).toInt(), (f(6) * 255).toInt())) } else vc.add(-1) }
                "vt" -> { vt.add(f(1)); vt.add(1f - f(2)) }
                "vn" -> { vn.add(f(1)); vn.add(f(2)); vn.add(f(3)) }
                "o", "g" -> { if (t[0] == "o") hasO = true; if (t[0] == "o" || !hasO) { cur = Group(line.substring(1).trim().ifEmpty { "Objeto ${groups.size}" }); groups.add(cur) } }
                "usemtl" -> mat = line.substring(6).trim()
                "mtllib" -> { val ref = line.substring(6).trim(); val b = find(files, ref); if (b == null) sb.warnings.add("Falta el archivo de materiales «$ref»: elegilo junto con el OBJ") else mtl(String(b, Charsets.UTF_8), files, sb, mats, dec) }
                "f" -> {
                    val c = IntArray(t.size - 1) { k ->
                        val key = t[k + 1]
                        cur.cache.getOrPut(if (vn.size == 0) key else key) {
                            val q = key.split('/'); val vi = idx(q[0], v.size / 3); val ti = q.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { idx(it, vt.size / 2) }; val ni = q.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { idx(it, vn.size / 3) }
                            if (ni == null) noNormals = true
                            cur.b.v(Vec3(v.a[vi * 3], v.a[vi * 3 + 1], v.a[vi * 3 + 2]), if (ni != null) Vec3(vn.a[ni * 3], vn.a[ni * 3 + 1], vn.a[ni * 3 + 2]) else Vec3(0f, 1f, 0f), if (ti != null) vt.a[ti * 2] else 0f, if (ti != null) vt.a[ti * 2 + 1] else 0f, if (hasCol) vc.a[vi] else null)
                        } }
                    val slot = mat.ifEmpty { "principal" }; cur.slots.add(slot)
                    for (k in 1 until c.size - 1) cur.b.idx(slot, c[0], c[k], c[k + 1])
                }
            }
        }
        for (g in groups) { if (g.b.vertexCount == 0) continue
            var m = g.b.build(); if (noNormals) m = MeshOps.recomputeNormals(m, if (gen == Gen.PS1) 0f else 40f)
            val used = LinkedHashMap<String, String>()
            for (s in g.slots) used[s] = mats.getOrPut(s) { sb.material(Material("", if (s == "principal") "Importado" else s, color = rgb(200, 200, 200))) }
            sb.obj(g.name, m, used) }
        return sb.result()
    }

    private fun mtl(text: String, files: Map<String, ByteArray>, sb: SceneBuilder, out: HashMap<String, String>, dec: ImageDecoder?) {
        val texs = HashMap<String, String?>(); var m: Material? = null
        fun flush() { m?.let { out[it.name] = sb.material(it) }; m = null }
        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim(); val t = line.split(' ', '\t').filter { it.isNotEmpty() }; if (t.isEmpty()) continue
            fun f(i: Int) = t.getOrNull(i)?.toFloatOrNull() ?: 0f
            when (t[0]) {
                "newmtl" -> { flush(); m = Material("", line.substring(6).trim()) }
                "Kd" -> m = m?.let { it.copy(color = argb(it.color.ca, (f(1) * 255).toInt(), (f(2) * 255).toInt(), (f(3) * 255).toInt())) }
                "d", "Tr" -> { val a = if (t[0] == "d") f(1) else 1 - f(1); if (a < .99f) m = m?.let { it.copy(color = (it.color and 0xFFFFFF) or ((a * 255).toInt().coerceIn(0, 255) shl 24), alpha = AlphaMode.BLEND) } }
                "illum" -> if (t.getOrNull(1) == "0") m = m?.copy(shading = Shading.UNLIT)
                "map_Kd" -> {
                    var i = 1; var su = 1f; var sv = 1f; var ou = 0f; var ov = 0f
                    while (i < t.size && t[i].startsWith("-")) { val op = t[i++]; val a = ArrayList<Float>(); while (i < t.size && a.size < 3 && t[i].toFloatOrNull() != null) a.add(t[i++].toFloat()); if (a.isEmpty()) i++; if (op == "-s") { su = a.getOrElse(0) { 1f }; sv = a.getOrElse(1) { 1f } }; if (op == "-o") { ou = a.getOrElse(0) { 0f }; ov = a.getOrElse(1) { 0f } } }
                    val ref = t.drop(i).joinToString(" ")
                    val id = texs.getOrPut(ref) { val b = find(files, ref)
                        if (b == null) { sb.warnings.add("Falta la textura «${Importers.base(ref)}»"); null }
                        else if (Tim.isTim(b)) { val tim = Tim.read(b); sb.texture(Importers.base(ref).substringBeforeLast('.'), tim.image(0), if (tim.bpp == 24) 32 else tim.bpp) }
                        else ImageCodec.decode(b, dec)?.let { sb.texture(Importers.base(ref).substringBeforeLast('.'), it) } ?: run { sb.warnings.add("No se pudo leer la textura «$ref»"); null } }
                    if (id != null) { val img = sb.textures.first { it.id == id }.image; m = m?.let { it.copy(textureId = id, repeatU = su, repeatV = sv, offsetU = ou, offsetV = 1 - sv - ov, alpha = if (it.alpha == AlphaMode.OPAQUE && img.hasAlpha) AlphaMode.CUTOUT else it.alpha).let { x -> if (sv == 1f) x.copy(offsetV = -ov) else x } } }
                }
            }
        }
        flush()
    }
}
