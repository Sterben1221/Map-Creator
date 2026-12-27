package com.mapcreator.collision

import com.mapcreator.core.*
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Volumen sólido con giro en Y. En rampas, topEnd es la altura del lado +Z local; en cajas coincide con top. */
class Solid(val cx: Float, val cz: Float, val hx: Float, val hz: Float, val bottom: Float, val top: Float, val topEnd: Float, val yaw: Float) {
    /** Direcciones en el mundo de los ejes locales X y Z. */
    val ux: Vec3 get() = Math.toRadians(yaw.toDouble()).let { Vec3(cos(it).toFloat(), 0f, -sin(it).toFloat()) }
    val uz: Vec3 get() = Math.toRadians(yaw.toDouble()).let { Vec3(sin(it).toFloat(), 0f, cos(it).toFloat()) }
    val height get() = maxOf(top, topEnd)
}

/** Descompone la geometría en cajas, respetando huecos de puertas y ventanas. */
object Solids {
    /** Cajas que llenan una malla de caras rectas; null si tiene caras inclinadas o curvas. */
    fun boxes(m: Mesh): List<Aabb>? {
        val f = MeshOps.flat(m); if (f.isEmpty() || f.size > 60000) return null
        val normal = Array(f.size / 3) { t -> (m.p(f[t * 3 + 1]) - m.p(f[t * 3])).cross(m.p(f[t * 3 + 2]) - m.p(f[t * 3])) }
        if (normal.any { n -> val l = n.length(); l > 1e-9f && maxOf(abs(n.x), abs(n.y), abs(n.z)) < l * .9995f }) return null
        fun cuts(k: Int): FloatArray { val s = m.pos.filterIndexed { i, _ -> i % 3 == k }.sorted(); val o = FloatList(); for (v in s) if (o.size == 0 || v - o.a[o.size - 1] > 1e-3f) o.add(v); return o.toArray() }
        val xs = cuts(0); val ys = cuts(1); val zs = cuts(2); val nx = xs.size - 1; val ny = ys.size - 1; val nz = zs.size - 1
        if (nx < 1 || ny < 1 || nz < 1) return emptyList()
        if (nx.toLong() * ny * nz > 60000) return null
        // Vueltas a lo largo de X: una celda está adentro si, yendo hacia +X, se sale más veces de las que se entra.
        val w = Array(ny * nz) { IntArray(nx + 1) }
        for (t in normal.indices) { val n = normal[t]; if (abs(n.x) < n.length() * .9f || n.length() < 1e-9f) continue
            val a = m.p(f[t * 3]); val b = m.p(f[t * 3 + 1]); val c = m.p(f[t * 3 + 2]); val xi = xs.indices.minByOrNull { abs(xs[it] - a.x) }!!; val sg = if (n.x > 0) 1 else -1
            for (j in 0 until ny) { val y = ys[j] + (ys[j + 1] - ys[j]) * .37f; if (y < minOf(a.y, b.y, c.y) || y > maxOf(a.y, b.y, c.y)) continue
                for (k in 0 until nz) { val z = zs[k] + (zs[k + 1] - zs[k]) * .61f
                    fun e(p: Vec3, q: Vec3) = (q.y - p.y) * (z - p.z) - (q.z - p.z) * (y - p.y)
                    val e0 = e(a, b); val e1 = e(b, c); val e2 = e(c, a); if ((e0 >= 0 && e1 >= 0 && e2 >= 0) || (e0 <= 0 && e1 <= 0 && e2 <= 0)) w[j * nz + k][xi] += sg } } }
        val fill = BooleanArray(nx * ny * nz)
        for (j in 0 until ny) for (k in 0 until nz) { var s = 0; for (i in nx - 1 downTo 0) { s += w[j * nz + k][i + 1]; fill[(j * nz + k) * nx + i] = s > 0 } }
        val out = ArrayList<Aabb>()
        fun at(i: Int, j: Int, k: Int) = fill[(j * nz + k) * nx + i]
        // Unión voraz: primero en altura, para que las paredes queden en piezas verticales enteras.
        for (k in 0 until nz) for (i in 0 until nx) for (j in 0 until ny) { if (!at(i, j, k)) continue
            var j1 = j; while (j1 + 1 < ny && at(i, j1 + 1, k)) j1++
            var i1 = i; while (i1 + 1 < nx && (j..j1).all { at(i1 + 1, it, k) }) i1++
            var k1 = k; while (k1 + 1 < nz && (j..j1).all { y -> (i..i1).all { at(it, y, k1 + 1) } }) k1++
            for (y in j..j1) for (z in k..k1) for (x in i..i1) fill[(y * nz + z) * nx + x] = false
            out.add(Aabb(Vec3(xs[i], ys[j], zs[k]), Vec3(xs[i1 + 1], ys[j1 + 1], zs[k1 + 1]))) }
        return out
    }

    private fun yawOnly(o: SceneObject) = o.rot.x == 0f && o.rot.z == 0f
    private fun solid(o: SceneObject, b: Aabb, topEnd: Float? = null): Solid { val c = Mat4.point(o.matrix, b.center); val h = b.size * .5f; val y0 = c.y - h.y * abs(o.scale.y); val y1 = c.y + h.y * abs(o.scale.y)
        return Solid(c.x, c.z, h.x * abs(o.scale.x), h.z * abs(o.scale.z), y0, y1, topEnd ?: y1, o.rot.y) }
    private fun world(b: Aabb) = Solid(b.center.x, b.center.z, b.size.x / 2, b.size.z / 2, b.min.y, b.max.y, b.max.y, 0f)

    /** Sólidos de un objeto. El segundo valor indica si la forma es aproximada. */
    fun of(p: Project, o: SceneObject): Pair<List<Solid>, Boolean> {
        val m = p.meshOf(o) ?: return emptyList<Solid>() to false; if (m.triCount == 0) return emptyList<Solid>() to false
        if (o.category == "Árboles") { val t = m.parts.firstOrNull { it.slot == "t" }?.let { q -> Aabb.of(q.idx.map { m.p(it) }) } ?: return emptyList<Solid>() to true; return listOf(solid(o, t)) to false }
        if (yawOnly(o)) {
            boxes(m)?.let { l -> return l.map { solid(o, it) } to false }
            if (o.prim?.kind == PrimKind.RAMP && o.scale.z > 0 && o.scale.y > 0) return solid(o, m.bounds).let { listOf(Solid(it.cx, it.cz, it.hx, it.hz, it.bottom, it.top, it.bottom, it.yaw)) } to false
            return listOf(solid(o, m.bounds)) to true
        }
        val g = MeshOps.transform(m, o.matrix); boxes(g)?.let { l -> return l.map { world(it) } to false }
        return listOf(world(g.bounds)) to true
    }

    /** Colisiones bloqueadas que el usuario creó sueltas, sin objeto asociado. */
    fun ofVolumes(p: Project): List<Solid> = p.collisions.filter { it.kind == CollisionKind.BLOCKED && it.objectId == null && it.shape != CollisionShape.MESH }.map { c -> Solid(c.pos.x, c.pos.z, c.size.x / 2, c.size.z / 2, c.pos.y - c.size.y / 2, c.pos.y + c.size.y / 2, c.pos.y + c.size.y / 2, c.rotY) }
}
