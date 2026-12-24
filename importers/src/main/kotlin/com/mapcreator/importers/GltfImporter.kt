package com.mapcreator.importers

import com.mapcreator.core.*

/** glTF 2.0 y GLB: jerarquía de nodos, materiales de color base, colores por vértice e imágenes incrustadas o externas. */
object GltfImporter {
    fun read(name: String, files: Map<String, ByteArray>, gen: Gen, dec: ImageDecoder?): ImportResult {
        val raw = files[name]!!; var bin: ByteArray? = null; val text: String
        fun le(o: Int) = (raw[o].toInt() and 255) or ((raw[o + 1].toInt() and 255) shl 8) or ((raw[o + 2].toInt() and 255) shl 16) or ((raw[o + 3].toInt() and 255) shl 24)
        if (raw.size > 12 && le(0) == 0x46546C67) {
            if (le(4) != 2) throw ImportException("Solo se admite GLB versión 2")
            var o = 12; var js: String? = null
            while (o + 8 <= raw.size) { val n = le(o); val t = le(o + 4); if (n < 0 || o + 8 + n > raw.size) throw ImportException("GLB truncado"); if (t == 0x4E4F534A) js = String(raw, o + 8, n, Charsets.UTF_8) else if (t == 0x004E4942 && bin == null) bin = raw.copyOfRange(o + 8, o + 8 + n); o += 8 + n }
            text = js ?: throw ImportException("GLB sin datos JSON")
        } else text = String(raw, Charsets.UTF_8)
        val j = try { Json.parseObject(text.trimEnd('\u0000', ' ', '\n')) } catch (e: Json.ParseException) { throw ImportException("glTF inválido: ${e.message}") }
        j["extensionsRequired"].arr().forEach { if (it !in setOf("KHR_texture_transform", "KHR_materials_unlit", "KHR_mesh_quantization")) throw ImportException("El modelo usa la extensión «$it», que no está soportada. Exportalo sin compresión") }
        val sb = SceneBuilder(Importers.base(name).substringBeforeLast('.'), gen)
        fun uri(u: String): ByteArray = if (u.startsWith("data:")) Base64.decode(u.substringAfter(',')) else find(files, percent(u)) ?: throw ImportException("Falta el archivo «$u»: elegilo junto con el glTF")
        val buffers = j["buffers"].arr().mapIndexed { i, b -> b.obj().sn("uri")?.let { uri(it) } ?: (if (i == 0) bin else null) ?: throw ImportException("Falta un búfer de datos") }
        val views = j["bufferViews"].arr().map { it.obj() }; val acc = j["accessors"].arr().map { it.obj() }

        fun accessor(i: Int): Pair<FloatArray, Int> {
            val a = acc.getOrNull(i) ?: throw ImportException("Acceso inexistente"); if (a["sparse"] != null) sb.warnings.add("El modelo tiene datos dispersos (sparse) que se ignoraron")
            val nc = when (a.s("type")) { "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; else -> throw ImportException("Tipo de dato no admitido") }
            val ct = a.i("componentType"); val cs = when (ct) { 5120, 5121 -> 1; 5122, 5123 -> 2; 5125, 5126 -> 4; else -> throw ImportException("Tipo de dato no admitido") }; val n = a.i("count")
            val out = FloatArray(n * nc); val bv = views.getOrNull(a.i("bufferView", -1)) ?: return out to nc
            val b = buffers[bv.i("buffer")]; val st = bv.i("byteStride").let { if (it == 0) nc * cs else it }; val o0 = bv.i("byteOffset") + a.i("byteOffset"); val nm = a.b("normalized")
            if (n > 0 && (o0 < 0 || o0.toLong() + st.toLong() * (n - 1) + nc * cs > b.size)) throw ImportException("glTF con datos fuera de rango")
            fun u8(o: Int) = b[o].toInt() and 255
            for (k in 0 until n) for (c in 0 until nc) { val o = o0 + k * st + c * cs
                out[k * nc + c] = when (ct) {
                    5120 -> b[o].toFloat().let { if (nm) maxOf(it / 127f, -1f) else it }; 5121 -> u8(o).toFloat().let { if (nm) it / 255f else it }
                    5122 -> (u8(o) or (b[o + 1].toInt() shl 8)).toFloat().let { if (nm) maxOf(it / 32767f, -1f) else it }; 5123 -> (u8(o) or (u8(o + 1) shl 8)).toFloat().let { if (nm) it / 65535f else it }
                    5125 -> (u8(o) or (u8(o + 1) shl 8) or (u8(o + 2) shl 16) or (u8(o + 3) shl 24)).toFloat(); else -> java.lang.Float.intBitsToFloat(u8(o) or (u8(o + 1) shl 8) or (u8(o + 2) shl 16) or (u8(o + 3) shl 24)) } }
            return out to nc
        }

        val images = j["images"].arr().map { it.obj() }.mapIndexed { i, im ->
            val b = im.sn("uri")?.let { try { uri(it) } catch (e: ImportException) { sb.warnings.add(e.message!!); null } } ?: views.getOrNull(im.i("bufferView", -1))?.let { v -> val o = v.i("byteOffset"); buffers[v.i("buffer")].copyOfRange(o, o + v.i("byteLength")) }
            b?.let { ImageCodec.decode(it, dec) }?.let { sb.texture(im.s("name").ifEmpty { im.sn("uri")?.takeIf { u -> !u.startsWith("data:") }?.let { u -> Importers.base(percent(u)).substringBeforeLast('.') } ?: "Textura ${i + 1}" }, it) } ?: run { sb.warnings.add("No se pudo leer la imagen ${i + 1}"); null } }
        val texs = j["textures"].arr().map { images.getOrNull(it.obj().i("source", -1)) }
        val mats = j["materials"].arr().map { it.obj() }.mapIndexed { i, m ->
            val pbr = m["pbrMetallicRoughness"].obj(); val c = pbr["baseColorFactor"].arr().map { (it as? Number)?.toFloat() ?: 1f }.let { if (it.size < 4) listOf(1f, 1f, 1f, 1f) else it }
            // El factor de glTF es lineal; el editor trabaja con sRGB.
            fun s(v: Float) = (Math.pow(v.toDouble().coerceIn(0.0, 1.0), 1 / 2.2) * 255 + .5).toInt()
            val bt = pbr["baseColorTexture"].obj(); val tt = bt["extensions"].obj()["KHR_texture_transform"].obj(); val sc = tt["scale"].arr().map { (it as Number).toFloat() }; val of = tt["offset"].arr().map { (it as Number).toFloat() }
            if (tt.f("rotation") != 0f) sb.warnings.add("Se ignoró la rotación de textura de «${m.s("name")}»")
            sb.material(Material("", m.s("name").ifEmpty { "Material ${i + 1}" }, if (pbr["baseColorTexture"] != null) texs.getOrNull(bt.i("index", -1)) else null, argb((c[3] * 255).toInt(), s(c[0]), s(c[1]), s(c[2])), sc.getOrElse(0) { 1f }, sc.getOrElse(1) { 1f }, of.getOrElse(0) { 0f }, of.getOrElse(1) { 0f },
                shading = if (m["extensions"].obj()["KHR_materials_unlit"] != null) Shading.UNLIT else Shading.GOURAUD, alpha = when (m.s("alphaMode")) { "BLEND" -> AlphaMode.BLEND; "MASK" -> AlphaMode.CUTOUT; else -> AlphaMode.OPAQUE }, doubleSided = m.b("doubleSided"))) }
        var plain: String? = null

        val meshes = j["meshes"].arr().map { it.obj() }.mapIndexed { mi, mj ->
            val b = MeshBuilder(); val used = LinkedHashMap<String, String>(); var needN = false
            mj["primitives"].arr().map { it.obj() }.forEachIndexed { pi, p ->
                val mode = p.i("mode", 4); if (mode !in 4..6) { sb.warnings.add("Se ignoraron líneas o puntos"); return@forEachIndexed }
                if (p["extensions"].obj()["KHR_draco_mesh_compression"] != null) throw ImportException("El modelo usa compresión Draco, que no está soportada")
                val at = p["attributes"].obj(); val pos = accessor(at.i("POSITION", -1)).first; val n = pos.size / 3; val nr = if (at["NORMAL"] != null) accessor(at.i("NORMAL")).first else null; val uv = if (at["TEXCOORD_0"] != null) accessor(at.i("TEXCOORD_0")).first else null
                val col = if (at["COLOR_0"] != null) accessor(at.i("COLOR_0")) else null; val cScale = if (col != null && acc[at.i("COLOR_0")].i("componentType") != 5126 && !acc[at.i("COLOR_0")].b("normalized")) 1f else 255f
                if (nr == null) needN = true
                val base = b.vertexCount
                for (i in 0 until n) b.v(Vec3(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]), if (nr != null) Vec3(nr[i * 3], nr[i * 3 + 1], nr[i * 3 + 2]) else Vec3(0f, 1f, 0f), uv?.get(i * 2) ?: 0f, uv?.get(i * 2 + 1) ?: 0f,
                    col?.let { (a, k) -> argb(if (k == 4) (a[i * k + 3] * cScale).toInt() else 255, (a[i * k] * cScale).toInt(), (a[i * k + 1] * cScale).toInt(), (a[i * k + 2] * cScale).toInt()) })
                val ix = if (p["indices"] != null) accessor(p.i("indices")).first.let { f -> IntArray(f.size) { f[it].toInt() } } else IntArray(n) { it }
                if (ix.any { it < 0 || it >= n }) throw ImportException("glTF con índices fuera de rango")
                val mid = mats.getOrNull(p.i("material", -1)) ?: plain ?: sb.material(Material("", "Importado", color = rgb(200, 200, 200))).also { plain = it }
                val slot = "m$pi"; used[slot] = mid
                when (mode) { 4 -> for (k in 0..ix.size - 3 step 3) b.idx(slot, base + ix[k], base + ix[k + 1], base + ix[k + 2])
                    5 -> for (k in 0..ix.size - 3) if (k % 2 == 0) b.idx(slot, base + ix[k], base + ix[k + 1], base + ix[k + 2]) else b.idx(slot, base + ix[k + 1], base + ix[k], base + ix[k + 2])
                    else -> for (k in 1..ix.size - 2) b.idx(slot, base + ix[0], base + ix[k], base + ix[k + 1]) }
            }
            Triple(mj.s("name").ifEmpty { "Malla ${mi + 1}" }, b.build().let { if (needN) MeshOps.recomputeNormals(it, if (gen == Gen.PS1) 0f else 40f) else it }, used as Map<String, String>) }

        val nodes = j["nodes"].arr().map { it.obj() }
        if (j["skins"].arr().isNotEmpty()) sb.warnings.add("Se importó la pose base: los esqueletos y animaciones no se usan en escenarios")
        fun local(n: Map<String, Any?>): FloatArray {
            val m = n["matrix"].arr(); if (m.size == 16) return FloatArray(16) { (m[it] as Number).toFloat() }
            val s = n.v3("scale", Vec3.ONE); val t = n.v3("translation"); val q = n["rotation"].arr().map { (it as Number).toFloat() }.let { if (it.size == 4) it else listOf(0f, 0f, 0f, 1f) }; val (x, y, z, w) = q
            return floatArrayOf((1 - 2 * (y * y + z * z)) * s.x, 2 * (x * y + w * z) * s.x, 2 * (x * z - w * y) * s.x, 0f, 2 * (x * y - w * z) * s.y, (1 - 2 * (x * x + z * z)) * s.y, 2 * (y * z + w * x) * s.y, 0f, 2 * (x * z + w * y) * s.z, 2 * (y * z - w * x) * s.z, (1 - 2 * (x * x + y * y)) * s.z, 0f, t.x, t.y, t.z, 1f)
        }
        fun visit(i: Int, parent: FloatArray, depth: Int) { val n = nodes.getOrNull(i) ?: return; if (depth > 100) throw ImportException("Jerarquía de nodos inválida"); val m = Mat4.mul(parent, local(n))
            if (n["mesh"] != null) meshes.getOrNull(n.i("mesh"))?.let { (nm, mesh, used) -> if (mesh.triCount > 0) sb.obj(n.s("name").ifEmpty { nm }, mesh, used, m) }
            for (c in n["children"].arr()) visit((c as Number).toInt(), m, depth + 1) }
        val roots = j["scenes"].arr().getOrNull(j.i("scene")).obj()["nodes"].arr().map { (it as Number).toInt() }.ifEmpty { val ch = nodes.flatMap { it["children"].arr() }.map { (it as Number).toInt() }.toSet(); nodes.indices.filter { it !in ch } }
        if (nodes.isEmpty()) meshes.forEach { sb.obj(it.first, it.second, it.third) } else roots.forEach { visit(it, Mat4.identity(), 0) }
        return sb.result()
    }
    private fun percent(s: String): String = try { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { s }
}

internal object Base64 {
    private const val A = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    fun decode(s: String): ByteArray { val o = java.io.ByteArrayOutputStream(s.length * 3 / 4); var b = 0; var n = 0
        for (c in s) { val v = A.indexOf(c); if (v < 0) continue; b = (b shl 6) or v; n += 6; if (n >= 8) { n -= 8; o.write((b shr n) and 255) } }
        return o.toByteArray() }
}
