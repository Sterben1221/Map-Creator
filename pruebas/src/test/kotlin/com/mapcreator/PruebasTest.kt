package com.mapcreator

import com.mapcreator.collision.CollisionOps
import com.mapcreator.collision.Solids
import com.mapcreator.conversion.*
import com.mapcreator.core.*
import com.mapcreator.ejemplos.Ejemplos
import com.mapcreator.exporters.*
import com.mapcreator.importers.*
import com.mapcreator.map.*
import com.mapcreator.objects.*
import com.mapcreator.projects.*
import com.mapcreator.textures.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

class PruebasTest {
    private fun base(pl: Platform = Platform.PS2) = Project.create("Prueba", pl, MapType.BOTH, 16, 12)
    private fun noise(w: Int, h: Int, alpha: Boolean = false) = Image(w, h, IntArray(w * h) { val r = (it * 7919 + it / w * 104729) and 0xFFFFFF; if (alpha && it % 5 == 0) 0 else r or (255 shl 24) })
    private fun near(a: Vec3, b: Vec3, e: Float = 1e-3f) = assertTrue("$a != $b", (a - b).length() < e)
    private fun volume(m: Mesh): Float { val f = MeshOps.flat(m); var v = 0f; for (t in f.indices step 3) v += m.p(f[t]).dot(m.p(f[t + 1]).cross(m.p(f[t + 2]))); return v / 6 }

    // ---- Núcleo ----
    @Test fun json() { val o = mapOf("a" to listOf(1, 2.5, "ñ\n\"x\"", null, true), "b" to mapOf("c" to -3)); assertEquals(Json.write(o), Json.write(Json.parse(Json.write(o, true))))
        for (bad in listOf("{", "[1,]", "{\"a\" 1}", "tru", "\"abc", "[1] x")) try { Json.parse(bad); fail(bad) } catch (e: Json.ParseException) { } }
    @Test fun matrices() { val m = Mat4.trs(Vec3(1f, 2f, 3f), Vec3(20f, -50f, 70f), Vec3(2f, .5f, 3f)); near(Mat4.point(Mat4.invert(m)!!, Mat4.point(m, Vec3(4f, 5f, 6f))), Vec3(4f, 5f, 6f)); assertNull(Mat4.invert(FloatArray(16)))
        for (r in listOf(Vec3(10f, 20f, 30f), Vec3(-80f, 170f, -120f), Vec3(90f, 40f, 0f))) { val a = Mat4.trs(Vec3.ZERO, r, Vec3.ONE); val b = Mat4.trs(Vec3.ZERO, SceneOps.euler(a), Vec3.ONE); for (i in 0..15) assertEquals(a[i], b[i], 2e-3f) } }
    @Test fun pngYBmp() { val i = noise(37, 19, true); assertArrayEquals(i.px, Png.decode(Png.encode(i)).px); val o = noise(13, 7); assertArrayEquals(o.px, Bmp.decode(Bmp.encode(o)).px)
        // Lectura cruzada con el decodificador de Java
        val j = javax.imageio.ImageIO.read(Png.encode(o).inputStream()); for (y in 0 until 7) for (x in 0 until 13) assertEquals(o[x, y], j.getRGB(x, y)); val k = javax.imageio.ImageIO.read(Bmp.encode(o).inputStream()); assertEquals(o[5, 3], k.getRGB(5, 3))
        for (t in intArrayOf(java.awt.image.BufferedImage.TYPE_BYTE_INDEXED, java.awt.image.BufferedImage.TYPE_BYTE_GRAY, java.awt.image.BufferedImage.TYPE_BYTE_BINARY, java.awt.image.BufferedImage.TYPE_INT_ARGB, java.awt.image.BufferedImage.TYPE_USHORT_GRAY)) { val b = java.awt.image.BufferedImage(21, 11, t); val g = b.createGraphics(); g.color = java.awt.Color(200, 40, 90); g.fillRect(3, 2, 9, 6); g.dispose(); val bo = ByteArrayOutputStream(); javax.imageio.ImageIO.write(b, "png", bo); val d = Png.decode(bo.toByteArray())
            for (y in 0 until 11) for (x in 0 until 21) { val a = d[x, y]; val c = b.getRGB(x, y); if (c.ca == 0) assertEquals(0, a.ca) else assertTrue("tipo $t", abs(a.cg - c.cg) <= if (t == java.awt.image.BufferedImage.TYPE_BYTE_GRAY || t == java.awt.image.BufferedImage.TYPE_USHORT_GRAY) 80 else 1) } } }

    @Test fun primitivasCerradasYValidas() { for (g in Gen.entries) for (k in PrimKind.entries) { val m = Primitives.build(Primitives.spec(k, g)); assertNull(k.name, m.validate()); assertTrue(k.name, m.triCount > 0); if (k in setOf(PrimKind.CUBE, PrimKind.WALL, PrimKind.RAMP)) { val s = Primitives.spec(k, g); assertEquals(k.name, s.w * s.h * s.d * if (k == PrimKind.RAMP) .5f else 1f, volume(m), .01f) } }
        for (g in Gen.entries) for (f in Prefabs.all) { val m = f.build(g); assertNull(f.id, m.validate()); assertTrue(f.id, m.triCount in 4..700); assertTrue(f.id, m.parts.all { it.slot in f.slots }); assertTrue("${f.id} toca el suelo ${m.bounds.min.y}", abs(m.bounds.min.y) < .15f) } }
    @Test fun mallas() {
        val s = MeshBuilder().apply { cylinder("a", 0f, 0f, 0f, 1f, 1f, 2f, 48) }.build(); var t = MeshOps.subdivide(s, 0f); t = MeshOps.subdivide(t, 0f); assertEquals(s.triCount * 16, t.triCount); assertEquals(volume(s), volume(t), .01f)
        val r = MeshOps.simplify(t, 200); assertNull(r.validate()); assertTrue("${r.triCount}", r.triCount <= 200); assertEquals(volume(s), volume(r), volume(s) * .06f)
        val round = MeshOps.subdivide(MeshOps.recomputeNormals(MeshBuilder().apply { cylinder("a", 0f, 0f, 0f, 1f, 1f, 2f, 8) }.build(), 60f), 1f); assertTrue("la teselación redondea", volume(round) > volume(MeshBuilder().apply { cylinder("a", 0f, 0f, 0f, 1f, 1f, 2f, 8) }.build()) * 1.03f)
        val c = Primitives.build(Primitives.spec(PrimKind.CUBE, Gen.PS2)); val f = MeshOps.faceRegion(c, 0); assertEquals(2, f.size); val e = MeshOps.extrude(c, f, .5f); assertNull(e.validate()); assertEquals(1.5f, volume(e), .01f); assertEquals(10, MeshOps.deleteFaces(c, f).triCount); assertEquals(.5f, volume(MeshOps.extrude(c, f, -.5f)), .01f)
        val sp = MeshOps.splitUv(MeshBuilder().apply { quad("a", Vec3(0f, 0f, 0f), Vec3(9f, 0f, 0f), Vec3(9f, 0f, -5f), Vec3(0f, 0f, -5f), 9f, 5f) }.build(), 2f, 2f); val x = MeshOps.flat(sp); var area = 0f; for (k in x.indices step 3) { for (q in 0..2) assertTrue(abs(sp.uv[x[k + q] * 2] - sp.uv[x[k + (q + 1) % 3] * 2]) <= 2.001f); area += (sp.p(x[k + 1]) - sp.p(x[k])).cross(sp.p(x[k + 2]) - sp.p(x[k])).also { assertTrue(it.y > 0) }.length() / 2 }; assertEquals(45f, area, .01f)
        val w = MeshOps.transform(c, Mat4.trs(Vec3(1f, 0f, 0f), Vec3(0f, 30f, 0f), Vec3(-1f, 1f, 1f))); assertEquals("espejo conserva orientación", 1f, volume(w), .01f)
    }
    @Test fun seleccionPorRayo() { val (p, a) = ObjectOps.addPrimitive(base(), PrimKind.CUBE, Vec3(3f, 0f, 0f), Layer.DEFAULT)
    val h = Picking.objects(Ray(Vec3(3f, 10f, 0f), Vec3(0f, -1f, 0f)), p)!!; assertEquals(a, h.id); assertEquals(9f, h.t, .01f); assertNull(Picking.objects(Ray(Vec3(0f, 10f, 0f), Vec3(0f, -1f, 0f)), p))
        val c = Camera(); c.frame(p.sceneBounds()!!); for (v in ViewPreset.entries) { c.preset(v); assertEquals("vista $v", a, Picking.objects(c.ray(0f, 0f, 1.5f), p)?.id); val q = Mat4.point(c.viewProj(1.5f), c.target); assertEquals(0f, q.x / Mat4.w(c.viewProj(1.5f), c.target), .01f) } }

    // ---- Proyecto ----
    @Test fun proyectoIdaYVuelta() { for ((n, p) in Ejemplos.todos()) { val q = ProjectFile.read(ProjectFile.bytes(p)); assertEquals(n, Json.write(ProjectFile.toJson(p)), Json.write(ProjectFile.toJson(q))); assertEquals(p.triCount, q.triCount); p.textures.zip(q.textures).forEach { (a, b) -> assertArrayEquals(a.image.px, b.image.px) }; p.meshes.zip(q.meshes).forEach { (a, b) -> assertArrayEquals(a.mesh.pos, b.mesh.pos, 0f) } } }
    @Test fun proyectosInvalidos() { for (b in listOf(ByteArray(0), "hola".toByteArray(), ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { it.putNextEntry(java.util.zip.ZipEntry("project.json")); it.write("{\"format\":\"mcproj\",\"version\":99}".toByteArray()) } }.toByteArray())) try { ProjectFile.read(b); fail() } catch (e: ProjectFile.FormatException) { } }
    @Test fun almacenamiento() {
        val d = File.createTempFile("mapas", "").let { it.delete(); it.mkdirs(); it }; val s = ProjectStore(d); var p = s.save(Ejemplos.mapa2d()); assertEquals(1, s.list().size); assertNotNull(s.list()[0].thumb)
        p = s.save(p.copy(name = "Segundo")); File(d, "projects/${p.id}/project.mcproj").writeBytes(byteArrayOf(1, 2, 3)); val o = s.open(p.id); assertNotNull(o.note); assertEquals("Ejemplo mapa 2D", o.project.name)
        s.save(p); s.autosave(p.copy(name = "Recuperado")); assertTrue(s.hasRecovery(p.id)); assertEquals("Recuperado", s.open(p.id, true).project.name); s.save(p); assertFalse(s.hasRecovery(p.id))
        val c = s.duplicate(p.id); assertNotEquals(c.id, p.id); assertEquals(2, s.list().size); s.import(s.export(c.id)); assertEquals(3, s.list().size); s.delete(c.id); assertEquals(2, s.list().size); assertEquals("Otro", s.rename(p.id, "Otro").name)
        val e = Ejemplos.mapa3d(); val l = LibraryStore(d); val id = l.add(e, setOf(e.objects.last { it.category == Prefabs.VEHICLES }.id), "Mi camión", "Vehículos"); assertEquals("Mi camión", l.list()[0].name); assertEquals(1, l.load(id).objects.size); val (m, ids) = ObjectOps.merge(base(), l.load(id), Vec3(5f, 0f, 5f), Layer.DEFAULT); assertEquals(1, ids.size); assertTrue(m.triCount > 100); l.delete(id); assertTrue(l.list().isEmpty()); d.deleteRecursively()
    }

    // ---- Edición ----
    @Test fun deshacer() { val s = EditorSession(base()); var id = ""; s.edit("cubo") { p -> ObjectOps.addPrimitive(p, PrimKind.CUBE, Vec3.ZERO, Layer.DEFAULT).also { id = it.second }.first }; s.select(setOf(id)); repeat(5) { s.gesture("mover") { SceneOps.move(it, setOf(id), Vec3(1f, 0f, 0f)) } }; s.endGesture(); assertEquals(5f, s.project.objectMap[id]!!.pos.x, 0f)
        assertEquals("mover", s.undo()); assertEquals(0f, s.project.objectMap[id]!!.pos.x, 0f); s.undo(); assertTrue(s.project.objects.isEmpty() && s.selection.isEmpty()); assertFalse(s.canUndo); s.redo(); s.redo(); assertEquals(5f, s.project.objectMap[id]!!.pos.x, 0f); s.edit("nada") { it }; assertEquals("mover", s.undoLabel) }
    @Test fun transformar() { var (p, a) = ObjectOps.addPrimitive(base(), PrimKind.CUBE, Vec3(2f, 0f, 0f), Layer.DEFAULT)
    val (p2, b) = ObjectOps.addPrimitive(p, PrimKind.CUBE, Vec3(-2f, 0f, 0f), Layer.DEFAULT); p = CollisionOps.fromObject(p2, a, CollisionShape.BOX, CollisionKind.BLOCKED); val s = setOf(a, b); val r = SceneOps.rotate(p, s, 1, 90f, Vec3.ZERO); near(r.objectMap[a]!!.pos, Vec3(0f, 0f, -2f)); near(r.objectMap[a]!!.rot, Vec3(0f, 90f, 0f), .01f); near(r.collisions[0].pos, Vec3(0f, .5f, -2f))
        val k = SceneOps.scale(p, s, Vec3(2f, 2f, 2f), Vec3.ZERO); near(k.objectMap[a]!!.pos, Vec3(4f, 0f, 0f)); near(k.objectMap[a]!!.scale, Vec3(2f, 2f, 2f)); val (d, n) = ObjectOps.duplicate(p, s, Vec3(0f, 0f, 3f)); assertEquals(3, n.size); assertEquals(4, d.objects.size); assertEquals(2, d.collisions.size); assertTrue(ObjectOps.delete(d, d.objects.map { it.id }.toSet()).let { it.objects.isEmpty() && it.meshes.isEmpty() && it.collisions.isEmpty() })
        val (g, gid) = ObjectOps.group(p, s, "G"); assertTrue(g.objects.all { it.groupId == gid }); assertTrue(ObjectOps.ungroup(g, s).groups.isEmpty()); val (j, jid) = ObjectOps.join(p, s)!!; assertEquals(24, j.meshOf(j.objectMap[jid]!!)!!.triCount); near(j.bounds(j.objectMap[jid]!!)!!.min, Vec3(-2.5f, 0f, -.5f))
        val lifted = SceneOps.move(p, setOf(a), Vec3(-4f, 7f, 0f)); near(SceneOps.drop(lifted, setOf(a)).objectMap[a]!!.pos, Vec3(-2f, 1f, 0f)) ; val t = SceneOps.rotate(p, setOf(a), 2, 33f, Vec3.ZERO); near(ObjectOps.applyTransform(t, a).let { it.bounds(it.objectMap[a]!!)!!.max }, t.bounds(t.objectMap[a]!!)!!.max, .3f) }
    @Test fun habitaciones() {
        val (p1, a) = RoomOps.add(base(), Vec3.ZERO, 6f, 3f, 6f, Layer.DEFAULT); val (p2, b) = RoomOps.add(p1, Vec3(12f, 0f, 1f), 6f, 3f, 6f, Layer.DEFAULT); val (p3, c) = RoomOps.add(p2, Vec3(-9f, 0f, 14f), 5f, 3f, 5f, Layer.DEFAULT); val q = RoomOps.connect(RoomOps.connect(p3, a, b), a, c)
        // Se puede caminar de A a B a la altura del pecho sin chocar, y no a través de una pared.
        fun free(x: Vec3, y: Vec3, p: Project) = Picking.objects(Ray(x, (y - x).normalized()), p)?.let { it.t > (y - x).length() } ?: true
        val y = 1.2f; assertTrue(free(Vec3(0f, y, .5f), Vec3(12f, y, .5f), q)); assertFalse(free(Vec3(0f, y, .5f), Vec3(12f, y, .5f), p3)); assertTrue(free(Vec3(0f, y, 0f), Vec3(-9f, y, 0f), q)); assertTrue(free(Vec3(-9f, y, 0f), Vec3(-9f, y, 14f), q)); assertFalse(free(Vec3(0f, y, -2.5f), Vec3(12f, y, -2.5f), q))
        assertEquals(2, q.links.size); try { RoomOps.connect(q, a, b); fail() } catch (e: RoomOps.ConnectException) { }
        val ids = q.objects.filter { it.groupId == a }.map { it.id }.toSet(); val m = SceneOps.move(q, ids, Vec3(0f, 0f, -1f)); near(m.rooms.first { it.id == a }.pos, Vec3(0f, 0f, -1f)); assertTrue(SceneOps.rotate(q, ids, 1, 45f, Vec3.ZERO).rooms.none { it.id == a })
        val floor = q.objects.first { it.groupId == a && it.role == Role.FLOOR }; val (z, mt) = Prefabs.material(q, Stock.WOOD, Gen.PS2); val u = RoomOps.update(ObjectOps.update(z, listOf(floor.id)) { it.copy(materials = mapOf("*" to mt)) }, a) { it.copy(w = 7f) }; assertEquals(mt, u.objectMap[floor.id]!!.materials["*"]) }
    @Test fun tiles() { var m = base().map2d; m = TileOps.stroke(m, 0, 0, 0, 5, 5, 1, 2); assertEquals(6, m.layers[0].cells.count { it == 2 }); m = TileOps.rect(m, 0, TileOps.Region.of(8, 2, 4, 6, m), 3, true); assertEquals(3, m.layers[0].cells[2 * 16 + 8]); m = TileOps.fill(m, 0, 6, 3, 4); assertEquals(4, m.layers[0].cells[3 * 16 + 6]); assertEquals(0, m.layers[0].cells[11 * 16 + 15])
        val c = TileOps.copy(m, 0, TileOps.Region(4, 2, 8, 6))!!; m = TileOps.paste(m, 1, c, 14, 10); assertEquals(3, m.layers[1].cells[10 * 16 + 14]); val r = TileOps.resize(m, 8, 20); assertEquals(m.layers[0].cells[2 * 16 + 4], r.layers[0].cells[2 * 8 + 4]); val e = Ejemplos.mapa2d(); val (t, ids) = TileOps.to3d(e, Layer.DEFAULT); assertTrue(ids.isNotEmpty()); val b = t.sceneBounds()!!; near(b.min, Vec3(-16f, 0f, -12f)); near(b.max, Vec3(16f, 3f, 12f)); assertEquals(ids.size, TileOps.to3d(t, Layer.DEFAULT).first.objects.size)
        val k = CollisionOps.fromGrid(e); assertTrue(k.collisions.any { it.kind == CollisionKind.WATER } && k.collisions.any { it.kind == CollisionKind.BLOCKED }); val area = k.collisions.sumOf { (it.size.x * it.size.z).toDouble() }; assertEquals(e.map2d.collision.count { it.toInt() != 0 }.toDouble(), area, .01)
        val img = TexOps.nearest(noise(8, 8), 64, 64); val (q, n) = TileOps.importImage(base(), img, "hoja", 16, Gen.PS1); assertEquals(16, n); assertEquals(4, q.map2d.layers.size - 0 + 1) }

    // ---- Texturas ----
    @Test fun texturas() { val i = TextureGen.make(Pattern.BRICK, 64); assertTrue(TexOps.indexed(i, 16).image().colorCount() <= 16); val b = TexOps.to15bit(i, true); assertTrue(b.px.all { it.cr and 7 == it.cr shr 5 }); assertEquals(128, TexOps.scale2x(i).w); assertArrayEquals(i.px, TexOps.nearest(TexOps.nearest(i, 128, 128), 64, 64).px); var r = i; repeat(4) { r = TexOps.rotate90(r) }; assertArrayEquals(i.px, r.px); val s = TexOps.smooth(Image(8, 8, rgb(10, 200, 30)), 3, 5); assertTrue(s.px.all { it == rgb(10, 200, 30) }); assertTrue(TexOps.indexed(noise(32, 32, true), 16, true).image().px.count { it.ca == 0 } == noise(32, 32, true).px.count { it == 0 }) }
    @Test fun atlas() { var p = base(); for (f in listOf("crate", "door", "window")) p = ObjectOps.addPrefab(p, Prefabs.all.first { it.id == f }, Vec3(p.objects.size * 3f, 0f, 0f), Layer.DEFAULT).first; val c = p.materials.first { it.name.startsWith("Cajón") }; val g = p.materials.first { it.name.startsWith("Vidrio") }; val r = Atlas.build(p, listOf(c.textureId!!, g.textureId!!), 512, Gen.PS2); assertEquals(2, r.packed); val a = SoftRenderer.render(p, 200, 150); val b = SoftRenderer.render(r.project, 200, 150); val diff = a.px.indices.count { abs(a.px[it].cr - b.px[it].cr) > 24 }; assertTrue("el atlas se ve igual ($diff)", diff < 300); val brick = Prefabs.material(p, Stock.BRICK, Gen.PS2); val (w, _) = ObjectOps.addPrimitive(brick.first, PrimKind.WALL, Vec3.ZERO, Layer.DEFAULT); assertEquals(1, Atlas.build(w, listOf(c.textureId!!, g.textureId!!, w.materialMap[brick.second]!!.textureId!!), 512, Gen.PS2).skipped.size) }

    // ---- Colisiones ----
    @Test fun colisiones() { val e = Ejemplos.mapa3d(); val t = e.objects.first { it.category == Prefabs.VEHICLES }; val q = CollisionOps.fromObject(e, t.id, CollisionShape.MESH, CollisionKind.BLOCKED, 60); val c = q.collisions.last(); assertTrue(q.meshMap[c.meshId]!!.mesh.triCount <= 60); val m = ConsoleExporter.collisionMesh(q, c)!!.bounds; near(m.center, e.bounds(t)!!.center, .4f); assertTrue(e.collisions.any { it.kind == CollisionKind.WALKABLE && it.shape == CollisionShape.MESH }) }

    // ---- Importar y exportar ----
    private fun files(r: ExportResult) = r.files as Map<String, ByteArray>
    private fun same(a: Project, b: Project, tris: Boolean = true) { if (tris) assertEquals(a.triCount, b.triCount); val x = a.sceneBounds()!!; val y = b.sceneBounds()!!; near(x.min, y.min, .01f); near(x.max, y.max, .01f) }
    private fun look(a: Project, b: Project) { val c = Camera(); c.frame(a.sceneBounds()!!); val x = SoftRenderer.render(a, 240, 160, c, 0); val y = SoftRenderer.render(b.copy(settings = a.settings), 240, 160, c, 0); val d = x.px.indices.count { abs(x.px[it].cr - y.px[it].cr) + abs(x.px[it].cg - y.px[it].cg) > 60 }; assertTrue("se ve distinto en $d píxeles", d < 240 * 160 / 50) }
    @Test fun objIdaYVuelta() { val e = Ejemplos.mapa3d(); for (f in ImageFormat.entries) { val r = ObjExporter.export(e, ExportOptions(f)); val i = Importers.models(files(r), Gen.PS2, null); assertTrue(i.warnings.toString(), i.warnings.isEmpty()); same(e, i.scene); if (f == ImageFormat.PNG) look(e, i.scene) } }
    @Test fun gltfIdaYVuelta() { val e = Ejemplos.combinado(); for (g in listOf(true, false)) { val r = GltfExporter(g).export(e, ExportOptions()); val i = Importers.models(files(r), Gen.PS2, null); assertTrue(i.warnings.isEmpty()); assertEquals(e.objects.size, i.scene.objects.size); same(e, i.scene); look(e, i.scene) } }
    @Test fun objDificil() { val o = "mtllib no.mtl\nv 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nv .5 1.5 0\no A\nf -5 -4 -3 -1 -2\n"; val r = Importers.models(mapOf("a.obj" to o.toByteArray()), Gen.PS1, null); assertEquals(3, r.scene.triCount); assertEquals(1, r.warnings.size); for (bad in listOf("f 1 2 3", "v 0 0 0\nf 1 1 9", "")) try { Importers.models(mapOf("a.obj" to bad.toByteArray()), Gen.PS1, null); fail(bad) } catch (e: ImportException) { } }
    @Test fun tim() { for (bits in intArrayOf(4, 8, 16)) { val i = TexOps.toBits(TextureGen.make(Pattern.LEAVES, 32), bits, true, false); val t = Tim.read(TimWriter.encode(i, bits, 640, 256, 0, 480)); assertEquals(bits, t.bpp); assertEquals(640, t.imgX); assertEquals(480, if (bits < 16) t.clutY else 480); val o = t.image(0); for (k in i.px.indices) if (i.px[k].ca < 128) assertEquals(0, o.px[k].ca) else assertTrue(abs(i.px[k].cg - o.px[k].cg) <= 8) }
        val raro = TimWriter.encode(TextureGen.make(Pattern.BRICK, 16), 8, 0, 0, 0, 480); raro[5] = 0x76; assertEquals(16, Tim.read(raro).w)
        for (bad in listOf(ByteArray(30).also { it[0] = 16; it[4] = 8; it[8] = 99 }, ByteArray(3))) try { Tim.read(bad); fail() } catch (e: ImportException) { } }
    @Test fun tmd() {
        // Cubo de 256 unidades con una cara de cada tipo: F4, G4, FT4 y triángulos sin luz.
        val o = ByteArrayOutputStream(); fun u16(v: Int) { o.write(v and 255); o.write((v shr 8) and 255) }
        fun u32(v: Int) { u16(v); u16(v shr 16) }
        val pr = ByteArrayOutputStream(); fun p16(v: Int) { pr.write(v and 255); pr.write((v shr 8) and 255) }
        fun p8(vararg v: Int) = v.forEach { pr.write(it) }
        val f = arrayOf(intArrayOf(0, 1, 2, 3), intArrayOf(5, 4, 7, 6), intArrayOf(4, 0, 6, 2), intArrayOf(1, 5, 3, 7), intArrayOf(4, 5, 0, 1), intArrayOf(2, 3, 6, 7))
        p8(5, 4, 0, 0x28); p8(200, 0, 0, 0x28); p16(0); f[0].forEach { p16(it) }; p16(0)
        p8(8, 5, 0, 0x38); p8(0, 200, 0, 0x38); f[1].forEach { p16(0); p16(it) }
        p8(9, 7, 0, 0x2C); p8(0, 0); p16(480 shl 6); p8(31, 0); p16(10); p8(0, 31); p16(0); p8(31, 31); p16(0); p16(0); f[2].forEach { p16(it) }; p16(0)
        p8(5, 3, 1, 0x29); p8(0, 0, 200, 0x28); f[3].forEach { p16(it) }
        for (q in intArrayOf(4, 5)) for (t in listOf(intArrayOf(0, 1, 2), intArrayOf(1, 3, 2))) { p8(4, 3, 1, 0x21); p8(90, 90, 90, 0x20); t.forEach { p16(f[q][it]) }; p16(0) }
        val prim = pr.toByteArray(); val vt = 28; val nt = vt + 64; val pt = nt + 8
        u32(0x41); u32(0); u32(1); u32(vt); u32(8); u32(nt); u32(1); u32(pt); u32(8); u32(0)
        for (i in 0..7) { u16(if (i and 1 == 0) 0 else 256); u16(if (i and 2 == 0) -256 else 0); u16(if (i and 4 == 0) 0 else 256); u16(0) }; repeat(4) { u16(0) }; o.write(prim)
        val tim = TimWriter.encode(TexOps.toBits(TextureGen.make(Pattern.CRATE, 32), 4, true, false), 4, 640, 0, 0, 480); val r = Importers.models(mapOf("cubo.tmd" to o.toByteArray(), "caja.tim" to tim), Gen.PS1, null); assertTrue(r.warnings.toString(), r.warnings.isEmpty()); assertEquals(12, r.scene.triCount); assertEquals(1, r.scene.textures.size)
        val m = r.scene.meshes[0].mesh; near(m.bounds.size, Vec3(1f, 1f, 1f)); assertEquals("caras hacia afuera", 1f, volume(m), .01f); val conv = Converter.toPs2(r.scene, r.scene.objects.map { it.id }.toSet()); assertEquals(48, conv.project.triCount); assertEquals(64, conv.project.textures[0].image.w)
        File("build").takeIf { it.isDirectory }; try { Importers.models(mapOf("x.tmd" to ByteArray(40)), Gen.PS1, null); fail() } catch (e: ImportException) { } }

    // ---- Conversión ----
    @Test fun conversionReal() { val a = Ejemplos.combinado(); val ps1 = a.objects.filter { it.gen == Gen.PS1 }.map { it.id }.toSet(); assertTrue(ps1.isNotEmpty()); val r = Converter.toPs2(a, ps1, ToPs2(factor = 2, subdivide = 1)); val p = r.project; assertTrue(p.objects.all { it.gen == Gen.PS2 }); val x = ps1.first(); val o = a.objectMap[x]!!; val q = p.objectMap[x]!!; assertEquals(a.meshOf(o)!!.triCount * 4, p.meshOf(q)!!.triCount); val t0 = a.textureMap[a.materialMap[o.materials.values.first()]!!.textureId]!!; val t1 = p.textureMap[p.materialMap[q.materials.values.first()]!!.textureId]!!; assertEquals(t0.image.w * 2, t1.image.w); assertEquals(4, t0.bits); assertEquals(32, t1.bits); assertTrue(t1.image.colorCount() > t0.image.colorCount()); assertTrue(p.textures.none { it.gen == Gen.PS1 })
        val back = Converter.toPs1(p, p.objects.map { it.id }.toSet(), ToPs1()); assertTrue(back.project.triCount < p.triCount * .75f); assertTrue(back.project.textures.filter { it.gen == Gen.PS1 }.all { it.image.w <= 64 && it.image.colorCount() <= 17 }); near(p.sceneBounds()!!.size, back.project.sceneBounds()!!.size, .5f) }
    @Test fun lodsYLuz() { val e = Ejemplos.mapa3d(); val t = e.objects.first { it.lods.size == 2 }; assertTrue(e.meshMap[t.lods[1].meshId]!!.mesh.triCount < e.meshMap[t.lods[0].meshId]!!.mesh.triCount); val floor = e.objects.first { it.name.startsWith("Suelo") }; val b = Converter.bakeLight(e, setOf(floor.id), true).project; val c = b.meshOf(b.objectMap[floor.id]!!)!!.col!!; assertTrue(c.toSet().size > 1); assertEquals(Shading.UNLIT, b.materialOf(b.objectMap[floor.id]!!, "principal")!!.shading) }

    // ---- Paquetes de consola ----
    @Test fun paquetes() { for ((n, p0) in Ejemplos.todos()) { val p = if (n.contains("2d")) TileOps.to3d(p0, Layer.DEFAULT).first else p0; for (e in listOf(Ps1Exporter, Ps2Exporter)) { val r = e.export(p, ExportOptions()); for (k in listOf("mapa.h", "mc_types.h", "nivel.json", "informe.txt", "modelos/escena.obj")) assertTrue("$n ${e.id} $k", k in r.files); val j = Json.parseObject(String(r.files["nivel.json"]!!)); assertEquals("mcscene", j.s("format")); assertEquals(p.markers.size, j["markers"].arr().size); assertEquals(p.collisions.size, j["collisions"].arr().size); r.files.filterKeys { it.endsWith(".tim") }.values.forEach { Tim.read(it) }; System.getenv("MC_OUT")?.let { d -> for ((k, b) in r.files) File(d, "$n/${e.id}/$k").apply { parentFile!!.mkdirs() }.writeBytes(b) } } } }
    @Test fun vramSinSuperposicion() { val v = VramPacker(); val r = ArrayList<IntArray>(); val s = listOf(Triple(64, 256, 8), Triple(16, 64, 4), Triple(32, 64, 8), Triple(16, 128, 4), Triple(64, 64, 16), Triple(8, 32, 4)); repeat(4) { for ((w, h, b) in s) v.place(w, h, b)?.let { q -> r.add(intArrayOf(q.x, q.y, w, h)); assertTrue(q.x >= 640 && q.x + w <= 1024 && q.y + h <= 512 && q.x / 64 == (q.x + w - 1) / 64 && q.y / 256 == (q.y + h - 1) / 256) } }; for (i in r.indices) for (j in 0 until i) { val a = r[i]; val b = r[j]; assertFalse(a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3]) } }
    @Test fun registroExtensible() { val e = object : MapExporter { override val id = "mi_motor"; override val title = "Mi motor"; override val description = ""; override fun export(p: Project, o: ExportOptions) = ExportResult(linkedMapOf("a.txt" to p.name.toByteArray()), emptyList()) }; ExporterRegistry.register(e); assertSame(e, ExporterRegistry.get("mi_motor")); assertTrue(Validator.check(base(), Gen.PS1).any { it.severity == Severity.ERROR }) }

    // ---- Colocación e imanes ----
    private val cfg = Placer.Settings(.5f, true, .5f, Layer.DEFAULT)
    private fun floorAt(x: Float, z: Float) = Placer.Surface(Vec3(x, 0f, z), Vec3(0f, 1f, 0f), null)
    private fun pared() = Piece.Prim(PrimKind.WALL, Gen.PS2, Space.ANY)
    @Test fun paredesCierranEsquinas() {
        // Cuadrado de 6x4 dibujado con el dedo impreciso, en los dos sentidos: sin huecos ni superposición.
        for (rev in listOf(false, true)) { var p = base(); val c = listOf(0.1f to -.1f, 6.15f to .1f, 5.9f to 4.1f, .12f to 3.9f).let { if (rev) it.reversed() else it }
            for (i in 0..3) { val (x, z) = c[i]; val (u, v) = c[(i + 1) % 4]; p = Placer.place(p, pared(), floorAt(x, z), Vec3(u, 0f, v), cfg).project }
            assertEquals(4, p.objects.size); val vol = p.objects.sumOf { o -> volume(MeshOps.transform(p.meshOf(o)!!, o.matrix)).toDouble() }; assertEquals(20 * .2 * 3, vol, .01)
            for ((x, z) in listOf(-.09f to -.09f, 6.09f to -.09f, 6.09f to 4.09f, -.09f to 4.09f)) assertNotNull("esquina $x $z", Picking.objects(Ray(Vec3(x, 9f, z), Vec3(0f, -1f, 0f)), p)); val b = p.sceneBounds()!!; near(b.min, Vec3(-.1f, 0f, -.1f)); near(b.max, Vec3(6.1f, 3f, 4.1f)) } }
    @Test fun paredEnTeYContinua() { var p = Placer.place(base(), pared(), floorAt(0f, 0f), Vec3(6f, 0f, 0f), cfg).project; p = Placer.place(p, pared(), floorAt(3f, 0f), Vec3(3f, 0f, 4f), cfg).project; near(p.sceneBounds()!!.max, Vec3(6f, 3f, 4f)); assertEquals(3.9f, p.objects[1].prim!!.w, .001f); p = Placer.place(p, pared(), floorAt(6f, 0f), Vec3(9f, 0f, 0f), cfg).project; assertEquals(3f, p.objects[2].prim!!.w, .001f)
        val d = Placer.place(base(), pared(), floorAt(0f, 0f), Vec3(3f, 0f, 3f), cfg).project; assertEquals(-45f, d.objects[0].rot.y, .01f); near(d.sceneBounds()!!.center.copy(y = 0f), Vec3(1.5f, 0f, 1.5f), .3f) }
    @Test fun colocarYEstirar() {
        for (k in PrimKind.entries) for (end in listOf(null, Vec3(5f, 0f, 3f), Vec3(-4f, 0f, 0f))) { val r = Placer.place(base(), Piece.Prim(k, Gen.PS1, Space.ANY), floorAt(1f, 1f), end, cfg); assertEquals(1, r.ids.size); assertNull(r.project.meshOf(r.project.objects[0])!!.validate()) }
        val f = Placer.place(base(), Piece.Prim(PrimKind.FLOOR, Gen.PS2, Space.ANY), floorAt(4f, 5f), Vec3(-2f, 0f, 1f), cfg).project; near(f.sceneBounds()!!.min, Vec3(-2f, -.1f, 1f)); near(f.sceneBounds()!!.max, Vec3(4f, 0f, 5f))
        val r = Placer.place(base(), Piece.Prim(PrimKind.RAMP, Gen.PS2, Space.ANY), floorAt(0f, 0f), Vec3(4f, 0f, 0f), cfg).project; assertTrue("sube hacia el final", Picking.objects(Ray(Vec3(3.8f, 9f, 0f), Vec3(0f, -1f, 0f)), r)!!.point.y > .9f); assertTrue(Picking.objects(Ray(Vec3(.2f, 9f, 0f), Vec3(0f, -1f, 0f)), r)!!.point.y < .1f)
        val crate = Piece.Object(Prefabs.all.first { it.id == "crate" }, Gen.PS2); val c1 = Placer.place(base(), crate, floorAt(0f, 0f), null, cfg).project; val on = Placer.surface(c1, Ray(Vec3(.1f, 9f, .1f), Vec3(0f, -1f, 0f)))!!; val c2 = Placer.place(c1, crate, on, null, cfg).project; near(c2.objects[1].pos, Vec3(0f, 1f, 0f)); val c3 = Placer.place(c1, crate, floorAt(1.24f, .2f), null, cfg); near(c3.project.objects[1].pos, Vec3(1f, 0f, 0f)); assertTrue(c3.guides.isNotEmpty())
        // Tocar el costado de una pared apoya la pieza en su cara y en el suelo.
        val w = Placer.place(base(), pared(), floorAt(0f, 0f), Vec3(6f, 0f, 0f), cfg).project; val s = Placer.surface(w, Ray(Vec3(3f, 1.5f, 5f), Vec3(0f, 0f, -1f)))!!; val x = Placer.place(w, crate, s, null, cfg).project; near(x.objects[1].pos, Vec3(3f, 0f, .6f)); val t = Placer.place(w, Piece.Prim(PrimKind.CEILING, Gen.PS2, Space.ANY), floorAt(0f, 0f), Vec3(6f, 0f, 3f), cfg).project; assertEquals(3f, t.bounds(t.objects[1])!!.min.y, .001f)
        assertNull(Placer.surface(base(), Ray(Vec3(0f, 2f, 0f), Vec3(0f, 0f, 1f)))) }
    @Test fun puertasEncajan() { val door = Piece.Object(Prefabs.all.first { it.id == "door" }, Gen.PS2); val (p, id) = RoomOps.add(base(), Vec3.ZERO, 6f, 3f, 6f, Layer.DEFAULT, false); val s = Placer.surface(p, Ray(Vec3(1.1f, 1f, 12f), Vec3(0f, 0f, -1f)))!!; val r = Placer.place(p, door, s, null, cfg); val o = r.project.objectMap[r.ids.first()]!!; near(o.pos, Vec3(1f, 0f, 3.1f)); assertEquals(1, r.project.rooms.first { it.id == id }.doors.size); val open = r.project.copy(objects = r.project.objects.filter { it.id != o.id }); assertTrue("hay hueco", Picking.objects(Ray(Vec3(1f, 1f, 8f), Vec3(0f, 0f, -1f)), open)!!.t > 9f)
        val again = Placer.place(open, door, floorAt(1.2f, 3f), null, cfg).project; assertEquals(1, again.rooms[0].doors.size); near(again.objects.last().pos, Vec3(1f, 0f, 3.1f)); val e = Placer.place(p, door, Placer.surface(p, Ray(Vec3(12f, 1f, 2.9f), Vec3(-1f, 0f, 0f)))!!, null, cfg).project; near(e.objects.last().pos, Vec3(3.1f, 0f, 2.4f)); assertEquals(90f, e.objects.last().rot.y, 0f)
        val w = Placer.place(base(), pared(), floorAt(0f, 0f), Vec3(0f, 0f, 6f), cfg).project; val win = Placer.place(w, Piece.Object(Prefabs.all.first { it.id == "window" }, Gen.PS2), Placer.surface(w, Ray(Vec3(5f, 2f, 3f), Vec3(-1f, 0f, 0f)))!!, null, cfg).project; near(win.objects.last().pos, Vec3(0f, 1f, 3f)); assertTrue(win.bounds(win.objects.last())!!.size.x > .2f) }
    @Test fun imanYCancelar() { val (p, a) = ObjectOps.addPrimitive(base(), PrimKind.FLOOR, Vec3.ZERO, Layer.DEFAULT)
    val (q, b) = ObjectOps.addPrimitive(p, PrimKind.FLOOR, Vec3(8.3f, 0f, .2f), Layer.DEFAULT); val m = Magnet.adjust(q, setOf(b), q.bounds(q.objectMap[b]!!)!!, .5f); near(m.delta, Vec3(-.3f, 0f, -.2f)); val far = Magnet.adjust(q, setOf(b), q.bounds(q.objectMap[b]!!)!!.let { Aabb(it.min + Vec3(3f, 0f, 9f), it.max + Vec3(3f, 0f, 9f)) }, .5f); assertFalse(far.onX || far.onZ); val turned = ObjectOps.update(q, listOf(a)) { it.copy(rot = Vec3(0f, 30f, 0f)) }; assertFalse(Magnet.adjust(turned, setOf(b), q.bounds(q.objectMap[b]!!)!!, .5f).onX)
        val s = EditorSession(q); s.gesture("x") { ObjectOps.delete(it, setOf(a)) }; s.cancelGesture(); assertEquals(2, s.project.objects.size); assertFalse(s.canUndo) }
    @Test fun colocarTodo() { val ls = listOf(Piece.RoomBox(5f, 3f, 4f, true), Piece.Volume(CollisionShape.BOX, CollisionKind.WATER, Vec3(2f, 2f, 2f)), Piece.Volume(CollisionShape.CYLINDER, CollisionKind.DAMAGE, Vec3(2f, 2f, 2f)), Piece.Library(ObjectOps.subset(Ejemplos.mapa3d(), setOf(Ejemplos.mapa3d().objects[0].id), "x").let { Ejemplos.combinado().let { c -> ObjectOps.subset(c, setOf(c.objects[2].id), "x") } })) + MarkerType.entries.map { Piece.Mark(it) } + Prefabs.all.map { Piece.Object(it, Gen.PS1) }
        for (x in ls) { val r = Placer.place(base(), x, floorAt(2.2f, 1.1f), null, cfg); assertTrue(x.label, r.ids.isNotEmpty()); if (x.stretches) assertTrue(Placer.place(base(), x, floorAt(0f, 0f), Vec3(6f, 0f, 5f), cfg).ids.isNotEmpty()) }; val z = Placer.place(base(), Piece.RoomBox(5f, 3f, 4f, true), floorAt(0f, 0f), Vec3(6f, 0f, 5f), cfg).project.rooms[0]; assertEquals(6f, z.w, 0f); near(z.pos, Vec3(3f, 0f, 2.5f)) }

    // ---- Sólidos y modo Probar mapa ----
    @Test fun solidosConHuecos() { for (f in Prefabs.all) { val m = f.build(Gen.PS2); val b = Solids.boxes(m) ?: continue; assertTrue(f.id, b.isNotEmpty() && b.size < 60); val lo = b.map { it.min }.reduce(Vec3::min); near(lo, m.bounds.min, .01f); for (i in b.indices) for (j in 0 until i) { val x = minOf(b[i].max.x, b[j].max.x) - maxOf(b[i].min.x, b[j].min.x); val y = minOf(b[i].max.y, b[j].max.y) - maxOf(b[i].min.y, b[j].min.y); val z = minOf(b[i].max.z, b[j].max.z) - maxOf(b[i].min.z, b[j].min.z); assertFalse(f.id, x > .002f && y > .002f && z > .002f) } }
        val w = Prefabs.all.first { it.id == "walldoor" }.build(Gen.PS2); val b = Solids.boxes(w)!!; assertEquals((4f * 3f - 1.6f * 2.2f) * .2f, b.map { it.size.x * it.size.y * it.size.z }.sum(), .01f); assertNull(Solids.boxes(Prefabs.all.first { it.id == "barrel" }.build(Gen.PS2)))
        val (p, id) = ObjectOps.addPrefab(base(), Prefabs.all.first { it.id == "walldoor" }, Vec3.ZERO, Layer.DEFAULT); val c = CollisionOps.fromObject(p, id, CollisionShape.BOX, CollisionKind.BLOCKED).collisions; assertEquals(3, c.size); assertTrue(c.none { abs(it.pos.x) < it.size.x / 2 && it.pos.y - it.size.y / 2 < 1f }) }
    private fun walk(s: PlaySession, to: Vec3, max: Float = 12f): Boolean { var t = 0f; while (t < max) { val d = (to - s.pos).copy(y = 0f); if (d.length() < .15f) return true; s.yaw = Math.toDegrees(Math.atan2(d.x.toDouble(), d.z.toDouble())).toFloat(); s.step(1 / 60f, 0f, 1f, false); t += 1 / 60f }; return false }
    private fun spawnAt(p: Project, v: Vec3) = SceneOps.addMarker(p, MarkerType.PLAYER_SPAWN, v).first
    @Test fun caminarPorHabitaciones() { val (p1, a) = RoomOps.add(base(), Vec3.ZERO, 6f, 3f, 6f, Layer.DEFAULT)
    val (p2, b) = RoomOps.add(p1, Vec3(12f, 0f, 1f), 6f, 3f, 6f, Layer.DEFAULT); val q = spawnAt(RoomOps.connect(p2, a, b), Vec3.ZERO); val s = PlaySession(q, Vec3.ZERO); assertEquals(0f, s.pos.y, .001f)
        assertTrue(walk(s, Vec3(2.4f, 0f, .5f))); assertTrue("pasa por la puerta", walk(s, Vec3(12f, 0f, .5f))); assertFalse("no atraviesa paredes", walk(s, Vec3(12f, 0f, 9f), 3f)); assertTrue(s.pos.z < 3.75f); assertEquals(0f, s.pos.y, .01f)
        val d = Placer.place(p1, Piece.Object(Prefabs.all.first { it.id == "door" }, Gen.PS2), Placer.surface(p1, Ray(Vec3(0f, 1f, 9f), Vec3(0f, 0f, -1f)))!!, null, cfg).project; assertTrue("la puerta se abre", walk(PlaySession(spawnAt(d, Vec3.ZERO), Vec3.ZERO), Vec3(0f, 0f, 3.5f))) }
    @Test fun subirBajarYSaltar() { val floor = ObjectOps.addPrimitive(base(), PrimKind.FLOOR, Vec3(0f, -.1f, 0f), Layer.DEFAULT).let { (p, i) -> ObjectOps.setPrim(p, i, p.objectMap[i]!!.prim!!.copy(w = 30f, d = 30f)) }
        fun with(k: PrimKind, h: Float) = Placer.place(floor, Piece.Prim(k, Gen.PS2, Space.ANY), floorAt(0f, 0f), Vec3(5f, 0f, 0f), cfg).let { r -> val i = r.ids.first(); ObjectOps.setPrim(r.project, i, r.project.objectMap[i]!!.prim!!.copy(h = h)) }
        for ((k, h) in listOf(PrimKind.STAIRS to 2f, PrimKind.RAMP to 2f)) { val s = PlaySession(spawnAt(with(k, h), Vec3(-2f, 0f, 0f)), Vec3.ZERO); assertTrue("$k", walk(s, Vec3(4.8f, 0f, 0f))); assertTrue("$k ${s.pos.y}", s.pos.y > 1.7f); assertTrue(walk(s, Vec3(-2f, 0f, 0f))); assertEquals(0f, s.pos.y, .02f) }
        val c = ObjectOps.addPrefab(floor, Prefabs.all.first { it.id == "crate" }, Vec3(2f, 0f, 0f), Layer.DEFAULT).first; val s = PlaySession(spawnAt(c, Vec3.ZERO), Vec3.ZERO); assertFalse("el cajón frena", walk(s, Vec3(2f, 0f, 0f), 2f)); assertEquals(1.18f, s.pos.x, .03f); s.yaw = 90f; repeat(60) { s.step(1 / 60f, 0f, 1f, it == 0) }; assertTrue("salta encima o lo cruza", s.pos.y > .9f || s.pos.x > 2.8f)
        val h = PlaySession(spawnAt(with(PrimKind.CUBE, 1f), Vec3(-3f, 0f, 0f)), Vec3.ZERO); h.look(-90f, 0f); assertTrue(h.yaw != 0f); val f = PlaySession(spawnAt(floor, Vec3.ZERO), Vec3.ZERO); assertFalse(walk(f, Vec3(40f, 0f, 0f), 9f)); assertNotNull(f.message) }
    @Test fun zonasDeJuego() { val (f, i) = ObjectOps.addPrimitive(base(), PrimKind.FLOOR, Vec3(0f, -.1f, 0f), Layer.DEFAULT)
    var p = spawnAt(f, Vec3(-3f, 0f, 0f)); p = CollisionOps.add(p, CollisionShape.BOX, CollisionKind.DAMAGE, Vec3.ZERO).first; p = p.copy(collisions = p.collisions.map { it.copy(value = 300f) }); val s = PlaySession(p, Vec3.ZERO); walk(s, Vec3(3f, 0f, 0f), .75f); assertEquals("Te quedaste sin vida", s.message); near(s.pos, Vec3(-3f, 0f, 0f), 1.2f)
        for ((n, e) in Ejemplos.todos()) if (e.objects.isNotEmpty()) { val q = PlaySession(e, Vec3.ZERO); repeat(300) { q.step(1 / 60f, .3f, 1f, it % 50 == 0); q.look(3f, 0f) }; assertTrue(n, q.pos.y > -1f) } }

    @Test fun camaraDeProbarMapa() {
        val s = com.mapcreator.map.PlaySession(Ejemplos.mapa3d(), Vec3.ZERO); val c = Camera()
        for ((y, p) in listOf(0f to 0f, 90f to 20f, -130f to -40f)) { s.yaw = y; s.pitch = p; c.yaw = y + 180f; c.pitch = -p; val a = Math.toRadians(y.toDouble()); val b = Math.toRadians(p.toDouble())
            val f = Vec3((Math.sin(a) * Math.cos(b)).toFloat(), Math.sin(b).toFloat(), (Math.cos(a) * Math.cos(b)).toFloat()); assertTrue((c.forward() - f).length() < 1e-3f); assertTrue((c.right() - Vec3(-Math.cos(a).toFloat(), 0f, Math.sin(a).toFloat())).length() < 1e-3f) }
        // Mirar a la derecha gira hacia la derecha de la cámara, y arrastrar hacia arriba levanta la vista.
        s.yaw = 0f; s.pitch = 0f; s.look(10f, -10f); assertTrue(Math.sin(Math.toRadians(s.yaw.toDouble())) < 0); assertTrue(s.pitch > 0) }

    private fun celdas(c: String): List<String> = c.substringAfter("M_TILES[MAP_H] = {").substringBefore("};").lines().mapNotNull { Regex("\"([.#]+)\"").find(it)?.groupValues?.get(1) }
    private fun numeros(c: String, n: String) = c.substringAfter("$n[] = {").substringBefore("};").split(',').mapNotNull { it.trim().toIntOrNull() }

    @Test fun contraataque() {
        val r = ContraataqueExporter.export(Ejemplos.mapa3d(), ExportOptions()); val c = String(r.files["map.c"]!!); val h = String(r.files["map.h"]!!)
        for (f in listOf("map_init", "map_tile", "map_walkable", "map_collide", "map_ground", "map_ray", "map_los", "map_visible", "map_draw", "map_spawn_count", "map_spawn", "map_free_count", "map_free_cell", "map_bfs")) assertTrue(f, "$f(" in h && "$f(" in c)
        val t = celdas(c); val w = Regex("MAP_W (\\d+)").find(h)!!.groupValues[1].toInt(); assertTrue(t.isNotEmpty() && t.all { it.length == w }); assertEquals(Regex("MAP_H (\\d+)").find(h)!!.groupValues[1].toInt(), t.size)
        fun libre(i: Int) = t[i / w][i % w] == '.'
        val a = numeros(c, "M_SP0"); val b = numeros(c, "M_SP1"); assertTrue(a.size >= 4 && b.size >= 4); assertTrue((a + b + numeros(c, "M_FREE")).all { libre(it) })
        // Se puede ir caminando de un equipo al otro.
        val seen = hashSetOf(a[0]); val q = ArrayDeque(listOf(a[0])); while (q.isNotEmpty()) { val i = q.removeFirst(); for ((dx, dz) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) { val x = i % w + dx; val z = i / w + dz; if (x in 0 until w && z in t.indices && libre(z * w + x) && seen.add(z * w + x)) q.addLast(z * w + x) } }
        assertTrue(b.all { it in seen }) }

    @Test fun contraataqueExplicaLoQueFalta() {
        fun falla(p: Project): String = try { ContraataqueExporter.export(p, ExportOptions()); "" } catch (e: ContraataqueExporter.ExportException) { e.message!! }
        val p = Ejemplos.mapa3d(); assertTrue("aparición" in falla(p.copy(markers = p.markers.filter { it.type != MarkerType.PLAYER_SPAWN })))
        // La etiqueta manda sobre el tipo de aparición.
        assertTrue("aparición" in falla(p.copy(markers = p.markers.map { if (it.type == MarkerType.ENEMY_SPAWN) it.copy(tag = "GIGN") else it })))
        val far = p.copy(objects = p.objects + p.objects[0].copy(id = "lejos", pos = Vec3(200f, 0f, 0f))); assertTrue("admite hasta" in falla(far)) }

    private fun distintos(a: Project, b: Project): Double { val box = a.sceneBounds()!!; var n = 0; var d = 0
        for (yaw in listOf(20f, 110f, 200f, 290f)) for (pitch in listOf(12f, 50f)) { val c = Camera(); c.frame(box); c.yaw = yaw; c.pitch = pitch; val x = SoftRenderer.render(a, 320, 240, c); val y = SoftRenderer.render(b, 320, 240, c)
            for (i in x.px.indices) { n++; val p = x.px[i]; val q = y.px[i]; if (abs(p.cr - q.cr) + abs(p.cg - q.cg) + abs(p.cb - q.cb) > 48) d++ } }
        return 100.0 * d / n }

    @Test fun optimizarSinPerdidaSeVeIgual() {
        for (p in listOf(Ejemplos.mapa3d(), Ejemplos.combinado())) { val r = Optimizer.run(p, OptLevel.EXACT); assertTrue(r.after.tris < r.before.tris); assertTrue(r.hidden > 0); val d = distintos(p, r.project); println("sin pérdida: ${r.before.tris} -> ${r.after.tris}, píxeles distintos ${"%.3f".format(d)} %"); assertTrue("cambian $d %", d < .3)
            assertEquals(p.objects.map { it.id }, r.project.objects.map { it.id }); assertEquals(p.collisions, r.project.collisions) } }

    @Test fun nivelesDeOptimizacion() {
        val p = Ejemplos.mapa3d(); val l = OptLevel.entries.map { Optimizer.run(p, it) }; assertTrue(l[1].after.tris <= l[0].after.tris && l[2].after.tris <= l[1].after.tris); assertTrue(l[2].after.texBytes < l[0].after.texBytes)
        for (r in l) println("${r.level.label}: ${"%.2f".format(distintos(p, r.project))} % de píxeles distintos") }

    @Test fun reducirRespetaElError() {
        // Un plano dividido queda en 2 triángulos; una textura discontinua no se toca.
        val b = MeshBuilder(); for (i in 0 until 6) for (j in 0 until 6) { val q = listOf(i to j, i to j + 1, i + 1 to j + 1, i + 1 to j).map { (x, z) -> b.v(Vec3(x.toFloat(), 0f, z.toFloat()), Vec3(0f, 1f, 0f), x / 6f, z / 6f, null) }; b.idx("*", q[0], q[1], q[2]); b.idx("*", q[0], q[2], q[3]) }
        val m = MeshOps.compact(b.build()); assertEquals(72, m.triCount); assertEquals(2, MeshReduce.reduce(m, 0f).triCount); assertTrue(MeshReduce.reduce(m, 0f, 2.5f).triCount > 2)
        val t = MeshOps.compact(m.with(uv = FloatArray(m.uv.size) { if (it % 2 == 0 && m.uv[it] > .5f) m.uv[it] * 3 else m.uv[it] })); assertTrue(MeshReduce.reduce(t, 0f).triCount > 2)
        // Un bulto de 5 cm se conserva con 2 cm de margen y desaparece con 10.
        val h = m.with(pos = FloatArray(m.pos.size) { if (it % 3 == 1 && m.pos[it - 1] == 3f && m.pos[it + 1] == 3f) .05f else m.pos[it] })
        assertTrue(MeshReduce.reduce(h, .02f).pos.filterIndexed { i, _ -> i % 3 == 1 }.max() > .04f); assertEquals(2, MeshReduce.reduce(h, .1f).triCount) }

    @Test fun contraataqueOptimizadoConservaChoques() {
        val p = Ejemplos.mapa3d(); fun parte(r: ExportResult, n: String) = String(r.files["map.c"]!!).substringAfter("$n[").substringBefore("};")
        fun tri(r: ExportResult) = Regex("(\\d+) triángulos").find(String(r.files["LEEME.txt"]!!))!!.groupValues[1].toInt()
        val a = ContraataqueExporter.export(p, ExportOptions()); val o = Optimizer.run(p, OptLevel.STRONG); val b = ContraataqueExporter.export(o.project, ExportOptions(source = p, tile = OptLevel.STRONG.tile))
        for (n in listOf("M_SOL", "M_TILES", "M_SP0", "M_SP1")) assertEquals(n, parte(a, n), parte(b, n)); assertTrue(tri(b) < tri(a)) }
}
