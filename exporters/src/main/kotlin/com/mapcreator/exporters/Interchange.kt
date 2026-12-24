package com.mapcreator.exporters

import com.mapcreator.core.*
import com.mapcreator.textures.TexOps
import java.util.Locale

private fun n(v: Float): String = if (v == 0f) "0" else String.format(Locale.US, "%.6f", v).trimEnd('0').trimEnd('.')

/** Wavefront OBJ + MTL + imágenes. Geometría en coordenadas de mundo, un objeto "o" por elemento. */
object ObjExporter : MapExporter {
    override val id = "obj"; override val title = "OBJ + MTL"; override val description = "Geometría, materiales y texturas para editores 3D"
    override fun export(p: Project, o: ExportOptions): ExportResult = write(p, o, "escena", "texturas/")

    fun write(p: Project, o: ExportOptions, base: String, texDir: String): ExportResult {
        val l = Bake.objects(p, o); val mn = Names(); val tn = Names(); val on = Names(); val k = o.unitsPerMeter ?: 1f; val sb = StringBuilder("# PS1 & PS2 MAP CREATOR\nmtllib $base.mtl\n"); var base0 = 1; var plain = false
        for (ob in l) { sb.append("o ${on.of(ob.id, ob.name)}\n")
            for (part in Bake.parts(p, ob)) { val m = MeshOps.transform(part.mesh, ob.matrix)
                for (i in 0 until m.vertexCount) { sb.append("v ${n(m.pos[i * 3] * k)} ${n(m.pos[i * 3 + 1] * k)} ${n(m.pos[i * 3 + 2] * k)}"); m.col?.let { sb.append(" ${n(it[i].cr / 255f)} ${n(it[i].cg / 255f)} ${n(it[i].cb / 255f)}") }; sb.append('\n') }
                for (i in 0 until m.vertexCount) sb.append("vt ${n(m.uv[i * 2])} ${n(1 - m.uv[i * 2 + 1])}\n")
                for (i in 0 until m.vertexCount) sb.append("vn ${n(m.nrm[i * 3])} ${n(m.nrm[i * 3 + 1])} ${n(m.nrm[i * 3 + 2])}\n")
                if (part.material == null) plain = true
                sb.append("usemtl ${part.material?.let { mn.of(it.id, it.name) } ?: "sin_material"}\n")
                val f = MeshOps.flat(m); for (t in f.indices step 3) { sb.append('f'); for (c in 0..2) { val i = f[t + c] + base0; sb.append(" $i/$i/$i") }; sb.append('\n') }
                base0 += m.vertexCount } }
        val files = LinkedHashMap<String, ByteArray>(); files["$base.obj"] = sb.toString().toByteArray()
        val mt = StringBuilder("# PS1 & PS2 MAP CREATOR\n"); if (plain) mt.append("newmtl sin_material\nKd 0.8 0.8 0.8\n\n")
        for (m in Bake.usedMaterials(p, l)) { mt.append("newmtl ${mn.of(m.id, m.name)}\nKd ${n(m.color.cr / 255f)} ${n(m.color.cg / 255f)} ${n(m.color.cb / 255f)}\nillum ${if (m.shading == Shading.UNLIT) 0 else 1}\n"); if (m.alpha == AlphaMode.BLEND) mt.append("d ${n(m.color.ca / 255f)}\n")
            m.textureId?.let { p.textureMap[it] }?.let { t -> val f = "$texDir${tn.of(t.id, t.name)}.${o.image.ext}"; mt.append("map_Kd $f\n"); if (m.alpha == AlphaMode.CUTOUT && o.image == ImageFormat.PNG) mt.append("map_d $f\n"); if (f !in files) files[f] = Bake.image(t.image, o.image) }; mt.append('\n') }
        files["$base.mtl"] = mt.toString().toByteArray()
        return ExportResult(files, if (o.image == ImageFormat.BMP && Bake.usedTextures(p, l).any { it.image.hasAlpha }) listOf("BMP no guarda transparencia: esas zonas se escribieron en magenta (255, 0, 255)") else emptyList())
    }
}

/** glTF 2.0 (JSON + BIN + imágenes) o GLB (todo en un archivo). Conserva la jerarquía de grupos y comparte mallas repetidas. */
class GltfExporter(private val glb: Boolean) : MapExporter {
    override val id = if (glb) "glb" else "gltf"; override val title = if (glb) "GLB" else "glTF"; override val description = if (glb) "Un solo archivo con modelos, materiales y texturas" else "JSON, datos binarios e imágenes por separado"
    override fun export(p: Project, o: ExportOptions): ExportResult {
        val l = Bake.objects(p, o); val bin = java.io.ByteArrayOutputStream(); val views = ArrayList<Any>(); val acc = ArrayList<Any>(); val files = LinkedHashMap<String, ByteArray>()
        fun view(b: ByteArray, target: Int?): Int { while (bin.size() % 4 != 0) bin.write(0); val off = bin.size(); bin.write(b); views.add(linkedMapOf<String, Any?>("buffer" to 0, "byteOffset" to off, "byteLength" to b.size).also { if (target != null) it["target"] = target }); return views.size - 1 }
        fun floats(f: FloatArray): ByteArray { val b = java.nio.ByteBuffer.allocate(f.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN); for (x in f) b.putFloat(x); return b.array() }
        fun accF(f: FloatArray, type: String, nc: Int, mm: Boolean = false): Int { val a = linkedMapOf<String, Any?>("bufferView" to view(floats(f), 34962), "componentType" to 5126, "count" to f.size / nc, "type" to type)
            if (mm) { a["min"] = (0 until nc).map { c -> (c until f.size step nc).minOf { f[it] } }; a["max"] = (0 until nc).map { c -> (c until f.size step nc).maxOf { f[it] } } }; acc.add(a); return acc.size - 1 }
        val mats = Bake.usedMaterials(p, l); val texs = Bake.usedTextures(p, l); val mi = mats.withIndex().associate { it.value.id to it.index }; val ti = texs.withIndex().associate { it.value.id to it.index }; val tn = Names()
        val images = texs.map { t -> val png = Png.encode(t.image); if (glb) linkedMapOf("name" to t.name, "mimeType" to "image/png", "bufferView" to view(png, null)) else { val f = "texturas/${tn.of(t.id, t.name)}.png"; files[f] = png; linkedMapOf<String, Any?>("name" to t.name, "uri" to f) } }
        fun lin(v: Int) = Math.pow(v / 255.0, 2.2)
        val meshes = ArrayList<Any>(); val cache = HashMap<String, Int>(); val nodes = ArrayList<LinkedHashMap<String, Any?>>(); val roots = ArrayList<Int>(); val k = o.unitsPerMeter ?: 1f
        for (ob in l) {
            val key = ob.meshId + "|" + ob.materials.entries.sortedBy { it.key }.joinToString()
            val m = cache.getOrPut(key) {
                meshes.add(linkedMapOf("name" to ob.name, "primitives" to Bake.parts(p, ob).map { q -> val me = q.mesh
                    val at = linkedMapOf<String, Any?>("POSITION" to accF(me.pos, "VEC3", 3, true), "NORMAL" to accF(me.nrm, "VEC3", 3), "TEXCOORD_0" to accF(me.uv, "VEC2", 2))
                    me.col?.let { c -> at["COLOR_0"] = accF(FloatArray(c.size * 4) { i -> val x = c[i / 4]; when (i % 4) { 0 -> lin(x.cr).toFloat(); 1 -> lin(x.cg).toFloat(); 2 -> lin(x.cb).toFloat(); else -> x.ca / 255f } }, "VEC4", 4) }
                    val ix = MeshOps.flat(me); val ib = java.nio.ByteBuffer.allocate(ix.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN); for (x in ix) ib.putInt(x)
                    acc.add(linkedMapOf("bufferView" to view(ib.array(), 34963), "componentType" to 5125, "count" to ix.size, "type" to "SCALAR"))
                    linkedMapOf<String, Any?>("attributes" to at, "indices" to acc.size - 1, "mode" to 4).also { r -> q.material?.let { r["material"] = mi[it.id] } } })); meshes.size - 1 }
            nodes.add(linkedMapOf("name" to ob.name, "mesh" to m, "matrix" to ob.matrix.toList(), "extras" to linkedMapOf("category" to ob.category, "role" to ob.role.name, "space" to ob.space.name, "gen" to ob.gen.name, "layer" to p.layerMap[ob.layerId]?.name)))
        }
        val byG = l.withIndex().filter { it.value.groupId != null }.groupBy { it.value.groupId!! }
        l.forEachIndexed { i, ob -> if (ob.groupId == null) roots.add(i) }
        for ((g, c) in byG) { nodes.add(linkedMapOf("name" to (p.groups[g] ?: p.rooms.firstOrNull { it.id == g }?.name ?: "Grupo"), "children" to c.map { it.index })); roots.add(nodes.size - 1) }
        if (k != 1f) { nodes.add(linkedMapOf("name" to "escala", "scale" to listOf(k, k, k), "children" to roots.toList())); roots.clear(); roots.add(nodes.size - 1) }
        val unlit = mats.any { it.shading == Shading.UNLIT }
        val j = linkedMapOf<String, Any?>("asset" to linkedMapOf("version" to "2.0", "generator" to "PS1 & PS2 MAP CREATOR"))
        if (unlit) j["extensionsUsed"] = listOf("KHR_materials_unlit")
        j["scene"] = 0; j["scenes"] = listOf(linkedMapOf<String, Any?>("name" to p.name).also { if (roots.isNotEmpty()) it["nodes"] = roots })
        if (nodes.isNotEmpty()) { j["nodes"] = nodes; j["meshes"] = meshes }
        if (mats.isNotEmpty()) j["materials"] = mats.map { m -> val pbr = linkedMapOf<String, Any?>("baseColorFactor" to listOf(lin(m.color.cr), lin(m.color.cg), lin(m.color.cb), m.color.ca / 255.0), "metallicFactor" to 0, "roughnessFactor" to 1); m.textureId?.let { ti[it] }?.let { pbr["baseColorTexture"] = linkedMapOf("index" to it) }
            linkedMapOf<String, Any?>("name" to m.name, "pbrMetallicRoughness" to pbr, "doubleSided" to m.doubleSided).also { r -> if (m.alpha != AlphaMode.OPAQUE) r["alphaMode"] = if (m.alpha == AlphaMode.BLEND) "BLEND" else "MASK"; if (m.shading == Shading.UNLIT) r["extensions"] = linkedMapOf("KHR_materials_unlit" to emptyMap<String, Any>()) } }
        if (images.isNotEmpty()) { j["samplers"] = listOf(linkedMapOf("magFilter" to 9728, "minFilter" to 9728), linkedMapOf("magFilter" to 9729, "minFilter" to 9987)); j["textures"] = texs.mapIndexed { i, t -> linkedMapOf("source" to i, "sampler" to if (t.gen == Gen.PS1) 0 else 1) }; j["images"] = images }
        while (bin.size() % 4 != 0) bin.write(0)
        if (bin.size() > 0) { val bf = linkedMapOf<String, Any?>("byteLength" to bin.size()); if (!glb) bf["uri"] = "escena.bin"; j["buffers"] = listOf(bf); j["bufferViews"] = views; j["accessors"] = acc }
        val text = Json.write(j, !glb).toByteArray(Charsets.UTF_8)
        if (!glb) { files["escena.gltf"] = text; files["escena.bin"] = bin.toByteArray(); return ExportResult(files, emptyList()) }
        val pad = (4 - text.size % 4) % 4; val b = java.nio.ByteBuffer.allocate(12 + 8 + text.size + pad + if (bin.size() > 0) 8 + bin.size() else 0).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x46546C67).putInt(2).putInt(b.capacity()).putInt(text.size + pad).putInt(0x4E4F534A).put(text); repeat(pad) { b.put(0x20) }
        if (bin.size() > 0) b.putInt(bin.size()).putInt(0x004E4942).put(bin.toByteArray())
        files["escena.glb"] = b.array(); return ExportResult(files, emptyList())
    }
}

/** Formato intermedio propio MCSCENE (docs/EXPORTACION.md): todo el escenario en JSON para escribir conversores a cualquier motor. */
object SceneJsonExporter : MapExporter {
    const val VERSION = 1
    override val id = "json"; override val title = "Escena JSON (MCSCENE)"; override val description = "Formato intermedio documentado: geometría, objetos, colisiones, apariciones y datos del nivel"
    override fun export(p: Project, o: ExportOptions): ExportResult { val files = LinkedHashMap<String, ByteArray>(); val tn = Names(); files["escena.json"] = Json.write(build(p, o, tn, "texturas/"), true).toByteArray(Charsets.UTF_8)
        for (t in Bake.usedTextures(p, Bake.objects(p, o))) files["texturas/${tn.of(t.id, t.name)}.${o.image.ext}"] = Bake.image(t.image, o.image); return ExportResult(files, emptyList()) }

    fun build(p: Project, o: ExportOptions, tn: Names, texDir: String, geometry: Boolean = true): Map<String, Any?> {
        val l = Bake.objects(p, o); val meshIds = l.flatMap { x -> listOf(x.meshId) + x.lods.map { it.meshId } }.toSet() + p.collisions.mapNotNull { it.meshId }
        val r = linkedMapOf<String, Any?>("format" to "mcscene", "version" to VERSION, "name" to p.name, "platform" to p.platform.name, "mapType" to p.mapType.name,
            "coordinates" to linkedMapOf("up" to "+Y", "handedness" to "right", "units" to "meters", "winding" to "counterclockwise", "uvOrigin" to "top-left", "rotationOrder" to "Y*X*Z degrees"),
            "environment" to p.settings.run { linkedMapOf("ambient" to hex(ambient), "sunColor" to hex(sunColor), "sunDirection" to sunDir().json(), "sky" to hex(sky), "fog" to if (fog) linkedMapOf("color" to hex(fogColor), "near" to fogNear, "far" to fogFar) else null) },
            "layers" to p.layers.map { linkedMapOf("id" to it.id, "name" to it.name, "visible" to it.visible) },
            "textures" to Bake.usedTextures(p, l).map { linkedMapOf("id" to it.id, "name" to it.name, "file" to "$texDir${tn.of(it.id, it.name)}.${o.image.ext}", "width" to it.image.w, "height" to it.image.h, "bits" to it.bits, "gen" to it.gen.name) },
            "materials" to Bake.usedMaterials(p, l).map { ProjectFile.material(it).also { m -> m["color"] = hex(it.color) } })
        if (geometry) r["meshes"] = p.meshes.filter { it.id in meshIds }.map { a -> val m = a.mesh; linkedMapOf("id" to a.id, "name" to a.name, "gen" to a.gen.name, "positions" to m.pos, "normals" to m.nrm, "uvs" to m.uv, "colors" to m.col?.map { hex(it) }, "parts" to m.parts.map { linkedMapOf("slot" to it.slot, "indices" to it.idx) }) }
        r["objects"] = l.map { x -> val b = p.bounds(x)!!; linkedMapOf("id" to x.id, "name" to x.name, "mesh" to x.meshId, "category" to x.category, "role" to x.role.name, "space" to x.space.name, "layer" to x.layerId, "group" to x.groupId, "gen" to x.gen.name, "position" to x.pos.json(), "rotation" to x.rot.json(), "scale" to x.scale.json(), "matrix" to x.matrix,
            "materials" to p.meshOf(x)!!.parts.associate { it.slot to p.materialOf(x, it.slot)?.id }, "lods" to x.lods.map { linkedMapOf("mesh" to it.meshId, "distance" to it.distance) }, "bounds" to linkedMapOf("min" to b.min.json(), "max" to b.max.json())) }
        r["groups"] = p.groups; r["collisions"] = p.collisions.map { ProjectFile.collision(it) }; r["markers"] = p.markers.map { m -> ProjectFile.marker(m).also { it["color"] = hex(m.color) } }
        r["rooms"] = p.rooms.map { q -> linkedMapOf("id" to q.id, "name" to q.name, "position" to q.pos.json(), "size" to listOf(q.w, q.h, q.d), "corridor" to q.corridor, "doors" to q.doors.map { linkedMapOf("side" to it.side.name, "offset" to it.offset, "width" to it.width, "height" to it.height) }) }
        r["connections"] = p.links.map { listOf(it.a, it.b) }
        r["map2d"] = Map2DExporter.json(p)
        return r
    }
    fun hex(c: Int) = "#" + Integer.toHexString(c).padStart(8, '0')
}

/** Mapa 2D: imagen compuesta, CSV por capa, colisiones, tiles y JSON. */
object Map2DExporter : MapExporter {
    override val id = "map2d"; override val title = "Mapa 2D"; override val description = "Imagen, tiles, capas en CSV y colisiones de la cuadrícula"
    fun json(p: Project) = p.map2d.run { linkedMapOf("width" to w, "height" to h, "cellSize" to cell, "tiles" to tiles.map { linkedMapOf("id" to it.id, "name" to it.name, "color" to SceneJsonExporter.hex(it.color), "height" to it.height, "texture" to it.textureId) },
        "layers" to layers.map { linkedMapOf("name" to it.name, "visible" to it.visible, "cells" to it.cells) }, "collision" to IntArray(collision.size) { collision[it].toInt() }, "collisionLegend" to listOf("NONE") + CollisionKind.entries.map { it.name }) }
    override fun export(p: Project, o: ExportOptions): ExportResult {
        val m = p.map2d; val f = LinkedHashMap<String, ByteArray>(); val nm = Names()
        f["mapa2d.json"] = Json.write(json(p), true).toByteArray(Charsets.UTF_8); f["mapa2d.${o.image.ext}"] = Bake.image(com.mapcreator.map.TileOps.render(p, 32), o.image)
        fun csv(g: (Int) -> Int) = (0 until m.h).joinToString("\n", postfix = "\n") { y -> (0 until m.w).joinToString(",") { x -> g(y * m.w + x).toString() } }.toByteArray()
        m.layers.forEachIndexed { i, l -> f["capas/${i}_${nm.of(l.id, l.name)}.csv"] = csv { l.cells[it] } }; f["capas/colision.csv"] = csv { m.collision[it].toInt() }
        for (t in m.tiles) t.textureId?.let { p.textureMap[it] }?.let { f["tiles/${t.id}_${safe(t.name)}.${o.image.ext}"] = Bake.image(it.image, o.image) }
        return ExportResult(f, emptyList())
    }
}
