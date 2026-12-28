package com.mapcreator.core

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Reduce triángulos con un límite de error, en lugar de hacerlo hasta una cantidad fija como MeshOps.simplify.
 * Con maxErr = 0 solo une caras del mismo plano que tienen la misma textura y el mismo color: el resultado se ve idéntico.
 */
object MeshReduce {
    /** @param maxErr desvío máximo en unidades de la malla. @param maxEdge no crea aristas más largas que esto. */
    fun reduce(src: Mesh, maxErr: Float, maxEdge: Float = 1e9f): Mesh {
        val exact = maxErr <= 0f; val tol = if (exact) 1e-4f else maxErr; val uvTol = if (exact) 1e-3f else .03f; val colTol = if (exact) 2f else 20f
        val g = MeshOps.positionGroups(src); val ng = (g.maxOrNull() ?: -1) + 1; val n = src.triCount; if (n < 3) return src
        val pos = Array(ng) { Vec3.ZERO }; for (i in g.indices) pos[g[i]] = src.p(i)
        // Atributo = combinación de UV y color en una posición. Dos triángulos con distinto atributo en una arista forman una costura.
        val attrKey = HashMap<List<Long>, Int>(); val attrV = IntList()
        val attrOf = IntArray(src.vertexCount) { i -> attrKey.getOrPut(listOf(g[i].toLong(), Math.round(src.uv[i * 2] * 8192.0), Math.round(src.uv[i * 2 + 1] * 8192.0), (src.col?.get(i) ?: 0).toLong())) { attrV.add(i); attrV.size - 1 } }
        val tv = IntArray(n * 3); val ta = IntArray(n * 3); val tn = IntArray(n * 3); val slot = IntArray(n); val alive = BooleanArray(n); val flat = BooleanArray(n); var t = 0
        fun cross(a: Int, b: Int, c: Int) = (pos[b] - pos[a]).cross(pos[c] - pos[a])
        src.parts.forEachIndexed { pi, p -> for (k in p.idx.indices step 3) {
            for (d in 0..2) { val i = p.idx[k + d]; tv[t * 3 + d] = g[i]; ta[t * 3 + d] = attrOf[i]; tn[t * 3 + d] = i }
            slot[t] = pi; val c = cross(tv[t * 3], tv[t * 3 + 1], tv[t * 3 + 2]); alive[t] = c.length() > 1e-10f
            if (alive[t]) { val u = c.normalized(); flat[t] = (0..2).all { src.n(p.idx[k + it]).dot(u) > .999f } }; t++ } }
        val fan = Array(ng) { IntList(6) }; for (i in 0 until n) if (alive[i]) for (d in 0..2) fan[tv[i * 3 + d]].add(i)
        val err = FloatArray(ng); val stamp = IntArray(ng); val dead = BooleanArray(ng)
        fun corner(i: Int, v: Int) = if (tv[i * 3] == v) 0 else if (tv[i * 3 + 1] == v) 1 else if (tv[i * 3 + 2] == v) 2 else -1
        fun ring(u: Int): Set<Int> { val s = LinkedHashSet<Int>(); val f = fan[u]; for (j in 0 until f.size) for (d in 0..2) { val x = tv[f.a[j] * 3 + d]; if (x != u) s.add(x) }; return s }
        fun feature(u: Int, x: Int): Boolean { var a = -1; var b = -1; val f = fan[u]; var c = 0
            for (j in 0 until f.size) { val i = f.a[j]; if (corner(i, x) >= 0) { c++; if (a < 0) a = i else b = i } }
            return c != 2 || slot[a] != slot[b] || ta[a * 3 + corner(a, u)] != ta[b * 3 + corner(b, u)] || ta[a * 3 + corner(a, x)] != ta[b * 3 + corner(b, x)] }
        fun toSeg(p: Vec3, a: Vec3, b: Vec3): Float { val d = b - a; val l = d.dot(d); val k = if (l < 1e-12f) 0f else ((p - a).dot(d) / l).coerceIn(0f, 1f); return (p - (a + d * k)).length() }
        val w = FloatArray(3)
        /** Coordenadas baricéntricas de p sobre el plano abc, en w. */
        fun bary(p: Vec3, a: Vec3, b: Vec3, c: Vec3): Boolean { val m = (b - a).cross(c - a); val l = m.dot(m); if (l < 1e-20f) return false; w[1] = (p - a).cross(c - a).dot(m) / l; w[2] = (b - a).cross(p - a).dot(m) / l; w[0] = 1 - w[1] - w[2]; return true }
        fun toTri(p: Vec3, a: Vec3, b: Vec3, c: Vec3): Float { if (bary(p, a, b, c) && w[0] >= 0 && w[1] >= 0 && w[2] >= 0) return (p - (a * w[0] + b * w[1] + c * w[2])).length(); return minOf(toSeg(p, a, b), toSeg(p, b, c), toSeg(p, c, a)) }
        fun look(want: Int, a: Int, b: Int, c: Int): Boolean { val i = attrV.a[want]; val x = attrV.a[a]; val y = attrV.a[b]; val z = attrV.a[c]
            for (d in 0..1) if (abs(src.uv[i * 2 + d] - src.uv[x * 2 + d] * w[0] - src.uv[y * 2 + d] * w[1] - src.uv[z * 2 + d] * w[2]) > uvTol) return false
            val k = src.col ?: return true; fun ch(q: (Int) -> Int) = abs(q(k[i]) - q(k[x]) * w[0] - q(k[y]) * w[1] - q(k[z]) * w[2]) <= colTol
            return ch { it.cr } && ch { it.cg } && ch { it.cb } }

        val map = HashMap<Int, Int>()
        /** Error de llevar u hasta v, o -1 si cambiaría la forma o la textura más de lo permitido. Deja en map los atributos equivalentes. */
        fun test(u: Int, v: Int): Float {
            val f = fan[u]; map.clear(); var gone = 0; var before = 0f; var after = 0f
            for (j in 0 until f.size) { val i = f.a[j]; val cv = corner(i, v); before += cross(tv[i * 3], tv[i * 3 + 1], tv[i * 3 + 2]).length(); if (cv >= 0) { gone++; map[ta[i * 3 + corner(i, u)]] = ta[i * 3 + cv] } }
            if (gone == 0 || gone == f.size) return -1f
            val ru = ring(u); val rv = ring(v); if (ru.count { it in rv } != gone) return -1f
            var e = 0f; val fe = ru.filter { feature(u, it) }
            if (fe.isNotEmpty()) { if (fe.size != 2 || v !in fe) return -1f; val o = if (fe[0] == v) fe[1] else fe[0]; e = toSeg(pos[u], pos[v], pos[o]); if (e > tol) return -1f }
            var near = Float.MAX_VALUE; val best = HashMap<Int, Pair<Float, Int>>()
            for (j in 0 until f.size) { val i = f.a[j]; if (corner(i, v) >= 0) continue; val cu = corner(i, u); val at = ta[i * 3 + cu]; val na = map[at] ?: return -1f
                val a = tv[i * 3 + (cu + 1) % 3]; val b = tv[i * 3 + (cu + 2) % 3]; val n0 = cross(u, a, b); val n1 = cross(v, a, b); val l1 = n1.length(); if (l1 < 1e-9f) return -1f; after += l1
                val dot = n0.normalized().dot(n1.normalized()); if (dot < if (exact) .99999f else .6f) return -1f
                if ((pos[v] - pos[a]).length() > maxEdge || (pos[v] - pos[b]).length() > maxEdge) return -1f
                val d = toTri(pos[u], pos[v], pos[a], pos[b]); near = minOf(near, d); val q = best[at]; if (q == null || d < q.first) best[at] = d to i
                if (exact) { bary(pos[u], pos[v], pos[a], pos[b]); if (!look(at, na, ta[i * 3 + (cu + 1) % 3], ta[i * 3 + (cu + 2) % 3])) return -1f; if (!flat[i]) { val nv = nearestNormal(src, fan[v], tv, tn, alive, v, src.n(tn[i * 3 + cu])); if (src.n(nv).dot(src.n(tn[i * 3 + cu])) < .9995f) return -1f } } }
            if (exact) { if (abs(before - after) > before * 1e-4f || near > tol) return -1f; return 0f }
            for ((at, q) in best) { val i = q.second; val cu = corner(i, u); val a = tv[i * 3 + (cu + 1) % 3]; val b = tv[i * 3 + (cu + 2) % 3]; if (!bary(pos[u], pos[v], pos[a], pos[b])) return -1f
                for (d in 0..2) w[d] = maxOf(0f, w[d]); val s = w[0] + w[1] + w[2]; for (d in 0..2) w[d] /= s; if (!look(at, map[at]!!, ta[i * 3 + (cu + 1) % 3], ta[i * 3 + (cu + 2) % 3])) return -1f }
            e = maxOf(e, near) + err[u]; return if (e > tol) -1f else e
        }
        class C(val cost: Float, val u: Int, val v: Int, val s: Int)
        val pq = PriorityQueue<C>(1024) { a, b -> a.cost.compareTo(b.cost) }
        fun push(u: Int) { for (v in ring(u)) { val e = test(u, v); if (e >= 0) pq.add(C(e * 100 + (pos[u] - pos[v]).length() * tol, u, v, stamp[u])) } }
        for (u in 0 until ng) push(u)
        while (true) { val c = pq.poll() ?: break; if (dead[c.u] || dead[c.v] || stamp[c.u] != c.s) continue
            val e = test(c.u, c.v); if (e < 0) continue; val u = c.u; val v = c.v; val f = fan[u]
            for (j in 0 until f.size) { val i = f.a[j]; if (corner(i, v) >= 0) { alive[i] = false; continue }; val k = i * 3 + corner(i, u); val nv = nearestNormal(src, fan[v], tv, tn, alive, v, src.n(tn[k])); ta[k] = map[ta[k]]!!; tv[k] = v; tn[k] = nv }
            val old = fan[v]; val nf = IntList(); for (j in 0 until old.size) if (alive[old.a[j]]) nf.add(old.a[j]); for (j in 0 until f.size) if (alive[f.a[j]]) nf.add(f.a[j]); fan[v] = nf
            dead[u] = true; fan[u] = IntList(0); err[v] = maxOf(err[v], e)
            val touched = ring(v) + v; for (x in touched) { val o = fan[x]; val l = IntList(); for (j in 0 until o.size) if (alive[o.a[j]]) l.add(o.a[j]); fan[x] = l }
            for (x in touched) { stamp[x]++; push(x) } }
        if (alive.count { it } >= n) return src
        val b = MeshBuilder()
        for (i in 0 until n) if (alive[i]) { val fnv = cross(tv[i * 3], tv[i * 3 + 1], tv[i * 3 + 2]).normalized()
            val q = IntArray(3) { d -> val a = attrV.a[ta[i * 3 + d]]; b.v(pos[tv[i * 3 + d]], if (flat[i]) fnv else src.n(tn[i * 3 + d]), src.uv[a * 2], src.uv[a * 2 + 1], src.col?.get(a)) }; b.idx(src.parts[slot[i]].slot, q[0], q[1], q[2]) }
        return MeshOps.compact(b.build())
    }
    private fun nearestNormal(m: Mesh, f: IntList, tv: IntArray, tn: IntArray, alive: BooleanArray, v: Int, want: Vec3): Int { var best = -1; var bd = -2f
        for (j in 0 until f.size) { val i = f.a[j]; for (d in 0..2) if (tv[i * 3 + d] == v) { val x = m.n(tn[i * 3 + d]).dot(want); if (x > bd) { bd = x; best = tn[i * 3 + d] } } }; return best }
}
