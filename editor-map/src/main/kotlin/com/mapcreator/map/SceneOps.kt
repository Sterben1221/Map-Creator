package com.mapcreator.map

import com.mapcreator.core.*
import com.mapcreator.objects.ObjectOps
import com.mapcreator.objects.Prefabs
import com.mapcreator.objects.Stock
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2

/** Transformaciones de la selección (objetos, colisiones y marcadores) y elementos de juego. */
object SceneOps {
    fun center(p: Project, ids: Set<String>): Vec3? = bounds(p, ids)?.center
    fun bounds(p: Project, ids: Set<String>): Aabb? {
        val l = ArrayList<Aabb>()
        for (o in p.objects) if (o.id in ids) p.bounds(o)?.let { l.add(it) }
        for (c in p.collisions) if (c.id in ids) l.add(if (c.shape == CollisionShape.MESH) p.meshMap[c.meshId]?.mesh?.bounds?.let { Aabb(c.pos + it.min * c.size, c.pos + it.max * c.size) } ?: Aabb(c.pos, c.pos) else Aabb(c.pos - c.size * .5f, c.pos + c.size * .5f))
        for (m in p.markers) if (m.id in ids) { if (m.type == MarkerType.ROUTE) Aabb.of(m.points)?.let { l.add(it) } else { val (c, s) = Picking.markerBox(m); l.add(Aabb(c - s * .5f, c + s * .5f)) } }
        return l.reduceOrNull { a, b -> a.union(b) }
    }

    /** Habitaciones cuyos objetos están todos seleccionados. */
    private fun wholeRooms(p: Project, ids: Set<String>) = p.rooms.filter { r -> val g = p.objects.filter { it.groupId == r.id }; g.isNotEmpty() && g.all { it.id in ids } }

    fun move(p: Project, ids: Set<String>, d: Vec3): Project {
        if (d == Vec3.ZERO) return p
        val rooms = wholeRooms(p, ids).map { it.id }.toSet(); val free = p.objects.filter { it.id in ids && !p.isLocked(it) }.map { it.id }.toSet()
        return p.copy(objects = p.objects.map { if (it.id in free) it.copy(pos = it.pos + d) else it },
            collisions = p.collisions.map { if (it.id in ids || it.objectId in free) it.copy(pos = it.pos + d) else it },
            markers = p.markers.map { if (it.id in ids) it.copy(pos = it.pos + d, points = it.points.map { q -> q + d }) else it },
            rooms = if (rooms.isEmpty()) p.rooms else p.rooms.map { if (it.id in rooms) it.copy(pos = it.pos + d) else it })
    }

    /** Al girar o escalar una habitación deja de ser paramétrica y queda como grupo común. */
    private fun detachRooms(p: Project, ids: Set<String>): Project {
        val r = p.rooms.filter { x -> p.objects.any { it.groupId == x.id && it.id in ids } }; if (r.isEmpty()) return p; val s = r.map { it.id }.toSet()
        return p.copy(rooms = p.rooms.filter { it.id !in s }, links = p.links.filter { it.a !in s && it.b !in s }, groups = p.groups + r.associate { it.id to it.name })
    }

    /** Gira sobre un eje del mundo (0 X, 1 Y, 2 Z) alrededor de pivot. */
    fun rotate(p0: Project, ids: Set<String>, axis: Int, deg: Float, pivot: Vec3): Project {
        if (deg == 0f) return p0
        val p = detachRooms(p0, ids); val r = Mat4.trs(Vec3.ZERO, Vec3.ZERO.with(axis, deg), Vec3.ONE)
        fun q(v: Vec3) = pivot + Mat4.point(r, v - pivot)
        val free = p.objects.filter { it.id in ids && !p.isLocked(it) }.map { it.id }.toSet()
        return p.copy(objects = p.objects.map { if (it.id in free) it.copy(pos = q(it.pos), rot = euler(Mat4.mul(r, Mat4.trs(Vec3.ZERO, it.rot, Vec3.ONE)))) else it },
            collisions = p.collisions.map { if (it.id in ids || it.objectId in free) it.copy(pos = q(it.pos), rotY = if (axis == 1) wrap(it.rotY + deg) else it.rotY) else it },
            markers = p.markers.map { if (it.id in ids) it.copy(pos = q(it.pos), rotY = if (axis == 1) wrap(it.rotY + deg) else it.rotY, points = it.points.map { x -> q(x) }) else it })
    }
    fun wrap(a: Float): Float { var r = a % 360f; if (r > 180) r -= 360; if (r <= -180) r += 360; return r }

    /** Ángulos en el orden Y*X*Z a partir de una matriz de rotación pura. */
    fun euler(m: FloatArray): Vec3 {
        val k = (180 / Math.PI).toFloat(); val sx = (-m[9]).coerceIn(-1f, 1f); val x = asin(sx)
        fun c(v: Float): Float { val r = Math.round(v * 1000) / 1000f; return if (r == 0f) 0f else r }
        return if (abs(sx) < .99999f) Vec3(c(x * k), c(atan2(m[8], m[10]) * k), c(atan2(m[1], m[5]) * k)) else Vec3(c(x * k), c(atan2(-m[2], m[0]) * k), 0f)
    }

    fun scale(p0: Project, ids: Set<String>, f: Vec3, pivot: Vec3): Project {
        if (f == Vec3.ONE) return p0
        val p = detachRooms(p0, ids); fun q(v: Vec3) = pivot + (v - pivot) * f
        fun lim(v: Float) = if (abs(v) < .001f) .001f else v.coerceIn(-1000f, 1000f)
        val free = p.objects.filter { it.id in ids && !p.isLocked(it) }.map { it.id }.toSet()
        return p.copy(objects = p.objects.map { if (it.id in free) it.copy(pos = q(it.pos), scale = (it.scale * f).let { s -> Vec3(lim(s.x), lim(s.y), lim(s.z)) }) else it },
            collisions = p.collisions.map { if (it.id in ids || it.objectId in free) it.copy(pos = q(it.pos), size = Vec3.max(it.size * f, Vec3(.02f, .02f, .02f))) else it },
            markers = p.markers.map { if (it.id in ids) it.copy(pos = q(it.pos), size = Vec3.max(it.size * f, Vec3(.1f, .1f, .1f)), points = it.points.map { x -> q(x) }) else it })
    }

    fun snap(v: Float, g: Float) = if (g <= 0) v else Math.round(v / g) * g
    fun snap(v: Vec3, g: Float) = Vec3(snap(v.x, g), snap(v.y, g), snap(v.z, g))

    /** Apoya la selección sobre lo que tenga debajo o, si no hay nada, sobre Y = 0. */
    fun drop(p: Project, ids: Set<String>): Project {
        val b = bounds(p, ids) ?: return p; val c = b.center
        val below = p.copy(objects = p.objects.filter { it.id !in ids })
        val y = Picking.objects(Ray(Vec3(c.x, b.min.y + .05f, c.z), Vec3(0f, -1f, 0f)), below, true)?.point?.y ?: 0f
        return move(p, ids, Vec3(0f, y - b.min.y, 0f))
    }

    // ---- Elementos de juego ----
    fun addMarker(p: Project, t: MarkerType, at: Vec3): Pair<Project, String> {
        var n = p.markers.count { it.type == t } + 1; val names = p.markers.map { it.name }.toSet(); while ("${t.label} $n" in names) n++
        val size = when (t) { MarkerType.COMBAT, MarkerType.SAFE -> Vec3(8f, 3f, 8f); MarkerType.DOOR -> Vec3(1.6f, 2.2f, .3f); MarkerType.LADDER -> Vec3(1f, 3f, 1f); else -> Vec3(2f, 2f, 2f) }
        val m = Marker(newId("mk"), "${t.label} $n", t, if (t == MarkerType.LIGHT) at + Vec3(0f, 2.5f, 0f) else at, size = size, value = if (t == MarkerType.LIGHT) 8f else 0f,
            points = if (t == MarkerType.ROUTE) listOf(at, at + Vec3(3f, 0f, 0f)) else emptyList(), tag = when (t) { MarkerType.ENEMY_SPAWN -> "soldado"; MarkerType.ITEM_SPAWN -> "botiquin"; else -> "" })
        return p.copy(markers = p.markers + m) to m.id
    }
    fun updateMarker(p: Project, id: String, f: (Marker) -> Marker) = p.copy(markers = p.markers.map { if (it.id == id) f(it) else it })

    fun addLayer(p: Project, name: String) = Layer(newId("la"), name).let { p.copy(layers = p.layers + it) to it.id }
    /** Elimina una capa y pasa su contenido a la primera que quede. */
    fun deleteLayer(p: Project, id: String): Project { if (p.layers.size < 2) return p; val rest = p.layers.filter { it.id != id }; return p.copy(layers = rest, objects = p.objects.map { if (it.layerId == id) it.copy(layerId = rest[0].id) else it }) }
}

/** Habitaciones paramétricas con aberturas y pasillos. */
object RoomOps {
    const val T = .2f
    const val CAT = "Habitación"
    private const val DW = 1.6f
    class ConnectException(msg: String) : Exception(msg)

    fun add(p: Project, at: Vec3, w: Float, h: Float, d: Float, layer: String, ceiling: Boolean = true, name: String? = null): Pair<Project, String> {
        val r = Room(newId("ro"), name ?: "Habitación ${p.rooms.count { !it.corridor } + 1}", at, w.coerceIn(1f, 200f), h.coerceIn(1f, 50f), d.coerceIn(1f, 200f), ceiling = ceiling)
        return rebuild(p.copy(rooms = p.rooms + r), r.id, layer) to r.id
    }
    fun update(p: Project, id: String, f: (Room) -> Room) = rebuild(p.copy(rooms = p.rooms.map { if (it.id == id) f(it) else it }), id)
    private fun len(r: Room, s: Side) = if (s.dx == 0) r.w else r.d
    private fun open(r: Room, s: Side) = r.doors.any { it.side == s && it.width >= len(r, s) - .01f }

    /** Regenera suelo, techo y paredes conservando los materiales que el usuario haya asignado a cada pieza. */
    fun rebuild(p0: Project, id: String, layer: String? = null): Project {
        val r = p0.rooms.firstOrNull { it.id == id } ?: return p0
        val old = p0.objects.filter { it.groupId == id && it.category == CAT }.associateBy { it.name.substringBefore(" · ") }
        val lay = layer ?: old.values.firstOrNull()?.layerId ?: Layer.DEFAULT; val gen = ObjectOps.genOf(p0)
        var p = p0.copy(objects = p0.objects.filter { !(it.groupId == id && it.category == CAT) })
        val oe = if (open(r, Side.EAST)) 0f else T; val ow = if (open(r, Side.WEST)) 0f else T; val on = if (open(r, Side.NORTH)) 0f else T; val os = if (open(r, Side.SOUTH)) 0f else T
        fun part(name: String, role: Role, stock: Stock, off: Vec3, f: MeshBuilder.() -> Unit) {
            val m = MeshOps.compact(MeshBuilder().apply(f).build()); if (m.triCount == 0) return
            val o = old[name]; val mats = o?.materials ?: Prefabs.material(p, stock, gen).let { p = it.first; mapOf("*" to it.second) }
            val a = MeshAsset(newId("me"), "$name ${r.name}", m, gen)
            p = p.copy(meshes = p.meshes + a, objects = p.objects + SceneObject(o?.id ?: newId("ob"), "$name · ${r.name}", a.id, CAT, r.pos + off, layerId = lay, groupId = id, materials = mats, visible = o?.visible ?: true, gen = gen, role = role, space = Space.INTERIOR))
        }
        val x = r.w / 2; val z = r.d / 2
        part("Suelo", Role.FLOOR, Stock.TILES, Vec3.ZERO) { box("principal", Vec3(-x - ow, -.1f, -z - on), Vec3(x + oe, 0f, z + os)) }
        if (r.ceiling) part("Techo", Role.CEILING, Stock.PLASTER, Vec3(0f, r.h, 0f)) { box("principal", Vec3(-x - ow, 0f, -z - on), Vec3(x + oe, .1f, z + os)) }
        for (s in Side.entries) {
            if (open(r, s)) continue
            val hl = len(r, s) / 2; val a0 = if (s.dx == 0) -hl - ow else -hl; val a1 = if (s.dx == 0) hl + oe else hl
            val holes = r.doors.filter { it.side == s }.map { d -> Triple((d.offset - d.width / 2).coerceIn(-hl, hl), (d.offset + d.width / 2).coerceIn(-hl, hl), d.height.coerceAtMost(r.h)) }.filter { it.second - it.first > .05f }.sortedBy { it.first }
            part("Pared ${mapOf(Side.NORTH to "norte", Side.SOUTH to "sur", Side.EAST to "este", Side.WEST to "oeste")[s]}", Role.WALL, Stock.BRICK, Vec3(s.dx * (x + T / 2), 0f, s.dz * (z + T / 2))) {
                fun seg(a: Float, b: Float, y0: Float, y1: Float) { if (b - a > .005f && y1 - y0 > .005f) if (s.dx == 0) box("principal", Vec3(a, y0, -T / 2), Vec3(b, y1, T / 2)) else box("principal", Vec3(-T / 2, y0, a), Vec3(T / 2, y1, b)) }
                var c = a0
                for ((l, rr, hh) in holes) { val st = maxOf(l, c); seg(c, st, 0f, r.h); if (rr > st) { seg(st, rr, hh, r.h); c = rr } }
                seg(c, a1, 0f, r.h)
            }
        }
        return ObjectOps.prune(p)
    }

    /** Conecta dos habitaciones: abre puertas y, si hace falta, construye un pasillo recto o en L. */
    fun connect(p: Project, a: String, b: String): Project {
        val ra = p.rooms.firstOrNull { it.id == a } ?: throw ConnectException("Elegí dos habitaciones"); val rb = p.rooms.firstOrNull { it.id == b } ?: throw ConnectException("Elegí dos habitaciones")
        if (a == b) throw ConnectException("Elegí dos habitaciones distintas")
        if (p.links.any { setOf(it.a, it.b) == setOf(a, b) }) throw ConnectException("Esas habitaciones ya están conectadas")
        if (abs(ra.pos.y - rb.pos.y) > .05f) throw ConnectException("Los suelos están a distinta altura. Igualalos o uní los niveles con una rampa o escalera")
        val lay = p.objects.firstOrNull { it.groupId == a }?.layerId ?: Layer.DEFAULT
        val q = straight(p, ra, rb, lay) ?: corner(p, ra, rb, lay) ?: throw ConnectException("No hay espacio para un pasillo entre ellas: se superponen o están demasiado cerca en diagonal. Separalas un poco")
        return q.copy(links = q.links + RoomLink(a, b))
    }

    private fun door(p: Project, r: String, d: Doorway) = update(p, r) { it.copy(doors = it.doors + d) }

    private fun straight(p: Project, a: Room, b: Room, lay: String): Project? {
        for (alongX in listOf(true, false)) {
            fun c(r: Room) = if (alongX) r.pos.x else r.pos.z
            fun l(r: Room) = if (alongX) r.w else r.d
            fun s(r: Room) = if (alongX) r.pos.z else r.pos.x
            fun sl(r: Room) = if (alongX) r.d else r.w
            val (f, g) = if (c(a) < c(b)) a to b else b to a
            val lo = maxOf(s(a) - sl(a) / 2, s(b) - sl(b) / 2); val hi = minOf(s(a) + sl(a) / 2, s(b) + sl(b) / 2); if (hi - lo < DW - .001f) continue
            val g0 = c(f) + l(f) / 2 + T; val g1 = c(g) - l(g) / 2 - T; val gap = g1 - g0; if (gap < -T - .01f) continue
            val m = (lo + hi) / 2; val sf = if (alongX) Side.EAST else Side.SOUTH; val y = a.pos.y
            var q = door(door(p, f.id, Doorway(sf, m - s(f), DW)), g.id, Doorway(sf.opposite, m - s(g), DW))
            if (gap > .02f) {
                val mid = (g0 + g1) / 2; val h = minOf(2.6f, a.h, b.h)
                val r = Room(newId("ro"), "Pasillo ${q.rooms.count { it.corridor } + 1}", if (alongX) Vec3(mid, y, m) else Vec3(m, y, mid), if (alongX) gap else DW, h, if (alongX) DW else gap, listOf(Doorway(sf, 0f, DW, h), Doorway(sf.opposite, 0f, DW, h)), a.ceiling && b.ceiling, true)
                q = rebuild(q.copy(rooms = q.rooms + r), r.id, lay)
            }
            val at = if (alongX) Vec3(g0 - T / 2, y, m) else Vec3(m, y, g0 - T / 2)
            val (q2, mk) = SceneOps.addMarker(q, MarkerType.DOOR, at)
            return SceneOps.updateMarker(q2, mk) { it.copy(rotY = if (alongX) 90f else 0f, tag = "${f.name} / ${g.name}") }
        }
        return null
    }

    private fun corner(p: Project, a: Room, b: Room, lay: String): Project? {
        for ((x, z) in listOf(b.pos.x to a.pos.z, a.pos.x to b.pos.z)) {
            val c = Room(newId("ro"), "Esquina ${p.rooms.count { it.corridor } + 1}", Vec3(x, a.pos.y, z), DW, minOf(2.6f, a.h, b.h), DW, ceiling = a.ceiling && b.ceiling, corridor = true)
            fun clear(r: Room) = abs(r.pos.x - x) >= r.w / 2 + DW / 2 + 2 * T || abs(r.pos.z - z) >= r.d / 2 + DW / 2 + 2 * T
            if (!clear(a) || !clear(b)) continue
            val q = rebuild(p.copy(rooms = p.rooms + c), c.id, lay)
            val q1 = straight(q, q.rooms.first { it.id == a.id }, c, lay) ?: continue
            return straight(q1, q1.rooms.first { it.id == b.id }, q1.rooms.first { it.id == c.id }, lay) ?: continue
        }
        return null
    }
}
