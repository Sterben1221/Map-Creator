package com.mapcreator.collision

import com.mapcreator.core.*
import kotlin.math.cos

/** Creación y edición de volúmenes físicos. */
object CollisionOps {
    fun add(p: Project, shape: CollisionShape, kind: CollisionKind, at: Vec3, size: Vec3 = Vec3(2f, 2f, 2f)): Pair<Project, String> {
        val c = Collision(newId("co"), name(p, kind), shape, kind, at + Vec3(0f, size.y / 2, 0f), size, value = if (kind == CollisionKind.DAMAGE) 10f else 0f, event = if (kind == CollisionKind.TRIGGER) "evento_1" else "")
        return p.copy(collisions = p.collisions + c) to c.id
    }
    private fun name(p: Project, k: CollisionKind): String { var n = p.collisions.count { it.kind == k } + 1; val s = p.collisions.map { it.name }.toSet(); while ("${k.label} $n" in s) n++; return "${k.label} $n" }

    fun update(p: Project, ids: Collection<String>, f: (Collision) -> Collision): Project { val s = ids.toSet(); return p.copy(collisions = p.collisions.map { if (it.id in s) f(it).let { c -> c.copy(size = Vec3.max(c.size, Vec3(.02f, .02f, .02f))) } else it }) }
    fun delete(p: Project, ids: Set<String>) = p.copy(collisions = p.collisions.filter { it.id !in ids })

    /** Caja o cilindro que envuelve un objeto; la caja respeta su giro en Y si no tiene otras rotaciones. */
    fun fromObject(p: Project, id: String, shape: CollisionShape, kind: CollisionKind, maxTris: Int = 32): Project {
        val o = p.objectMap[id] ?: return p; val m = p.meshOf(o) ?: return p
        if (m.vertexCount == 0) return p
        val nm = "${o.name} (${kind.label.lowercase()})"
        if (shape == CollisionShape.MESH) {
            // La geometría se guarda en metros, sin el giro ni la escala del objeto, y centrada en su origen.
            val world = MeshOps.transform(m, Mat4.trs(Vec3.ZERO, o.rot, o.scale))
            val one = Mesh(world.pos, world.uv, world.nrm, null, listOf(MeshPart("colision", MeshOps.flat(world))))
            val simple = MeshOps.simplify(MeshOps.weld(one, 1e-3f, 0f), maxTris)
            val a = MeshAsset(newId("me"), "Colisión ${o.name}", simple, o.gen)
            return p.copy(meshes = p.meshes + a, collisions = p.collisions + Collision(newId("co"), nm, shape, kind, o.pos, Vec3.ONE, 0f, a.id, id))
        }
        // Una pared con puerta o ventana se cubre con varias cajas, para no tapar la abertura.
        if (shape == CollisionShape.BOX && kind == CollisionKind.BLOCKED) { val parts = Solids.of(p, o).let { if (it.second) emptyList() else it.first }; val b = m.bounds.size * o.scale
            val full = kotlin.math.abs(b.x * b.y * b.z); val used = parts.sumOf { 8.0 * it.hx * it.hz * (it.top - it.bottom) / 2 }
            if (o.role == Role.WALL && parts.size in 2..12 && used < full * .97f) return p.copy(collisions = p.collisions + parts.mapIndexed { i, s -> Collision(newId("co"), "$nm ${i + 1}", shape, kind, Vec3(s.cx, (s.top + s.bottom) / 2, s.cz), Vec3(s.hx * 2, s.top - s.bottom, s.hz * 2), s.yaw, null, id) }) }
        val yawOnly = o.rot.x == 0f && o.rot.z == 0f && shape == CollisionShape.BOX
        val b: Aabb; val pos: Vec3; val size: Vec3
        if (yawOnly) { b = m.bounds; size = Vec3(b.size.x * Math.abs(o.scale.x), b.size.y * Math.abs(o.scale.y), b.size.z * Math.abs(o.scale.z)); pos = Mat4.point(o.matrix, b.center) }
        else { b = p.bounds(o) ?: return p; size = b.size; pos = b.center }
        val s = Vec3.max(size, Vec3(.05f, .05f, .05f)).let { if (shape == CollisionShape.CYLINDER) { val d = maxOf(it.x, it.z); Vec3(d, it.y, d) } else it }
        return p.copy(collisions = p.collisions + Collision(newId("co"), nm, shape, kind, pos, s, if (yawOnly) o.rot.y else 0f, null, id))
    }

    /**
     * Superficie transitable a partir de la geometría: une los triángulos cuya pendiente no supera maxSlope.
     * Devuelve null si no hay ninguno.
     */
    fun walkable(p: Project, ids: Set<String>, maxSlope: Float, maxTris: Int): Project? {
        val lim = cos(Math.toRadians(maxSlope.toDouble())).toFloat(); val b = MeshBuilder(); var org: Vec3? = null
        for (o in p.objects) {
            if (o.id !in ids) continue
            val m = p.meshOf(o) ?: continue; val f = MeshOps.flat(m); val neg = Mat4.determinant3(o.matrix) < 0
            for (t in f.indices step 3) {
                val x = Mat4.point(o.matrix, m.p(f[t])); var y = Mat4.point(o.matrix, m.p(f[t + 1])); var z = Mat4.point(o.matrix, m.p(f[t + 2])); if (neg) { val s = y; y = z; z = s }
                val n = (y - x).cross(z - x); if (n.length() < 1e-9f || n.normalized().y < lim) continue
                val c = org ?: x.also { org = it }; b.tri("colision", x - c, y - c, z - c)
            }
        }
        val at = org ?: return null
        val mesh = MeshOps.simplify(MeshOps.weld(b.build(), 1e-3f, 0f), maxTris); val a = MeshAsset(newId("me"), "Superficie transitable", mesh, Gen.PS2)
        return p.copy(meshes = p.meshes + a, collisions = p.collisions + Collision(newId("co"), name(p, CollisionKind.WALKABLE), CollisionShape.MESH, CollisionKind.WALKABLE, at, Vec3.ONE, 0f, a.id))
    }

    /** Une celdas iguales de la cuadrícula 2D en rectángulos y crea una caja por rectángulo. */
    fun fromGrid(p: Project): Project {
        val m = p.map2d; val out = ArrayList<Collision>(); var n = 0
        for ((x, y, w, h, v) in rects(m.w, m.h) { m.collision[it].toInt() }) {
            val k = CollisionKind.entries.getOrNull(v - 1) ?: continue
            val hy = when (k) { CollisionKind.BLOCKED -> 3f; CollisionKind.WALKABLE -> .1f; CollisionKind.WATER -> 1f; else -> 2f }; val y0 = when (k) { CollisionKind.WALKABLE -> -.05f; CollisionKind.WATER -> -.5f; else -> 1f * hy / 2 }
            out.add(Collision(newId("co"), "2D ${k.label} ${++n}", CollisionShape.BOX, k, Vec3((x + w / 2f - m.w / 2f) * m.cell, y0, (y + h / 2f - m.h / 2f) * m.cell), Vec3(w * m.cell, hy, h * m.cell), value = if (k == CollisionKind.DAMAGE) 10f else 0f, event = if (k == CollisionKind.TRIGGER) "evento_$n" else ""))
        }
        return p.copy(collisions = p.collisions.filter { !it.name.startsWith("2D ") } + out)
    }

    data class Rect(val x: Int, val y: Int, val w: Int, val h: Int, val v: Int)
    /** Descomposición voraz en rectángulos de valor constante (0 = vacío). */
    fun rects(w: Int, h: Int, at: (Int) -> Int): List<Rect> {
        val done = BooleanArray(w * h); val out = ArrayList<Rect>()
        for (y in 0 until h) for (x in 0 until w) {
            val v = at(y * w + x); if (v == 0 || done[y * w + x]) continue
            var rw = 1; while (x + rw < w && !done[y * w + x + rw] && at(y * w + x + rw) == v) rw++
            var rh = 1; while (y + rh < h && (0 until rw).all { !done[(y + rh) * w + x + it] && at((y + rh) * w + x + it) == v }) rh++
            for (a in 0 until rh) for (b in 0 until rw) done[(y + a) * w + x + b] = true
            out.add(Rect(x, y, rw, rh, v))
        }
        return out
    }
}
