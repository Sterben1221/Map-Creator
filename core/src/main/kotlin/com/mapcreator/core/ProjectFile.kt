package com.mapcreator.core

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Lectura y escritura del formato .mcproj (ver docs/FORMATO_PROYECTO.md). */
object ProjectFile {
    const val FORMAT = "mcproj"
    const val VERSION = 1
    const val EXT = "mcproj"
    /** Tope de datos descomprimidos: evita que un ZIP dañado o malicioso agote la memoria. */
    const val MAX_BYTES = 256L * 1024 * 1024

    class FormatException(msg: String) : Exception(msg)

    fun write(p: Project, out: OutputStream) {
        val z = ZipOutputStream(out)
        fun entry(name: String, b: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(b); z.closeEntry() }
        entry("project.json", Json.write(toJson(p), true).toByteArray(Charsets.UTF_8))
        for (m in p.meshes) entry("meshes/${m.id}.bin", meshBytes(m.mesh))
        for (t in p.textures) entry("textures/${t.id}.png", Png.encode(t.image))
        z.finish(); z.flush()
    }

    fun bytes(p: Project): ByteArray = ByteArrayOutputStream().also { write(p, it) }.toByteArray()
    fun read(b: ByteArray): Project = read(b.inputStream())

    fun read(input: InputStream): Project {
        val files = unzip(input)
        val js = files["project.json"] ?: throw FormatException("El archivo no contiene project.json: no es un proyecto de esta aplicación.")
        val j = try { Json.parseObject(String(js, Charsets.UTF_8)) } catch (e: Json.ParseException) { throw FormatException("project.json está dañado: ${e.message}") }
        if (j.s("format") != FORMAT) throw FormatException("Formato de proyecto desconocido.")
        val ver = j.i("version")
        if (ver > VERSION) throw FormatException("El proyecto usa la versión $ver y esta aplicación admite hasta la $VERSION. Actualizá la aplicación.")
        if (ver < 1) throw FormatException("Versión de proyecto inválida.")
        return fromJson(j, files)
    }

    /** Lee un ZIP completo a memoria con límite de tamaño. */
    fun unzip(input: InputStream): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>(); var total = 0L
        val z = ZipInputStream(input); val buf = ByteArray(16384)
        while (true) {
            val e = z.nextEntry ?: break
            if (e.isDirectory) continue
            val bo = ByteArrayOutputStream()
            while (true) { val n = z.read(buf); if (n < 0) break; total += n; if (total > MAX_BYTES) throw FormatException("El archivo es demasiado grande."); bo.write(buf, 0, n) }
            out[e.name] = bo.toByteArray()
        }
        return out
    }

    // ---- Mallas: "MSH1", enteros y floats en orden big-endian (DataOutputStream) ----

    fun meshBytes(m: Mesh): ByteArray {
        val bo = ByteArrayOutputStream(); val d = DataOutputStream(bo)
        d.writeBytes("MSH1"); d.writeInt(m.vertexCount); d.writeInt(if (m.col != null) 1 else 0); d.writeInt(m.parts.size)
        for (f in m.pos) d.writeFloat(f)
        for (f in m.uv) d.writeFloat(f)
        for (f in m.nrm) d.writeFloat(f)
        m.col?.forEach { d.writeInt(it) }
        for (p in m.parts) { d.writeUTF(p.slot); d.writeInt(p.idx.size); for (i in p.idx) d.writeInt(i) }
        d.flush(); return bo.toByteArray()
    }

    fun meshFrom(b: ByteArray): Mesh {
        val d = DataInputStream(b.inputStream())
        val magic = ByteArray(4); d.readFully(magic)
        if (String(magic, Charsets.US_ASCII) != "MSH1") throw FormatException("Malla con cabecera inválida")
        val n = d.readInt(); val hasCol = d.readInt() == 1; val np = d.readInt()
        if (n < 0 || n.toLong() * 32 > b.size || np < 0 || np > 4096) throw FormatException("Malla dañada")
        val pos = FloatArray(n * 3) { d.readFloat() }; val uv = FloatArray(n * 2) { d.readFloat() }; val nrm = FloatArray(n * 3) { d.readFloat() }
        val col = if (hasCol) IntArray(n) { d.readInt() } else null
        val parts = List(np) { val s = d.readUTF(); val c = d.readInt(); if (c < 0 || c.toLong() * 4 > b.size) throw FormatException("Malla dañada"); MeshPart(s, IntArray(c) { d.readInt() }) }
        val m = Mesh(pos, uv, nrm, col, parts)
        m.validate()?.let { throw FormatException("Malla dañada: $it") }
        return m
    }

    // ---- JSON ----

    private inline fun <reified E : Enum<E>> en(s: String?, d: E): E = enumValues<E>().firstOrNull { it.name == s } ?: d

    fun toJson(p: Project): Map<String, Any?> = linkedMapOf(
        "format" to FORMAT, "version" to VERSION, "id" to p.id, "name" to p.name, "platform" to p.platform.name, "mapType" to p.mapType.name,
        "created" to p.created, "modified" to p.modified,
        "settings" to p.settings.run { linkedMapOf("ambient" to ambient, "sunColor" to sunColor, "sunYaw" to sunYaw, "sunPitch" to sunPitch, "sky" to sky,
            "fog" to fog, "fogColor" to fogColor, "fogNear" to fogNear, "fogFar" to fogFar, "snapVertices" to snapVertices, "affineTextures" to affineTextures,
            "lowRes" to lowRes, "dither" to dither, "snapStrength" to snapStrength, "gridSize" to gridSize, "triBudget" to triBudget) },
        "layers" to p.layers.map { linkedMapOf("id" to it.id, "name" to it.name, "visible" to it.visible, "locked" to it.locked) },
        "meshes" to p.meshes.map { linkedMapOf("id" to it.id, "name" to it.name, "gen" to it.gen.name, "file" to "meshes/${it.id}.bin", "triangles" to it.mesh.triCount) },
        "textures" to p.textures.map { linkedMapOf("id" to it.id, "name" to it.name, "gen" to it.gen.name, "bits" to it.bits, "file" to "textures/${it.id}.png", "width" to it.image.w, "height" to it.image.h) },
        "materials" to p.materials.map { material(it) },
        "objects" to p.objects.map { o -> linkedMapOf("id" to o.id, "name" to o.name, "mesh" to o.meshId, "category" to o.category, "pos" to o.pos.json(), "rot" to o.rot.json(), "scale" to o.scale.json(),
            "layer" to o.layerId, "group" to o.groupId, "materials" to o.materials, "visible" to o.visible, "locked" to o.locked, "gen" to o.gen.name, "role" to o.role.name, "space" to o.space.name,
            "prim" to o.prim?.let { linkedMapOf("kind" to it.kind.name, "w" to it.w, "h" to it.h, "d" to it.d, "seg" to it.seg, "extra" to it.extra) },
            "lods" to o.lods.map { linkedMapOf("mesh" to it.meshId, "distance" to it.distance) }) },
        "collisions" to p.collisions.map { collision(it) },
        "markers" to p.markers.map { marker(it) },
        "rooms" to p.rooms.map { r -> linkedMapOf("id" to r.id, "name" to r.name, "pos" to r.pos.json(), "w" to r.w, "h" to r.h, "d" to r.d, "ceiling" to r.ceiling, "corridor" to r.corridor,
            "doors" to r.doors.map { linkedMapOf("side" to it.side.name, "offset" to it.offset, "width" to it.width, "height" to it.height) }) },
        "links" to p.links.map { linkedMapOf("a" to it.a, "b" to it.b) },
        "groups" to p.groups,
        "map2d" to p.map2d.run { linkedMapOf("w" to w, "h" to h, "cell" to cell, "gridColor" to gridColor, "refTexture" to refTextureId, "refOpacity" to refOpacity,
            "tiles" to tiles.map { linkedMapOf("id" to it.id, "name" to it.name, "color" to it.color, "texture" to it.textureId, "height" to it.height) },
            "layers" to layers.map { linkedMapOf("id" to it.id, "name" to it.name, "visible" to it.visible, "locked" to it.locked, "opacity" to it.opacity, "cells" to it.cells) },
            "collision" to IntArray(collision.size) { collision[it].toInt() }) })

    fun material(m: Material) = linkedMapOf<String, Any?>("id" to m.id, "name" to m.name, "texture" to m.textureId, "color" to m.color, "repeatU" to m.repeatU, "repeatV" to m.repeatV,
        "offsetU" to m.offsetU, "offsetV" to m.offsetV, "rotation" to m.rotation, "shading" to m.shading.name, "alpha" to m.alpha.name, "doubleSided" to m.doubleSided, "gen" to m.gen.name)
    fun collision(c: Collision) = linkedMapOf<String, Any?>("id" to c.id, "name" to c.name, "shape" to c.shape.name, "kind" to c.kind.name, "pos" to c.pos.json(), "size" to c.size.json(), "rotY" to c.rotY,
        "mesh" to c.meshId, "object" to c.objectId, "value" to c.value, "event" to c.event)
    fun marker(m: Marker) = linkedMapOf<String, Any?>("id" to m.id, "name" to m.name, "type" to m.type.name, "pos" to m.pos.json(), "rotY" to m.rotY, "size" to m.size.json(), "tag" to m.tag, "value" to m.value,
        "color" to m.color, "points" to m.points.map { it.json() }, "loop" to m.loop)

    private fun fromJson(j: Map<String, Any?>, files: Map<String, ByteArray>): Project {
        val platform = en(j.sn("platform"), Platform.PS2)
        val sj = j["settings"].obj(); val sd = SceneSettings.forPlatform(platform)
        val meshes = j["meshes"].arr().map { it.obj() }.map { m ->
            val file = m.s("file"); MeshAsset(m.s("id"), m.s("name"), meshFrom(files[file] ?: throw FormatException("Falta la malla $file")), en(m.sn("gen"), Gen.PS2)) }
        val textures = j["textures"].arr().map { it.obj() }.map { t ->
            val file = t.s("file"); TextureAsset(t.s("id"), t.s("name"), try { Png.decode(files[file] ?: throw FormatException("Falta la textura $file")) } catch (e: IllegalArgumentException) { throw FormatException("Textura dañada: $file") },
                en(t.sn("gen"), Gen.PS2), t.i("bits", 32)) }
        val meshIds = meshes.map { it.id }.toSet()
        val mj = j["map2d"].obj(); val w = mj.i("w", 24).coerceIn(1, TileMap.MAX); val h = mj.i("h", 24).coerceIn(1, TileMap.MAX)
        fun cells(a: List<Any?>) = IntArray(w * h) { (a.getOrNull(it) as? Number)?.toInt() ?: 0 }
        val col = cells(mj["collision"].arr())
        return Project(j.s("id", newId("p")), j.s("name", "Sin nombre"), platform, en(j.sn("mapType"), MapType.BOTH),
            (j["created"] as? Number)?.toLong() ?: 0L, (j["modified"] as? Number)?.toLong() ?: 0L, meshes, textures,
            j["materials"].arr().map { it.obj() }.map { m -> Material(m.s("id"), m.s("name"), m.sn("texture"), m.i("color", -1), m.f("repeatU", 1f), m.f("repeatV", 1f), m.f("offsetU"), m.f("offsetV"), m.f("rotation"),
                en(m.sn("shading"), Shading.GOURAUD), en(m.sn("alpha"), AlphaMode.OPAQUE), m.b("doubleSided"), en(m.sn("gen"), Gen.PS2)) },
            j["objects"].arr().map { it.obj() }.filter { it.s("mesh") in meshIds }.map { o -> SceneObject(o.s("id"), o.s("name"), o.s("mesh"), o.s("category", "Construcción"), o.v3("pos"), o.v3("rot"), o.v3("scale", Vec3.ONE),
                o.s("layer", Layer.DEFAULT), o.sn("group"), o["materials"].obj().mapValues { it.value.toString() }, o.b("visible", true), o.b("locked"), en(o.sn("gen"), Gen.PS2), en(o.sn("role"), Role.NONE), en(o.sn("space"), Space.ANY),
                (o["prim"] as? Map<*, *>)?.obj()?.let { q -> PrimSpec(en(q.sn("kind"), PrimKind.CUBE), q.f("w", 1f), q.f("h", 1f), q.f("d", 1f), q.i("seg", 1), q.f("extra")) },
                o["lods"].arr().map { it.obj() }.filter { it.s("mesh") in meshIds }.map { LodLevel(it.s("mesh"), it.f("distance", 20f)) }) },
            j["layers"].arr().map { it.obj() }.map { Layer(it.s("id"), it.s("name"), it.b("visible", true), it.b("locked")) }.ifEmpty { listOf(Layer(Layer.DEFAULT, "Principal")) },
            j["collisions"].arr().map { it.obj() }.map { c -> Collision(c.s("id"), c.s("name"), en(c.sn("shape"), CollisionShape.BOX), en(c.sn("kind"), CollisionKind.BLOCKED), c.v3("pos"), c.v3("size", Vec3.ONE), c.f("rotY"), c.sn("mesh"), c.sn("object"), c.f("value"), c.s("event")) },
            j["markers"].arr().map { it.obj() }.map { m -> val t = en(m.sn("type"), MarkerType.OBJECTIVE); Marker(m.s("id"), m.s("name"), t, m.v3("pos"), m.f("rotY"), m.v3("size", Vec3(2f, 2f, 2f)), m.s("tag"), m.f("value"), m.i("color", t.color),
                m["points"].arr().map { q -> mapOf("v" to q).v3("v") }, m.b("loop")) },
            j["rooms"].arr().map { it.obj() }.map { r -> Room(r.s("id"), r.s("name"), r.v3("pos"), r.f("w", 6f), r.f("h", 3f), r.f("d", 6f),
                r["doors"].arr().map { it.obj() }.map { Doorway(en(it.sn("side"), Side.NORTH), it.f("offset"), it.f("width", 1.6f), it.f("height", 2.2f)) }, r.b("ceiling", true), r.b("corridor")) },
            j["links"].arr().map { it.obj() }.map { RoomLink(it.s("a"), it.s("b")) }, j["groups"].obj().mapValues { it.value.toString() },
            TileMap(w, h, mj.f("cell", 1f), mj["tiles"].arr().map { it.obj() }.map { Tile(it.i("id"), it.s("name"), it.i("color", -1), it.sn("texture"), it.f("height")) },
                mj["layers"].arr().map { it.obj() }.map { TileLayer(it.s("id"), it.s("name"), cells(it["cells"].arr()), it.b("visible", true), it.b("locked"), it.f("opacity", 1f)) }.ifEmpty { listOf(TileLayer("t0", "Base", IntArray(w * h))) },
                ByteArray(w * h) { col[it].toByte() }, mj.i("gridColor", 0x55FFFFFF), mj.sn("refTexture"), mj.f("refOpacity", .5f)),
            SceneSettings(sj.i("ambient", sd.ambient), sj.i("sunColor", sd.sunColor), sj.f("sunYaw", sd.sunYaw), sj.f("sunPitch", sd.sunPitch), sj.i("sky", sd.sky), sj.b("fog", sd.fog), sj.i("fogColor", sd.fogColor),
                sj.f("fogNear", sd.fogNear), sj.f("fogFar", sd.fogFar), sj.b("snapVertices", sd.snapVertices), sj.b("affineTextures", sd.affineTextures), sj.b("lowRes", sd.lowRes), sj.b("dither", sd.dither),
                sj.i("snapStrength", sd.snapStrength), sj.f("gridSize", sd.gridSize), sj.i("triBudget", sd.triBudget)))
    }
}
