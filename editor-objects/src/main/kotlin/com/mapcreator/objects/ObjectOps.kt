package com.mapcreator.objects

import com.mapcreator.core.*

/** Crear, duplicar, agrupar, organizar y editar la geometría de los objetos. Cada función devuelve un proyecto nuevo. */
object ObjectOps {
    fun genOf(p: Project) = if (p.platform == Platform.PS1) Gen.PS1 else Gen.PS2

    private fun stockFor(k: PrimKind): Map<String, Stock> = when (k) {
        PrimKind.PLANE, PrimKind.FLOOR -> mapOf("*" to Stock.TILES); PrimKind.CUBE -> mapOf("*" to Stock.CRATE); PrimKind.WALL -> mapOf("*" to Stock.BRICK)
        PrimKind.TERRAIN -> mapOf("*" to Stock.GRASS); PrimKind.ROAD -> mapOf("*" to Stock.ASPHALT, "borde" to Stock.CURB)
        PrimKind.BUILDING -> mapOf("*" to Stock.PLASTER, "techo" to Stock.ROOF, "ventana" to Stock.GLASS, "puerta" to Stock.DOOR); else -> mapOf("*" to Stock.CONCRETE)
    }
    private fun roleFor(k: PrimKind) = when (k) { PrimKind.PLANE, PrimKind.FLOOR, PrimKind.ROAD -> Role.FLOOR; PrimKind.WALL -> Role.WALL; PrimKind.CEILING -> Role.CEILING; PrimKind.TERRAIN -> Role.TERRAIN; PrimKind.CUBE, PrimKind.COLUMN, PrimKind.PLATFORM -> Role.OBSTACLE; else -> Role.NONE }

    private fun mats(p0: Project, s: Map<String, Stock>, gen: Gen): Pair<Project, Map<String, String>> { var p = p0; val r = LinkedHashMap<String, String>(); for ((k, v) in s) { val (q, id) = Prefabs.material(p, v, gen); p = q; r[k] = id }; return p to r }

    fun uniqueName(p: Project, base: String): String { val names = p.objects.mapTo(HashSet()) { it.name }; if (base !in names) return base; var n = 2; while ("$base $n" in names) n++; return "$base $n" }

    fun addPrimitive(p: Project, kind: PrimKind, at: Vec3, layer: String, gen: Gen = genOf(p), space: Space = Space.ANY): Pair<Project, String> {
        val spec = Primitives.spec(kind, gen); val (q, m) = mats(p, stockFor(kind), gen)
        return addMesh(q, Primitives.build(spec), kind.label, at, layer, gen, m, "Construcción", roleFor(kind), spec, space)
    }

    fun addPrefab(p: Project, f: Prefab, at: Vec3, layer: String, gen: Gen = genOf(p)): Pair<Project, String> {
        val (q, m) = mats(p, f.slots, gen); val key = "${f.name} ${gen.name}"
        val shared = q.meshes.firstOrNull { it.name == key }
        val (r, mid) = if (shared != null) q to shared.id else MeshAsset(newId("me"), key, f.build(gen), gen).let { q.copy(meshes = q.meshes + it) to it.id }
        val o = SceneObject(newId("ob"), uniqueName(r, f.name), mid, f.category, at, layerId = layer, materials = m, gen = gen, role = f.role)
        return r.copy(objects = r.objects + o) to o.id
    }

    fun addMesh(p: Project, mesh: Mesh, name: String, at: Vec3, layer: String, gen: Gen, mats: Map<String, String>, category: String, role: Role = Role.NONE, prim: PrimSpec? = null, space: Space = Space.ANY, group: String? = null): Pair<Project, String> {
        val a = MeshAsset(newId("me"), name, mesh, gen)
        val o = SceneObject(newId("ob"), uniqueName(p, name), a.id, category, at, layerId = layer, materials = mats, gen = gen, role = role, prim = prim, space = space, groupId = group)
        return p.copy(meshes = p.meshes + a, objects = p.objects + o) to o.id
    }

    fun update(p: Project, ids: Collection<String>, f: (SceneObject) -> SceneObject): Project { val s = ids.toSet(); return p.copy(objects = p.objects.map { if (it.id in s) f(it) else it }) }

    /** Cambia la malla de un objeto; si otros la comparten, se crea una copia propia para no afectarlos. */
    fun setMesh(p: Project, id: String, mesh: Mesh, prim: PrimSpec? = null): Project {
        val o = p.objectMap[id] ?: return p
        val shared = p.objects.any { it.id != id && (it.meshId == o.meshId || it.lods.any { l -> l.meshId == o.meshId }) } || p.collisions.any { it.meshId == o.meshId }
        val old = p.meshMap[o.meshId]
        val a = MeshAsset(newId("me"), old?.name ?: o.name, mesh, o.gen)
        return p.copy(meshes = (if (shared) p.meshes else p.meshes.filter { it.id != o.meshId }) + a, objects = p.objects.map { if (it.id == id) it.copy(meshId = a.id, prim = prim) else it })
    }
    fun setPrim(p: Project, id: String, s: PrimSpec) = setMesh(p, id, Primitives.build(s), s)

    /** Duplica objetos, colisiones y marcadores; los grupos copiados son grupos nuevos. Devuelve los ids creados. */
    fun duplicate(p: Project, ids: Set<String>, offset: Vec3): Pair<Project, Set<String>> {
        val gm = HashMap<String, String>(); val om = HashMap<String, String>(); val out = LinkedHashSet<String>(); var groups = p.groups
        val names = p
        val no = p.objects.filter { it.id in ids }.map { o -> val n = newId("ob"); om[o.id] = n; out.add(n)
            val g = o.groupId?.let { g -> gm.getOrPut(g) { newId("gr") } }
            o.copy(id = n, name = uniqueName(names, o.name), pos = o.pos + offset, groupId = g, locked = false) }
        for ((a, b) in gm) groups = groups + (b to ((p.groups[a] ?: p.rooms.firstOrNull { it.id == a }?.name ?: "Grupo") + " copia"))
        val nc = p.collisions.filter { it.id in ids || it.objectId in om }.map { val n = newId("co"); out.add(n); it.copy(id = n, pos = it.pos + offset, objectId = it.objectId?.let { x -> om[x] ?: x }) }
        val nm = p.markers.filter { it.id in ids }.map { val n = newId("mk"); out.add(n); it.copy(id = n, pos = it.pos + offset, points = it.points.map { q -> q + offset }) }
        return p.copy(objects = p.objects + no, collisions = p.collisions + nc, markers = p.markers + nm, groups = groups) to out
    }

    fun delete(p: Project, ids: Set<String>): Project {
        val objs = p.objects.filter { it.id !in ids }; val left = objs.mapNotNull { it.groupId }.toSet()
        val rooms = p.rooms.filter { it.id in left }; val rid = rooms.map { it.id }.toSet()
        return prune(p.copy(objects = objs, collisions = p.collisions.filter { it.id !in ids && (it.objectId == null || it.objectId !in ids) }, markers = p.markers.filter { it.id !in ids },
            rooms = rooms, links = p.links.filter { it.a in rid && it.b in rid }, groups = p.groups.filterKeys { it in left }))
    }

    /** Quita mallas que ya no usa nadie. */
    fun prune(p: Project): Project {
        val used = HashSet<String>(); for (o in p.objects) { used.add(o.meshId); o.lods.forEach { used.add(it.meshId) } }; p.collisions.forEach { c -> c.meshId?.let { used.add(it) } }
        return if (p.meshes.all { it.id in used }) p else p.copy(meshes = p.meshes.filter { it.id in used })
    }

    fun group(p: Project, ids: Set<String>, name: String): Pair<Project, String> { val g = newId("gr"); return update(p, ids) { it.copy(groupId = g) }.copy(groups = p.groups + (g to name)) to g }
    fun ungroup(p: Project, ids: Set<String>): Project {
        val q = update(p, ids) { it.copy(groupId = null) }; val left = q.objects.mapNotNull { it.groupId }.toSet(); val rooms = q.rooms.filter { it.id in left }; val r = rooms.map { it.id }.toSet()
        return q.copy(groups = q.groups.filterKeys { it in left }, rooms = rooms, links = q.links.filter { it.a in r && it.b in r })
    }

    /** Une varios objetos en una sola malla (útil para bajar la cantidad de llamadas de dibujo). */
    fun join(p: Project, ids: Set<String>): Pair<Project, String>? {
        val l = p.objects.filter { it.id in ids && p.meshOf(it) != null }; if (l.size < 2) return null
        val c = l.mapNotNull { p.bounds(it) }.reduceOrNull { a, b -> a.union(b) } ?: return null; val org = Vec3(c.center.x, c.min.y, c.center.z)
        val mats = LinkedHashMap<String, String>(); val b = MeshBuilder()
        for (o in l) { b.m = Mat4.mul(Mat4.trs(org * -1f, Vec3.ZERO, Vec3.ONE), o.matrix)
            b.append(p.meshOf(o)!!) { s -> val m = p.materialOf(o, s)?.id; val key = m ?: "sin material"; if (m != null) mats[key] = m; key } }
        val (q, id) = addMesh(delete(p, l.map { it.id }.toSet()), MeshOps.compact(b.build()), "${l[0].name} unido", org, l[0].layerId, l[0].gen, mats, l[0].category, l[0].role)
        return q to id
    }

    /** Lleva posición, rotación y escala a la geometría, y centra el origen en la base. */
    fun applyTransform(p: Project, id: String): Project {
        val o = p.objectMap[id] ?: return p; val m = p.meshOf(o) ?: return p; val b = p.bounds(o) ?: return p; val org = Vec3(b.center.x, b.min.y, b.center.z)
        return update(setMesh(p, id, MeshOps.transform(m, Mat4.mul(Mat4.trs(org * -1f, Vec3.ZERO, Vec3.ONE), o.matrix))), listOf(id)) { it.copy(pos = org, rot = Vec3.ZERO, scale = Vec3.ONE) }
    }

    // ---- Subconjuntos: biblioteca personal y combinación de proyectos ----

    /** Proyecto mínimo con los objetos indicados y todo lo que usan. */
    fun subset(p: Project, ids: Set<String>, name: String): Project {
        val objs = p.objects.filter { it.id in ids }; val c = objs.mapNotNull { p.bounds(it) }.reduceOrNull { a, b -> a.union(b) }; val off = c?.let { Vec3(-it.center.x, -it.min.y, -it.center.z) } ?: Vec3.ZERO
        val cols = p.collisions.filter { it.objectId in ids || it.id in ids }
        val meshIds = objs.flatMap { o -> listOf(o.meshId) + o.lods.map { it.meshId } }.toSet() + cols.mapNotNull { it.meshId }; val mats = objs.flatMap { it.materials.values }.toSet(); val ml = p.materials.filter { it.id in mats }; val tx = ml.mapNotNull { it.textureId }.toSet()
        val gs = objs.mapNotNull { it.groupId }.toSet()
        return Project.create(name, p.platform, MapType.MAP_3D, 1, 1).copy(meshes = p.meshes.filter { it.id in meshIds }, materials = ml, textures = p.textures.filter { it.id in tx },
            objects = objs.map { it.copy(pos = it.pos + off, layerId = Layer.DEFAULT) }, collisions = cols.map { it.copy(pos = it.pos + off) }, groups = gs.associateWith { g -> p.groups[g] ?: p.rooms.firstOrNull { it.id == g }?.name ?: "Grupo" })
    }

    /**
     * Inserta el contenido 3D de otro proyecto (biblioteca, mapa de PS1, etc.) con ids nuevos.
     * Los recursos conservan su generación, por lo que un mapa PS1 se puede convertir después.
     */
    fun merge(p: Project, s: Project, at: Vec3, layer: String?, tag: String? = null): Pair<Project, Set<String>> {
        val ids = HashMap<String, String>(); fun id(x: String) = ids.getOrPut(x) { newId(x.substringBefore('_').take(3)) }
        val layers = if (layer == null) s.layers.map { it.copy(id = id("la_" + it.id), name = "${it.name} (${tag ?: s.name})") } else emptyList()
        fun lay(x: String) = layer ?: ids["la_$x"] ?: Layer.DEFAULT
        val objs = s.objects.map { o -> o.copy(id = id(o.id), meshId = id(o.meshId), pos = o.pos + at, layerId = lay(o.layerId), groupId = o.groupId?.let { id(it) }, materials = o.materials.mapValues { id(it.value) }, lods = o.lods.map { it.copy(meshId = id(it.meshId)) }) }
        val q = p.copy(meshes = p.meshes + s.meshes.map { it.copy(id = id(it.id)) }, textures = p.textures + s.textures.map { it.copy(id = id(it.id)) },
            materials = p.materials + s.materials.map { it.copy(id = id(it.id), textureId = it.textureId?.let { t -> id(t) }) }, objects = p.objects + objs, layers = p.layers + layers,
            collisions = p.collisions + s.collisions.map { c -> c.copy(id = id(c.id), pos = c.pos + at, meshId = c.meshId?.let { id(it) }, objectId = c.objectId?.let { id(it) }) },
            markers = p.markers + s.markers.map { m -> m.copy(id = id(m.id), pos = m.pos + at, points = m.points.map { it + at }) },
            rooms = p.rooms + s.rooms.map { it.copy(id = id(it.id), pos = it.pos + at) }, links = p.links + s.links.map { RoomLink(id(it.a), id(it.b)) }, groups = p.groups + s.groups.map { id(it.key) to it.value })
        return dedupe(q) to objs.map { it.id }.toSet()
    }

    /** Unifica texturas y materiales idénticos (mismo nombre y contenido) para no repetir memoria. */
    fun dedupe(p: Project): Project {
        val tm = HashMap<String, String>(); val ts = ArrayList<TextureAsset>(); val seen = HashMap<String, TextureAsset>()
        for (t in p.textures) { val k = "${t.name}|${t.image.w}|${t.image.h}|${t.bits}|${t.gen}|${t.image.px.contentHashCode()}"; val s = seen[k]; if (s != null && s.image.px.contentEquals(t.image.px)) tm[t.id] = s.id else { seen[k] = t; ts.add(t) } }
        val mm = HashMap<String, String>(); val ms = ArrayList<Material>(); val sm = HashMap<Material, String>()
        for (m0 in p.materials) { val m = m0.copy(textureId = m0.textureId?.let { tm[it] ?: it }); val k = m.copy(id = ""); val s = sm[k]; if (s != null) mm[m.id] = s else { sm[k] = m.id; ms.add(m) } }
        if (tm.isEmpty() && mm.isEmpty()) return p
        return p.copy(textures = ts, materials = ms, objects = p.objects.map { o -> o.copy(materials = o.materials.mapValues { mm[it.value] ?: it.value }) },
            map2d = p.map2d.copy(tiles = p.map2d.tiles.map { it.copy(textureId = it.textureId?.let { t -> tm[t] ?: t }) }, refTextureId = p.map2d.refTextureId?.let { tm[it] ?: it }))
    }
}
