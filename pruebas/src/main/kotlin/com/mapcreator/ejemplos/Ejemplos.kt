package com.mapcreator.ejemplos

import com.mapcreator.collision.CollisionOps
import com.mapcreator.conversion.*
import com.mapcreator.core.*
import com.mapcreator.map.*
import com.mapcreator.objects.*
import java.io.File

/** Genera los tres proyectos de ejemplo usando las mismas operaciones que la aplicación. */
object Ejemplos {
    private const val DATE = 1798156800000L
    private fun prefab(id: String) = Prefabs.all.first { it.id == id }
    private class B(var p: Project) {
        fun put(id: String, x: Float, z: Float, rot: Float = 0f, y: Float = 0f, gen: Gen = ObjectOps.genOf(p)): String { val (q, i) = ObjectOps.addPrefab(p, prefab(id), Vec3(x, y, z), p.layers[0].id, gen); p = ObjectOps.update(q, listOf(i)) { it.copy(rot = Vec3(0f, rot, 0f)) }; return i }
        fun prim(k: PrimKind, x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, rot: Float = 0f, extra: Float? = null, seg: Int? = null): String {
            val (q, i) = ObjectOps.addPrimitive(p, k, Vec3(x, y, z), p.layers[0].id); val s = q.objectMap[i]!!.prim!!; p = ObjectOps.update(ObjectOps.setPrim(q, i, s.copy(w = w, h = h, d = d, extra = extra ?: s.extra, seg = seg ?: s.seg)), listOf(i)) { it.copy(rot = Vec3(0f, rot, 0f)) }; return i }
        fun mark(t: MarkerType, x: Float, z: Float, tag: String = "", f: (Marker) -> Marker = { it }) { val (q, i) = SceneOps.addMarker(p, t, Vec3(x, 0f, z)); p = SceneOps.updateMarker(q, i) { f(if (tag.isEmpty()) it else it.copy(tag = tag)) } }
        fun solid(kind: CollisionKind = CollisionKind.BLOCKED) { for (o in p.objects) if (o.role == Role.OBSTACLE || o.role == Role.WALL) if (p.collisions.none { it.objectId == o.id }) p = CollisionOps.fromObject(p, o.id, CollisionShape.BOX, kind) }
    }

    fun mapa2d(): Project {
        val art = listOf(
            "################################", "#......#...........#...........#", "#......#...cc......#..c.....c..#", "#......#...cc......#...........#", "#..............p...............#", "#......#...........#..c.....c..#",
            "#......#...........#...........#", "####.#######..######..####..####", "#gggggggpp..............ggggggg#", "#gggcgggpp..c.......c...gggcggg#", "#gggggggpp..............ggggggg#", "#ggwwwwggpp.............ggggggg#",
            "#ggwwwwwgppppppppppppppppppppgg#", "#ggwwwwwgppppppppppppppppppppgg#", "#gggwwwggg....c....c....ggggggg#", "#gggggggg...............ggcgggg#", "####..#######..#####..##########", "#........#..........#..........#",
            "#..cc....#...c..c...#...cc.....#", "#..cc..................cc......#", "#........#...c..c...#..........#", "#........#..........#..........#", "#........#..........#..........#", "################################")
        var p = Project.create("Ejemplo mapa 2D", Platform.PS1, MapType.MAP_2D, 32, 24, DATE)
        val ids = mapOf('#' to 2, '.' to 1, 'g' to 3, 'w' to 4, 'p' to 6)
        // Cada tile recibe una textura de estilo PS1.
        val pats = mapOf(1 to Stock.TILES, 2 to Stock.BRICK, 3 to Stock.GRASS, 4 to Stock.WATER, 5 to Stock.CRATE, 6 to Stock.ASPHALT)
        for ((id, s) in pats) { val (q, m) = Prefabs.material(p, s, Gen.PS1); p = q.copy(map2d = q.map2d.copy(tiles = q.map2d.tiles.map { if (it.id == id) it.copy(textureId = q.materialMap[m]!!.textureId) else it }), materials = q.materials.filter { it.id != m }) }
        val m = p.map2d; val base = IntArray(m.w * m.h) { ids[art[it / m.w][it % m.w]] ?: 1 }; val det = IntArray(m.w * m.h) { if (art[it / m.w][it % m.w] == 'c') 5 else 0 }
        p = p.copy(map2d = TileOps.autoCollision(m.copy(layers = listOf(m.layers[0].copy(cells = base), m.layers[1].copy(cells = det)))))
        val b = B(p); b.mark(MarkerType.PLAYER_SPAWN, -13f, -9f); b.mark(MarkerType.ENEMY_SPAWN, 10f, 8f, "soldado"); return b.p
    }

    fun mapa3d(): Project {
        val b = B(Project.create("Ejemplo mapa 3D", Platform.PS2, MapType.MAP_3D, now = DATE)); val l = Layer.DEFAULT
        b.prim(PrimKind.PLANE, 0f, -.12f, 0f, 48f, 0f, 40f, seg = 6).let { i -> val (q, m) = Prefabs.material(b.p, Stock.GRASS, Gen.PS2); b.p = ObjectOps.update(q, listOf(i)) { it.copy(name = "Terreno exterior", materials = mapOf("*" to m), space = Space.EXTERIOR) } }
        val (p1, r1) = RoomOps.add(b.p, Vec3(-8f, 0f, -4f), 8f, 3.2f, 6f, l, false, "Sala de guardia"); val (p2, r2) = RoomOps.add(p1, Vec3(6f, 0f, -4f), 9f, 3.2f, 7f, l, false, "Depósito"); val (p3, r3) = RoomOps.add(p2, Vec3(-12f, 0f, 9f), 6f, 3.2f, 5f, l, false, "Sala de control")
        b.p = RoomOps.connect(RoomOps.connect(p3, r1, r2), r1, r3)
        b.p = RoomOps.update(b.p, r2) { it.copy(doors = it.doors + Doorway(Side.SOUTH, 2f, 2.4f, 2.6f)) }
        b.put("table", -9f, -5f); b.put("chair", -9f, -4.2f, 180f); b.put("shelf", -8f, -6.6f); b.put("bed", -11.2f, -3f)
        b.put("crates", 4f, -5.5f); b.put("crate", 8.8f, -6.4f, 12f); b.put("barrel", 9.6f, -1.5f); b.put("barrelred", 9f, -1.2f); b.put("metalbox", 3f, -1.4f, 90f); b.put("table", -12f, 8f); b.put("shelf", -10.2f, 11.2f)
        b.prim(PrimKind.ROAD, 8f, -.1f, 10f, 5f, .05f, 18f, 0f); b.put("truck", 8f, 10f, 180f); b.put("container", 15f, 5f, 25f); b.put("containeropen", 16f, 13f, 80f); b.put("sandbags", 4f, 6f); b.put("sandbags", 11.5f, 6f); b.put("jersey", 2f, 11f, 90f); b.put("tower", 19f, -8f); b.put("bunker", -2f, 13f, 180f)
        for ((x, z) in listOf(-20f to -14f, -14f to -15f, -3f to -14f, 14f to -15f, 21f to 2f, -20f to 4f, -21f to 15f)) b.put(if ((x.toInt() + z.toInt()) % 2 == 0) "tree" else "pine", x, z, x * 7)
        b.put("rockbig", -18f, -6f); b.put("rock", 20f, 16f)
        b.prim(PrimKind.PLATFORM, 0f, 0f, 5f, 4f, 1.2f, 3f); b.prim(PrimKind.STAIRS, 0f, 0f, 7.4f, 2f, 1.2f, 1.8f)
        b.mark(MarkerType.PLAYER_SPAWN, 8f, 17f); b.mark(MarkerType.ENEMY_SPAWN, -8f, -4f); b.mark(MarkerType.ENEMY_SPAWN, 6f, -4f); b.mark(MarkerType.ITEM_SPAWN, -12f, 9.5f, "botiquin"); b.mark(MarkerType.CHECKPOINT, 8f, 2f); b.mark(MarkerType.OBJECTIVE, -12f, 7f, "consola")
        b.mark(MarkerType.COMBAT, 8f, 7f); b.mark(MarkerType.ROUTE, 3f, 3f) { it.copy(points = listOf(Vec3(3f, 0f, 3f), Vec3(13f, 0f, 3f), Vec3(13f, 0f, 9f), Vec3(3f, 0f, 9f)), loop = true) }; b.mark(MarkerType.LIGHT, 6f, -4f) { it.copy(value = 7f, color = rgb(255, 210, 150)) }
        b.solid(); val floors = b.p.objects.filter { it.role == Role.FLOOR }.map { it.id }.toSet(); b.p = CollisionOps.walkable(b.p, floors, 45f, 400) ?: b.p
        val (q, _) = CollisionOps.add(b.p, CollisionShape.CYLINDER, CollisionKind.DAMAGE, Vec3(9f, 0f, -1.2f), Vec3(1.6f, 1f, 1.6f)); b.p = q
        b.p = Converter.makeLods(b.p, b.p.objects.filter { it.category == Prefabs.TREES || it.category == Prefabs.ROCKS || it.category == Prefabs.VEHICLES }.map { it.id }.toSet(), 18f, 40f)
        return b.p
    }

    fun combinado(): Project {
        // Escenario armado con recursos PS1...
        val a = B(Project.create("Base PS1", Platform.PS1, MapType.MAP_3D, now = DATE))
        a.prim(PrimKind.PLANE, 0f, 0f, 0f, 16f, 0f, 12f, seg = 4); a.prim(PrimKind.WALL, 0f, 0f, -6f, 16f, 3f, .3f); a.prim(PrimKind.WALL, -8f, 0f, 0f, 12f, 3f, .3f, 90f)
        a.put("container", -5f, -3f, 90f); a.put("crates", -1f, -4f); a.put("barrel", 2f, -4.5f); a.put("barrelred", 2.8f, -4.2f); a.put("car", 4f, 0f, 60f); a.put("tree", 6.5f, -4f); a.put("rock", -6f, 3f); a.put("sandbags", 0f, 3f)
        // ...se combina en un proyecto PS2: la mitad izquierda queda original y una copia se convierte de verdad.
        val b = B(Project.create("Ejemplo combinado PS1 + PS2", Platform.COMBINED, MapType.MAP_3D, now = DATE))
        val l1 = SceneOps.addLayer(b.p, "PS1 original"); val l2 = SceneOps.addLayer(l1.first, "PS1 convertido a PS2"); b.p = l2.first
        val (p1, _) = ObjectOps.merge(b.p, a.p, Vec3(-9f, 0f, 0f), l1.second); val (p2, ids) = ObjectOps.merge(p1, a.p, Vec3(9f, 0f, 0f), l2.second); b.p = Converter.toPs2(p2, ids, ToPs2(subdivide = 1)).project
        b.put("truck", 0f, 9f, 90f); b.put("tower", 0f, -10f); b.put("jersey", -3f, 6f); b.put("jersey", 3f, 6f)
        b.mark(MarkerType.PLAYER_SPAWN, 0f, 5f); b.mark(MarkerType.ENEMY_SPAWN, 12f, -2f); b.solid(); return b.p
    }

    fun todos() = listOf("ejemplo_mapa_2d" to mapa2d(), "ejemplo_mapa_3d" to mapa3d(), "ejemplo_combinado_ps1_ps2" to combinado())

    @JvmStatic fun main(a: Array<String>) { val dirs = a.map { File(it).apply { mkdirs() } }; for ((n, p) in todos()) { val b = ProjectFile.bytes(p); for (d in dirs) File(d, "$n.mcproj").writeBytes(b); println("$n: ${p.objects.size} objetos, ${p.triCount} triángulos, ${b.size / 1024} KB") } }
}
