package com.mapcreator.map

import com.mapcreator.collision.CollisionOps
import com.mapcreator.core.*
import com.mapcreator.objects.ObjectOps
import com.mapcreator.objects.Prefab
import com.mapcreator.objects.Prefabs
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Lo que se está por colocar tocando el mapa. */
sealed class Piece(val label: String) {
    class Prim(val kind: PrimKind, val gen: Gen, val space: Space) : Piece(kind.label)
    class Object(val prefab: Prefab, val gen: Gen) : Piece(prefab.name)
    class RoomBox(val w: Float, val h: Float, val d: Float, val ceiling: Boolean) : Piece("Habitación")
    class Mark(val type: MarkerType) : Piece(type.label)
    class Volume(val shape: CollisionShape, val kind: CollisionKind, val size: Vec3) : Piece("Colisión ${kind.label.lowercase()}")
    class Library(val scene: Project) : Piece(scene.name)

    /** true si arrastrar define el tamaño; si no, la pieza sigue al dedo. */
    val stretches: Boolean get() = when (this) {
        is Prim -> kind != PrimKind.COLUMN; is RoomBox, is Volume -> true; is Mark -> type.zone && type != MarkerType.DOOR && type != MarkerType.LADDER || type == MarkerType.ROUTE; else -> false }
}

/** Línea que muestra en el visor dónde se pegó una pieza. */
class Guide(val a: Vec3, val b: Vec3)

/** Imanes: pegan caras y bordes de piezas cercanas. Trabaja con piezas en ángulo recto; las giradas en diagonal se ignoran. */
object Magnet {
    class Result(val delta: Vec3, val onX: Boolean, val onY: Boolean, val onZ: Boolean, val guides: List<Guide>)

    fun square(o: SceneObject): Boolean { fun r(a: Float): Boolean { val m = abs(a % 90f); return m < .05f || m > 89.95f }; return r(o.rot.x) && r(o.rot.y) && r(o.rot.z) }

    private fun targets(p: Project, skip: Set<String>): List<Aabb> = p.objects.mapNotNull { o -> if (o.id in skip || !p.isVisible(o) || o.role == Role.TERRAIN || !square(o)) null else p.bounds(o) }
    private fun gap(a: Aabb, b: Aabb, k: Int) = maxOf(b.min[k] - a.max[k], a.min[k] - b.max[k])

    /** Corrección para que m quede pegada o alineada con lo que tenga a menos de radius. */
    fun adjust(p: Project, skip: Set<String>, m: Aabb, radius: Float, vertical: Boolean = false): Result {
        val near = targets(p, skip); val d = FloatArray(3); val on = BooleanArray(3); val guides = ArrayList<Guide>()
        for (k in if (vertical) intArrayOf(0, 1, 2) else intArrayOf(0, 2)) {
            var best = Float.MAX_VALUE; var at = 0f; var hit: Aabb? = null
            for (t in near) {
                val others = (0..2).filter { it != k }; val side = others.maxOf { gap(m, t, it) }
                // Pegar exige estar enfrente; alinear bordes acepta piezas un poco más separadas.
                fun test(from: Float, to: Float, weight: Float, reach: Float) { val v = to - from; if (side <= reach && abs(v) <= radius && abs(v) * weight < best) { best = abs(v) * weight; d[k] = v; at = to; hit = t } }
                test(m.min[k], t.max[k], .8f, minOf(radius, .2f)); test(m.max[k], t.min[k], .8f, minOf(radius, .2f))
                if (k != 1) { test(m.min[k], t.min[k], 1f, 2f); test(m.max[k], t.max[k], 1f, 2f); test(m.center[k], t.center[k], 1.3f, 1f) }
            }
            hit?.let { t -> on[k] = true; val o = if (k == 0) 2 else 0; val y = maxOf(m.min.y, t.min.y) + .03f
                val base = if (k == 1) Vec3(m.center.x, at, m.center.z) else Vec3(0f, y, 0f).with(k, at)
                guides.add(Guide(base.with(o, minOf(m.min[o], t.min[o])), base.with(o, maxOf(m.max[o], t.max[o])))) }
        }
        return Result(Vec3(d[0], d[1], d[2]), on[0], on[1], on[2], guides)
    }

    /** Lleva cada coordenada horizontal de un punto a la cara más cercana; null en los ejes sin nada cerca. */
    fun faces(p: Project, q: Vec3, radius: Float): Pair<Float?, Float?> {
        val near = targets(p, emptySet())
        fun axis(k: Int): Float? { val o = if (k == 0) 2 else 0; var r: Float? = null; var bd = radius
            for (t in near) if (q[o] > t.min[o] - 1f && q[o] < t.max[o] + 1f && q.y > t.min.y - .3f && q.y < t.max.y + .3f) for (v in floatArrayOf(t.min[k], t.max[k])) if (abs(v - q[k]) < bd) { bd = abs(v - q[k]); r = v }
            return r }
        return axis(0) to axis(2)
    }
}

/** Coloca piezas en el punto tocado, o con el tamaño que marca el arrastre. */
object Placer {
    class Surface(val point: Vec3, val normal: Vec3, val objectId: String?)
    class Settings(val step: Float, val magnet: Boolean, val radius: Float, val layer: String, val rot: Float = 0f)
    class Result(val project: Project, val ids: Set<String>, val guides: List<Guide> = emptyList())

    /** Punto bajo el dedo: lo primero que toca el rayo o, si no hay nada, el plano del suelo. */
    fun surface(p: Project, r: Ray): Surface? {
        val h = Picking.objects(r, p, true)
        if (h == null) { val q = Picking.plane(r, Vec3.ZERO, Vec3(0f, 1f, 0f)) ?: return null; return if ((q - r.o).length() > 900f) null else Surface(q, Vec3(0f, 1f, 0f), null) }
        val o = p.objectMap[h.id]!!; val m = p.meshOf(o)!!; val f = MeshOps.flat(m); val i = h.tri * 3
        val a = Mat4.point(o.matrix, m.p(f[i])); var n = (Mat4.point(o.matrix, m.p(f[i + 1])) - a).cross(Mat4.point(o.matrix, m.p(f[i + 2])) - a).normalized(); if (n.dot(r.d) > 0) n = n * -1f
        return Surface(h.point, n, h.id)
    }

    /** Altura de lo que hay debajo de un punto. */
    private fun ground(p: Project, q: Vec3) = Picking.objects(Ray(q + Vec3(0f, .02f, 0f), Vec3(0f, -1f, 0f)), p, true)?.point?.y ?: 0f
    private fun grid(v: Float, s: Settings) = SceneOps.snap(v, s.step)
    private fun norm(a: Float): Float { val r = Math.round(SceneOps.wrap(a) * 1000) / 1000f; return if (r == 0f) 0f else r }

    /** end = punto del arrastre a la misma altura que el inicio; null = colocar con la medida normal. */
    fun place(p: Project, piece: Piece, from: Surface, end: Vec3?, s: Settings): Result {
        if (piece is Piece.Object && (piece.prefab.category == Prefabs.DOORS || piece.prefab.category == Prefabs.WINDOWS)) attach(p, piece, from, s)?.let { return it }
        val up = from.normal.y > .5f; val side = Vec3(from.normal.x, 0f, from.normal.z).let { if (up || it.length() < .3f) null else it.normalized() }
        val y = if (up || from.objectId == null) from.point.y else ground(p, from.point + (side ?: Vec3.ZERO) * .05f)
        val a = from.point.copy(y = if (abs(y) < 1e-4f) 0f else y)
        return if (end != null && piece.stretches) stretch(p, piece, a, end.copy(y = a.y), from.objectId != null, s) else single(p, piece, a, side, from.objectId != null, s)
    }

    private fun single(p: Project, piece: Piece, a: Vec3, side: Vec3?, onObject: Boolean, s: Settings): Result {
        val at = Vec3(grid(a.x, s), a.y, grid(a.z, s))
        var (q, ids) = create(p, piece, at, null, s); val turn = norm(s.rot)
        if (turn != 0f && piece !is Piece.RoomBox) q = SceneOps.rotate(q, ids, 1, turn, at)
        q = SceneOps.move(q, ids, Vec3(0f, lift(p, piece, SceneOps.bounds(q, ids), a.y, onObject), 0f))
        if (piece is Piece.Mark) return Result(q, ids)
        var b = SceneOps.bounds(q, ids) ?: return Result(q, ids)
        // Tocar la cara de una pared apoya la pieza contra esa cara.
        if (side != null) for (k in intArrayOf(0, 2)) if (abs(side[k]) > .95f) { val d = Vec3.ZERO.with(k, a[k] - if (side[k] > 0) b.min[k] else b.max[k]); q = SceneOps.move(q, ids, d); b = Aabb(b.min + d, b.max + d) }
        if (!s.magnet) return Result(q, ids)
        val m = Magnet.adjust(q, ids, b, s.radius); return Result(SceneOps.move(q, ids, m.delta), ids, m.guides)
    }

    /** Ajuste vertical: los suelos quedan al ras y los techos, sobre las paredes que tengan debajo. */
    private fun lift(p: Project, piece: Piece, b: Aabb?, y: Float, onObject: Boolean): Float {
        val k = (piece as? Piece.Prim)?.kind ?: return 0f
        return when (k) { PrimKind.FLOOR -> if (onObject) 0f else -PrimKind.FLOOR.h; PrimKind.PLANE -> if (onObject) .02f else 0f
            PrimKind.CEILING -> { val top = if (b == null) null else p.objects.filter { it.role == Role.WALL && p.isVisible(it) }.mapNotNull { p.bounds(it) }.filter { w -> w.max.x > b.min.x - .3f && w.min.x < b.max.x + .3f && w.max.z > b.min.z - .3f && w.min.z < b.max.z + .3f && w.max.y > y + 1f }.maxOfOrNull { it.max.y }; (top ?: (y + 3f)) - y }
            else -> 0f }
    }

    private fun create(p: Project, piece: Piece, at: Vec3, size: Vec3?, s: Settings): Pair<Project, Set<String>> = when (piece) {
        is Piece.Prim -> { val (q, id) = ObjectOps.addPrimitive(p, piece.kind, at, s.layer, piece.gen, piece.space); (if (size == null) q else ObjectOps.setPrim(q, id, q.objectMap[id]!!.prim!!.let { it.copy(w = size.x, d = size.z, h = if (piece.kind == PrimKind.CUBE) minOf(size.x, size.z).coerceAtMost(3f) else it.h) })) to setOf(id) }
        is Piece.Object -> { val (q, id) = ObjectOps.addPrefab(p, piece.prefab, at, s.layer, piece.gen); q to setOf(id) }
        is Piece.RoomBox -> { val (q, id) = RoomOps.add(p, at, size?.x ?: piece.w, piece.h, size?.z ?: piece.d, s.layer, piece.ceiling); q to q.objects.filter { it.groupId == id }.map { it.id }.toSet() }
        is Piece.Mark -> { val (q, id) = SceneOps.addMarker(p, piece.type, at); (if (size == null) q else SceneOps.updateMarker(q, id) { it.copy(size = Vec3(size.x, it.size.y, size.z)) }) to setOf(id) }
        is Piece.Volume -> { val (q, id) = CollisionOps.add(p, piece.shape, piece.kind, at, if (size == null) piece.size else if (piece.shape == CollisionShape.CYLINDER) maxOf(size.x, size.z).let { Vec3(it, piece.size.y, it) } else Vec3(size.x, piece.size.y, size.z)); q to setOf(id) }
        is Piece.Library -> ObjectOps.merge(p, piece.scene, at, s.layer)
    }

    private fun stretch(p: Project, piece: Piece, a: Vec3, b: Vec3, onObject: Boolean, s: Settings): Result {
        if (piece is Piece.Mark && piece.type == MarkerType.ROUTE) { val x = Vec3(grid(a.x, s), a.y, grid(a.z, s)); val y = Vec3(grid(b.x, s), a.y, grid(b.z, s)); val (q, id) = SceneOps.addMarker(p, piece.type, x); return Result(SceneOps.updateMarker(q, id) { it.copy(points = listOf(x, y)) }, setOf(id)) }
        val k = (piece as? Piece.Prim)?.kind
        if (k == PrimKind.WALL) return wall(p, piece, a, b, s)
        if (k == PrimKind.ROAD || k == PrimKind.STAIRS || k == PrimKind.RAMP) return along(p, piece, a, b, onObject, s)
        // Rectángulo entre dos esquinas; cada lado se pega a la cara más cercana o a la cuadrícula.
        fun corner(q: Vec3): Vec3 { val f = if (s.magnet) Magnet.faces(p, q, s.radius) else null to null; return Vec3(f.first ?: grid(q.x, s), q.y, f.second ?: grid(q.z, s)) }
        val c0 = corner(a); val c1 = corner(b); val min = if (piece is Piece.RoomBox) 1f else maxOf(s.step, .1f)
        fun span(u: Float, v: Float): Pair<Float, Float> { val l = maxOf(abs(v - u), min); return (u + (if (v < u) -l else l) / 2) to l }
        val (cx, w) = span(c0.x, c1.x); val (cz, d) = span(c0.z, c1.z)
        val (q, ids) = create(p, piece, Vec3(cx, a.y, cz), Vec3(w, 0f, d), s)
        return Result(SceneOps.move(q, ids, Vec3(0f, lift(p, piece, SceneOps.bounds(q, ids), a.y, onObject), 0f)), ids)
    }

    /** Dirección del arrastre: prefiere ángulos rectos y, con ajuste activo, usa pasos de 15 grados. */
    private fun direction(a: Vec3, b: Vec3, s: Settings): Pair<Float, Float> {
        val dx = b.x - a.x; val dz = b.z - a.z; val l = sqrt(dx * dx + dz * dz); var g = Math.toDegrees(atan2(dz.toDouble(), dx.toDouble())).toFloat()
        if (s.step > 0) { val r = Math.round(g / 90f) * 90f; g = if (abs(g - r) < 20f) r else Math.round(g / 15f) * 15f }
        val rad = Math.toRadians(g.toDouble()); return g to grid((dx * cos(rad) + dz * sin(rad)).toFloat(), s).coerceAtLeast(maxOf(s.step, .2f))
    }

    private fun along(p: Project, piece: Piece.Prim, a0: Vec3, b: Vec3, onObject: Boolean, s: Settings): Result {
        val a = Vec3(grid(a0.x, s), a0.y, grid(a0.z, s)); val (g, l) = direction(a, b, s); val r = Math.toRadians(g.toDouble()); val dir = Vec3(cos(r).toFloat(), 0f, sin(r).toFloat())
        val spec = PrimKind.entries.first { it == piece.kind }; val (q, ids) = create(p, piece, a + dir * (l / 2), Vec3(spec.w, 0f, l), s)
        // Estas piezas avanzan hacia -Z en su espacio local: la parte alta queda donde termina el arrastre.
        val out = ObjectOps.update(q, ids) { it.copy(rot = Vec3(0f, norm(-g - 90f), 0f)) }
        if (!s.magnet || abs(g % 90f) > .05f) return Result(out, ids)
        val bb = SceneOps.bounds(out, ids)!!; val m = Magnet.adjust(out, ids, bb, minOf(s.radius, .3f)); return Result(SceneOps.move(out, ids, m.delta), ids, m.guides)
    }

    // ---- Paredes: extremos unidos sin huecos ni superposición ----

    private class Wall(val o: SceneObject, val axis: Int, val lo: Float, val hi: Float, val c: Float, val t: Float)
    private fun walls(p: Project, y: Float) = p.objects.mapNotNull { o -> val s = o.prim
        if (s == null || s.kind != PrimKind.WALL || o.scale != Vec3.ONE || !Magnet.square(o) || o.rot.x != 0f || o.rot.z != 0f || abs(o.pos.y - y) > .05f || !p.isVisible(o)) null
        else { val ax = if (Math.round(o.rot.y / 90f) % 2 == 0) 0 else 2; Wall(o, ax, o.pos[ax] - s.w / 2, o.pos[ax] + s.w / 2, o.pos[2 - ax], s.d) } }

    /** Punto de unión: el de la cuadrícula si ya cae sobre una pared; si no, el extremo de pared más cercano. */
    private fun node(p: Project, q: Vec3, s: Settings): Vec3 {
        val g = Vec3(grid(q.x, s), q.y, grid(q.z, s)); if (!s.magnet) return g
        val l = walls(p, q.y); fun on(w: Wall, v: Vec3) = v[w.axis] > w.lo - .02f && v[w.axis] < w.hi + .02f && abs(v[2 - w.axis] - w.c) < w.t / 2 + .02f
        if (s.step > 0 && l.any { on(it, g) }) return g
        return l.flatMap { w -> listOf(w.lo, w.hi).map { Vec3(0f, q.y, 0f).with(w.axis, it).with(2 - w.axis, w.c) } }.minByOrNull { (it - q).length() }?.takeIf { (it - q).length() < s.radius } ?: g
    }

    private fun extend(p: Project, w: Wall, lo: Float, hi: Float): Project {
        val dl = hi - lo - (w.hi - w.lo); val shift = Vec3.ZERO.with(w.axis, (lo + hi) / 2 - (w.lo + w.hi) / 2); if (abs(dl) < 1e-4f) return p
        val q = ObjectOps.update(ObjectOps.setPrim(p, w.o.id, w.o.prim!!.let { it.copy(w = it.w + dl) }), listOf(w.o.id)) { it.copy(pos = it.pos + shift) }
        return q.copy(collisions = q.collisions.map { if (it.objectId == w.o.id && it.shape == CollisionShape.BOX) it.copy(pos = it.pos + shift, size = it.size.copy(x = it.size.x + dl)) else it })
    }

    /** Resuelve un extremo de la pared nueva. dir = +1 o -1, hacia dónde sigue la pared desde el nudo. */
    private fun join(p: Project, n: Vec3, axis: Int, dir: Float, t: Float): Pair<Project, Float> {
        val near = walls(p, n.y).filter { w -> abs(n[2 - w.axis] - w.c) < w.t / 2 + .02f && n[w.axis] > w.lo - .02f && n[w.axis] < w.hi + .02f }
        near.firstOrNull { it.axis != axis }?.let { w -> val c = n[w.axis]
            // La pared existente cubre la esquina completa y la nueva arranca en su cara.
            val hi = if (w.hi < c + t / 2) c + t / 2 else w.hi; val lo = if (w.lo > c - t / 2) c - t / 2 else w.lo
            return extend(p, w, lo, hi) to w.c + dir * w.t / 2 }
        near.firstOrNull { it.axis == axis }?.let { w -> return p to if (dir > 0) maxOf(n[axis], w.hi) else minOf(n[axis], w.lo) }
        return p to n[axis]
    }

    private fun wall(p: Project, piece: Piece, a0: Vec3, b0: Vec3, s: Settings): Result {
        val a = node(p, a0, s); val b = node(p, b0, s); val (g, l0) = direction(a, b, s); val t = PrimKind.WALL.d; val r = Math.toRadians(g.toDouble())
        if (!s.magnet || abs(g % 90f) > .05f) { val (q, ids) = create(p, piece, a + Vec3(cos(r).toFloat(), 0f, sin(r).toFloat()) * (l0 / 2), Vec3(l0, 0f, t), s); return Result(ObjectOps.update(q, ids) { it.copy(rot = Vec3(0f, norm(-g), 0f)) }, ids) }
        val axis = if (Math.round(g / 90f) % 2 == 0) 0 else 2; val dir = if (b[axis] >= a[axis]) 1f else -1f
        // El extremo final conserva la posición exacta del nudo aunque no esté en la cuadrícula.
        val len = abs(b[axis] - a[axis]).let { if (it < .2f) l0 else it }; val e = a.with(axis, a[axis] + dir * len)
        val (p1, s0) = join(p, a, axis, dir, t); val (p2, s1) = join(p1, e, axis, -dir, t); val l = (s1 - s0) * dir
        val (q, u0, u1) = if (l < .1f) Triple(p, a[axis], e[axis]) else Triple(p2, s0, s1)
        val at = a.with(axis, (u0 + u1) / 2); val (z, ids) = create(q, piece, at, Vec3(abs(u1 - u0), 0f, t), s)
        val y = a.y + .03f; val guides = ArrayList<Guide>(); for ((v, n) in listOf(u0 to a, u1 to e)) if (abs(v - n[axis]) > .001f) guides.add(Guide(n.copy(y = y), n.copy(y = y + PrimKind.WALL.h)))
        return Result(ObjectOps.update(z, ids) { it.copy(rot = Vec3(0f, if (axis == 0) 0f else 90f, 0f)) }, ids, guides)
    }

    // ---- Puertas y ventanas ----

    private class Slot(val pos: Vec3, val rotY: Float, val w: Float, val h: Float)
    private fun sideLen(r: Room, s: Side) = if (s.dx == 0) r.w else r.d
    private fun sidePoint(r: Room, s: Side, off: Float) = r.pos + if (s.dx == 0) Vec3(off, 0f, s.dz * (r.d / 2 + RoomOps.T / 2)) else Vec3(s.dx * (r.w / 2 + RoomOps.T / 2), 0f, off)

    private fun openings(p: Project): List<Slot> = p.rooms.filter { !it.corridor }.flatMap { r -> r.doors.map { d -> Slot(sidePoint(r, d.side, d.offset), if (d.side.dx == 0) 0f else 90f, d.width, d.height.coerceAtMost(r.h)) } } +
        p.objects.filter { o -> p.meshMap[o.meshId]?.name?.startsWith("Pared con abertura") == true && p.isVisible(o) }.map { o -> Slot(o.pos, o.rot.y, 1.6f * o.scale.x, 2.2f * o.scale.y) }

    /** Encaja la pieza en una abertura, abre una en la pared de una habitación, o la apoya centrada en otra pared. */
    private fun attach(p: Project, piece: Piece.Object, s0: Surface, s: Settings): Result? {
        if (!s.magnet) return null
        val door = piece.prefab.category == Prefabs.DOORS; val size = piece.prefab.build(piece.gen).bounds.size; val q = s0.point
        fun put(z: Project, at: Vec3, rot: Float, scale: Vec3): Result { val (n, id) = ObjectOps.addPrefab(z, piece.prefab, at, s.layer, piece.gen)
        return Result(ObjectOps.update(n, listOf(id)) { it.copy(rot = Vec3(0f, norm(rot), 0f), scale = scale) }, setOf(id), listOf(Guide(at, at + Vec3(0f, size.y * scale.y, 0f)))) }
        if (door) openings(p).filter { q.y < it.pos.y + it.h + .5f && q.y > it.pos.y - .5f }.minByOrNull { (it.pos - q).copy(y = 0f).length() }?.takeIf { (it.pos - q).copy(y = 0f).length() < it.w / 2 + .3f }?.let { return put(p, it.pos, it.rotY, Vec3(it.w / size.x, it.h / size.y, 1f)) }
        val o = s0.objectId?.let { p.objectMap[it] } ?: return null; if (o.role != Role.WALL || !Magnet.square(o) || abs(s0.normal.y) > .5f) return null
        val room = p.rooms.firstOrNull { it.id == o.groupId && o.category == RoomOps.CAT }
        if (room != null && door) { val e = o.pos - room.pos; val sd = Side.entries.maxByOrNull { it.dx * e.x + it.dz * e.z }!!; val half = sideLen(room, sd) / 2 - size.x / 2
            if (half > 0) { val off = (if (sd.dx == 0) q.x - room.pos.x else q.z - room.pos.z).let { grid(it, s) }.coerceIn(-half, half); val h = minOf(size.y, room.h)
                val z = RoomOps.update(p, room.id) { it.copy(doors = it.doors + Doorway(sd, off, size.x, h)) }; return put(z, sidePoint(room, sd, off), if (sd.dx == 0) 0f else 90f, Vec3(1f, h / size.y, 1f)) } }
        val b = p.bounds(o)!!; val ax = if (b.size.x >= b.size.z) 0 else 2; val half = b.size[ax] / 2 - size.x / 2; if (half < 0) return null
        val c = grid(q[ax], s).coerceIn(b.center[ax] - half, b.center[ax] + half); val thick = b.size[2 - ax]
        val y = b.min.y + if (door) 0f else minOf(1f, maxOf(0f, b.size.y - size.y - .1f))
        // Un poco más profunda que la pared, para que el marco asome de los dos lados.
        return put(p, Vec3(0f, y, 0f).with(ax, c).with(2 - ax, b.center[2 - ax]), if (ax == 0) 0f else 90f, Vec3(1f, 1f, maxOf(1f, (thick + .06f) / size.z)))
    }
}
