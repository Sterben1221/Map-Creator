package com.mapcreator.core

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.cos

/** Operaciones de geometría: soldar, normales, simplificar, subdividir, extruir, editar vértices. */
object MeshOps {

    private fun q(v: Float, eps: Float) = Math.round(v / eps.toDouble())

    /** Asigna el mismo número a los vértices que ocupan la misma posición (con tolerancia). */
    fun positionGroups(m: Mesh, eps: Float = 1e-4f): IntArray {
        val map = HashMap<Triple<Long, Long, Long>, Int>(m.vertexCount * 2)
        return IntArray(m.vertexCount) { i -> map.getOrPut(Triple(q(m.pos[i * 3], eps), q(m.pos[i * 3 + 1], eps), q(m.pos[i * 3 + 2], eps))) { map.size } }
    }

    /** Une vértices repetidos (misma posición, UV, normal y color) y descarta triángulos sin área. */
    fun compact(m: Mesh, eps: Float = 1e-4f): Mesh {
        val map = HashMap<List<Long>, Int>(m.vertexCount * 2)
        val keep = IntList()
        val remap = IntArray(m.vertexCount) { -1 }
        fun r(i: Int): Int {
            if (remap[i] < 0) {
                val k = listOf(q(m.pos[i * 3], eps), q(m.pos[i * 3 + 1], eps), q(m.pos[i * 3 + 2], eps), q(m.uv[i * 2], 1e-4f), q(m.uv[i * 2 + 1], 1e-4f),
                    q(m.nrm[i * 3], 1e-2f), q(m.nrm[i * 3 + 1], 1e-2f), q(m.nrm[i * 3 + 2], 1e-2f), (m.col?.get(i) ?: 0).toLong())
                remap[i] = map.getOrPut(k) { keep.add(i); keep.size - 1 }
            }
            return remap[i]
        }
        val parts = m.parts.mapNotNull { p ->
            val o = IntList(p.idx.size)
            for (t in p.idx.indices step 3) {
                val a = p.idx[t]; val b = p.idx[t + 1]; val c = p.idx[t + 2]
                if ((m.p(b) - m.p(a)).cross(m.p(c) - m.p(a)).length() < 1e-9f) continue
                o.add(r(a)); o.add(r(b)); o.add(r(c))
            }
            if (o.size == 0) null else MeshPart(p.slot, o.toArray())
        }
        return pick(m, keep.toArray(), parts)
    }

    private fun pick(m: Mesh, k: IntArray, parts: List<MeshPart>) = Mesh(
        FloatArray(k.size * 3) { m.pos[k[it / 3] * 3 + it % 3] }, FloatArray(k.size * 2) { m.uv[k[it / 2] * 2 + it % 2] },
        FloatArray(k.size * 3) { m.nrm[k[it / 3] * 3 + it % 3] }, m.col?.let { c -> IntArray(k.size) { c[k[it]] } }, parts)

    /** Recalcula normales; suaviza entre caras cuyo ángulo sea menor que creaseDeg. Con 0 queda facetado. */
    fun recomputeNormals(m: Mesh, creaseDeg: Float): Mesh {
        val g = positionGroups(m)
        val tri = IntList(); val part = IntList()
        m.parts.forEachIndexed { pi, p -> for (t in p.idx.indices step 3) { tri.add(p.idx[t]); tri.add(p.idx[t + 1]); tri.add(p.idx[t + 2]); part.add(pi) } }
        val nt = part.size
        val fn = Array(nt) { t -> (m.p(tri.a[t * 3 + 1]) - m.p(tri.a[t * 3])).cross(m.p(tri.a[t * 3 + 2]) - m.p(tri.a[t * 3])) }
        val un = Array(nt) { if (fn[it].length() < 1e-9f) Vec3.ZERO else fn[it].normalized() }
        val byGroup = HashMap<Int, IntList>()
        for (t in 0 until nt) for (k in 0..2) byGroup.getOrPut(g[tri.a[t * 3 + k]]) { IntList(8) }.add(t)
        val limit = cos(Math.toRadians(creaseDeg.toDouble())).toFloat() - 1e-4f
        val n = nt * 3
        val pos = FloatArray(n * 3); val uv = FloatArray(n * 2); val nr = FloatArray(n * 3); val col = m.col?.let { IntArray(n) }
        val out = m.parts.map { IntList(it.idx.size) }
        for (t in 0 until nt) for (k in 0..2) {
            val c = t * 3 + k; val vi = tri.a[c]
            var s = Vec3.ZERO
            if (creaseDeg <= 0f) s = un[t] else { val l = byGroup[g[vi]]!!; for (j in 0 until l.size) { val o = l.a[j]; if (un[o].dot(un[t]) >= limit) s += fn[o] } }
            val nn = s.let { if (it.length() < 1e-12f) un[t] else it.normalized() }
            for (d in 0..2) { pos[c * 3 + d] = m.pos[vi * 3 + d]; nr[c * 3 + d] = nn[d] }
            uv[c * 2] = m.uv[vi * 2]; uv[c * 2 + 1] = m.uv[vi * 2 + 1]; if (col != null) col[c] = m.col!![vi]
            out[part.a[t]].add(c)
        }
        return compact(Mesh(pos, uv, nr, col, m.parts.mapIndexed { i, p -> MeshPart(p.slot, out[i].toArray()) }))
    }

    /** Suelda vértices cercanos y rehace normales: une piezas de modelos antiguos sin índice compartido. */
    fun weld(m: Mesh, eps: Float, creaseDeg: Float): Mesh {
        val g = positionGroups(m, eps); val first = HashMap<Int, Int>()
        val pos = m.pos.copyOf()
        for (i in g.indices) { val f = first.getOrPut(g[i]) { i }; for (d in 0..2) pos[i * 3 + d] = m.pos[f * 3 + d] }
        return recomputeNormals(m.with(pos = pos), creaseDeg)
    }

    fun transform(m: Mesh, mat: FloatArray): Mesh = MeshBuilder().also { it.m = normalSafe(mat); it.append(m) }.build().let { r ->
        // Las normales necesitan la inversa traspuesta cuando la escala no es uniforme.
        val inv = Mat4.invert(mat) ?: return@let r
        val nr = r.nrm.copyOf()
        // El orden de vértices se conserva en append.
        for (i in 0 until m.vertexCount) {
            val n = m.n(i)
            val v = Vec3(inv[0] * n.x + inv[1] * n.y + inv[2] * n.z, inv[4] * n.x + inv[5] * n.y + inv[6] * n.z, inv[8] * n.x + inv[9] * n.y + inv[10] * n.z).normalized()
            nr[i * 3] = v.x; nr[i * 3 + 1] = v.y; nr[i * 3 + 2] = v.z
        }
        r.with(nrm = nr, col = m.col)
    }
    private fun normalSafe(m: FloatArray) = m

    fun flip(m: Mesh) = m.with(nrm = FloatArray(m.nrm.size) { -m.nrm[it] }, parts = m.parts.map { p ->
        MeshPart(p.slot, IntArray(p.idx.size) { i -> p.idx[when (i % 3) { 1 -> i + 1; 2 -> i - 1; else -> i }] }) })

    // ---------------- Simplificación por métrica de error cuadrática ----------------

    /** Reduce la malla hasta targetTris colapsando aristas; conserva bordes, UV y materiales siempre que puede. */
    fun simplify(src: Mesh, targetTris: Int): Mesh {
        val target = targetTris.coerceAtLeast(2)
        if (src.triCount <= target) return src
        val g = positionGroups(src)
        val ng = (g.maxOrNull() ?: -1) + 1
        val px = DoubleArray(ng * 3)
        for (i in g.indices) for (d in 0..2) px[g[i] * 3 + d] = src.pos[i * 3 + d].toDouble()
        val n = src.triCount
        val tp = IntArray(n * 3); val tw = IntArray(n * 3); val ts = IntArray(n); val alive = BooleanArray(n)
        var t = 0
        src.parts.forEachIndexed { pi, p -> for (k in p.idx.indices step 3) {
            for (d in 0..2) { tw[t * 3 + d] = p.idx[k + d]; tp[t * 3 + d] = g[p.idx[k + d]] }
            ts[t] = pi; alive[t] = tp[t * 3] != tp[t * 3 + 1] && tp[t * 3 + 1] != tp[t * 3 + 2] && tp[t * 3] != tp[t * 3 + 2]; t++
        } }
        val vt = Array(ng) { IntList(8) }
        for (i in 0 until n) if (alive[i]) for (d in 0..2) vt[tp[i * 3 + d]].add(i)
        val quad = Array(ng) { DoubleArray(10) }
        fun plane(q: DoubleArray, a: Double, b: Double, c: Double, d: Double, w: Double) {
            q[0] += w * a * a; q[1] += w * a * b; q[2] += w * a * c; q[3] += w * a * d; q[4] += w * b * b; q[5] += w * b * c; q[6] += w * b * d; q[7] += w * c * c; q[8] += w * c * d; q[9] += w * d * d
        }
        val nv = DoubleArray(3)
        fun normal(a: Int, b: Int, c: Int): Double {
            val ux = px[b * 3] - px[a * 3]; val uy = px[b * 3 + 1] - px[a * 3 + 1]; val uz = px[b * 3 + 2] - px[a * 3 + 2]
            val vx = px[c * 3] - px[a * 3]; val vy = px[c * 3 + 1] - px[a * 3 + 1]; val vz = px[c * 3 + 2] - px[a * 3 + 2]
            nv[0] = uy * vz - uz * vy; nv[1] = uz * vx - ux * vz; nv[2] = ux * vy - uy * vx
            val l = Math.sqrt(nv[0] * nv[0] + nv[1] * nv[1] + nv[2] * nv[2])
            if (l > 1e-14) { nv[0] /= l; nv[1] /= l; nv[2] /= l }
            return l
        }
        val edge = HashMap<Long, IntArray>()  // clave -> [usos, ranura, triángulo]
        fun key(a: Int, b: Int) = (minOf(a, b).toLong() shl 32) or maxOf(a, b).toLong()
        for (i in 0 until n) if (alive[i]) {
            val a = tp[i * 3]; val b = tp[i * 3 + 1]; val c = tp[i * 3 + 2]
            val l = normal(a, b, c)
            val d = -(nv[0] * px[a * 3] + nv[1] * px[a * 3 + 1] + nv[2] * px[a * 3 + 2])
            for (v in intArrayOf(a, b, c)) plane(quad[v], nv[0], nv[1], nv[2], d, l)
            for (k in 0..2) { val u = tp[i * 3 + k]; val v = tp[i * 3 + (k + 1) % 3]; val e = edge.getOrPut(key(u, v)) { intArrayOf(0, ts[i], i) }; e[0]++; if (e[1] != ts[i]) e[1] = -1 }
        }
        // Planos perpendiculares en bordes abiertos y en límites entre materiales.
        for ((k, e) in edge) if (e[0] == 1 || e[1] == -1) {
            val u = (k ushr 32).toInt(); val v = k.toInt(); val i = e[2]
            normal(tp[i * 3], tp[i * 3 + 1], tp[i * 3 + 2])
            val ex = px[v * 3] - px[u * 3]; val ey = px[v * 3 + 1] - px[u * 3 + 1]; val ez = px[v * 3 + 2] - px[u * 3 + 2]
            var a = ey * nv[2] - ez * nv[1]; var b = ez * nv[0] - ex * nv[2]; var c = ex * nv[1] - ey * nv[0]
            val l = Math.sqrt(a * a + b * b + c * c); if (l < 1e-14) continue
            a /= l; b /= l; c /= l
            val d = -(a * px[u * 3] + b * px[u * 3 + 1] + c * px[u * 3 + 2])
            plane(quad[u], a, b, c, d, l * l * 20); plane(quad[v], a, b, c, d, l * l * 20)
        }
        class Cand(val cost: Double, val u: Int, val v: Int, val su: Int, val sv: Int)
        val stamp = IntArray(ng); val dead = BooleanArray(ng)
        fun cost(u: Int, v: Int): Double {
            val x = px[v * 3]; val y = px[v * 3 + 1]; val z = px[v * 3 + 2]; var r = 0.0
            for (q in arrayOf(quad[u], quad[v])) r += q[0] * x * x + 2 * q[1] * x * y + 2 * q[2] * x * z + 2 * q[3] * x + q[4] * y * y + 2 * q[5] * y * z + 2 * q[6] * y + q[7] * z * z + 2 * q[8] * z + q[9]
            val dx = px[u * 3] - x; val dy = px[u * 3 + 1] - y; val dz = px[u * 3 + 2] - z
            return abs(r) + 1e-7 * (dx * dx + dy * dy + dz * dz)
        }
        // extra: triángulos partidos. Los vértices de salida se identifican por (grupo, esquina original).
        var count = alive.count { it }
        fun pass(strict: Boolean) {
            val pq = PriorityQueue<Cand>(1024) { a, b -> a.cost.compareTo(b.cost) }
            fun push(u: Int, v: Int) { pq.add(Cand(cost(u, v), u, v, stamp[u], stamp[v])) }
            for (i in 0 until n) if (alive[i]) for (k in 0..2) { val u = tp[i * 3 + k]; val v = tp[i * 3 + (k + 1) % 3]; push(u, v); push(v, u) }
            val wmap = HashMap<Int, Int>()
            while (count > target) {
                val c = pq.poll() ?: break
                if (dead[c.u] || dead[c.v] || stamp[c.u] != c.su || stamp[c.v] != c.sv) continue
                val u = c.u; val v = c.v; val lu = vt[u]
                wmap.clear(); var ok = true; var shared = 0
                for (j in 0 until lu.size) { val i = lu.a[j]; if (!alive[i]) continue
                    var wu = -1; var wv = -1
                    for (k in 0..2) { if (tp[i * 3 + k] == u) wu = tw[i * 3 + k]; if (tp[i * 3 + k] == v) wv = tw[i * 3 + k] }
                    if (wu >= 0 && wv >= 0) { wmap[wu] = wv; shared++ } }
                if (shared == 0) continue
                for (j in 0 until lu.size) { val i = lu.a[j]; if (!alive[i]) continue
                    val a = tp[i * 3]; val b = tp[i * 3 + 1]; val d = tp[i * 3 + 2]
                    if (a == v || b == v || d == v) continue
                    if (strict) { val w = tw[i * 3 + (if (a == u) 0 else if (b == u) 1 else 2)]; if (w !in wmap) { ok = false; break } }
                    val l0 = normal(a, b, d); val x = nv[0]; val y = nv[1]; val z = nv[2]
                    val l1 = normal(if (a == u) v else a, if (b == u) v else b, if (d == u) v else d)
                    if (l1 < 1e-12 || (l0 > 1e-12 && x * nv[0] + y * nv[1] + z * nv[2] < 0.2)) { ok = false; break }
                }
                if (!ok) continue
                for (j in 0 until lu.size) { val i = lu.a[j]; if (!alive[i]) continue
                    if (tp[i * 3] == v || tp[i * 3 + 1] == v || tp[i * 3 + 2] == v) { alive[i] = false; count--; continue }
                    for (k in 0..2) if (tp[i * 3 + k] == u) { tp[i * 3 + k] = v; tw[i * 3 + k] = wmap[tw[i * 3 + k]] ?: tw[i * 3 + k] }
                    vt[v].add(i)
                }
                dead[u] = true; stamp[v]++
                for (k in 0..9) quad[v][k] += quad[u][k]
                val lv = vt[v]; val clean = IntList(lv.size); val nb = HashSet<Int>()
                for (j in 0 until lv.size) { val i = lv.a[j]; if (alive[i]) { clean.add(i); for (k in 0..2) if (tp[i * 3 + k] != v) nb.add(tp[i * 3 + k]) } }
                vt[v] = clean
                for (w in nb) { push(w, v); push(v, w) }
            }
        }
        pass(true)
        if (count > target) pass(false)
        // Reconstrucción
        val pos = FloatList(); val uv = FloatList(); val nr = FloatList(); val col = IntList(); val ids = HashMap<Long, Int>()
        val outs = src.parts.map { IntList() }
        for (i in 0 until n) if (alive[i]) for (k in 0..2) {
            val gp = tp[i * 3 + k]; val w = tw[i * 3 + k]
            outs[ts[i]].add(ids.getOrPut((gp.toLong() shl 32) or w.toLong()) {
                for (d in 0..2) { pos.add(px[gp * 3 + d].toFloat()); nr.add(src.nrm[w * 3 + d]) }
                uv.add(src.uv[w * 2]); uv.add(src.uv[w * 2 + 1]); col.add(src.col?.get(w) ?: -1); ids.size })
        }
        val m = Mesh(pos.toArray(), uv.toArray(), nr.toArray(), if (src.col != null) col.toArray() else null,
            src.parts.mapIndexed { i, p -> MeshPart(p.slot, outs[i].toArray()) }.filter { it.idx.isNotEmpty() })
        return recomputeNormals(m, 45f)
    }

    // ---------------- Subdivisión ----------------

    /**
     * Divide cada triángulo en 4. Con round > 0 desplaza los puntos medios siguiendo las normales (teselación Phong),
     * salvo en aristas vivas, que se mantienen rectas; no abre grietas porque la decisión es por arista.
     */
    fun subdivide(m: Mesh, round: Float): Mesh {
        val g = positionGroups(m)
        fun key(a: Int, b: Int) = (minOf(g[a], g[b]).toLong() shl 32) or maxOf(g[a], g[b]).toLong()
        class E(val a: Vec3, val b: Vec3) { var smooth = true; var uses = 1 }
        val edges = HashMap<Long, E>()
        for (p in m.parts) for (t in p.idx.indices step 3) for (k in 0..2) {
            var a = p.idx[t + k]; var b = p.idx[t + (k + 1) % 3]
            if (g[a] > g[b]) { val x = a; a = b; b = x }
            val e = edges[key(a, b)]
            if (e == null) edges[key(a, b)] = E(m.n(a), m.n(b)) else { e.uses++; if (e.a.dot(m.n(a)) < .999f || e.b.dot(m.n(b)) < .999f) e.smooth = false }
        }
        val pos = FloatList(m.pos.size * 4); val uv = FloatList(); val nr = FloatList(); val col = IntList()
        for (f in m.pos) pos.add(f)
        for (f in m.uv) uv.add(f)
        for (f in m.nrm) nr.add(f)
        m.col?.forEach { col.add(it) }
        val mids = HashMap<Long, Int>()
        fun mid(a: Int, b: Int): Int = mids.getOrPut((minOf(a, b).toLong() shl 32) or maxOf(a, b).toLong()) {
            val pa = m.p(a); val pb = m.p(b); val e = edges[key(a, b)]!!
            var c = (pa + pb) * .5f
            if (round > 0f && e.smooth && e.uses > 1) {
                val na = m.n(a); val nb = m.n(b)
                val qa = c - na * (c - pa).dot(na); val qb = c - nb * (c - pb).dot(nb)
                c = c * (1 - round) + (qa + qb) * (.5f * round)
            }
            val nn = (m.n(a) + m.n(b)).normalized()
            pos.add(c.x); pos.add(c.y); pos.add(c.z); nr.add(nn.x); nr.add(nn.y); nr.add(nn.z)
            uv.add((m.uv[a * 2] + m.uv[b * 2]) / 2); uv.add((m.uv[a * 2 + 1] + m.uv[b * 2 + 1]) / 2)
            m.col?.let { col.add(mix(it[a], it[b])) }
            pos.size / 3 - 1
        }
        val parts = m.parts.map { p ->
            val o = IntList(p.idx.size * 4)
            for (t in p.idx.indices step 3) {
                val a = p.idx[t]; val b = p.idx[t + 1]; val c = p.idx[t + 2]; val ab = mid(a, b); val bc = mid(b, c); val ca = mid(c, a)
                for (x in intArrayOf(a, ab, ca, ab, b, bc, ca, bc, c, ab, bc, ca)) o.add(x)
            }
            MeshPart(p.slot, o.toArray())
        }
        return Mesh(pos.toArray(), uv.toArray(), nr.toArray(), if (m.col != null) col.toArray() else null, parts)
    }

    fun mix(a: Int, b: Int) = argb((a.ca + b.ca) / 2, (a.cr + b.cr) / 2, (a.cg + b.cg) / 2, (a.cb + b.cb) / 2)

    /**
     * Parte triángulos hasta que ninguna arista abarque más de maxU/maxV unidades de textura.
     * Se decide por arista, así que las caras vecinas se parten igual y no aparecen grietas.
     */
    fun splitUv(m0: Mesh, maxU: Float, maxV: Float, limit: Int = 200000): Mesh {
        var m = m0
        repeat(12) {
            val pos = FloatList(); val uv = FloatList(); val nr = FloatList(); val col = IntList(); var any = false
            for (f in m.pos) pos.add(f)
            for (f in m.uv) uv.add(f)
            for (f in m.nrm) nr.add(f)
            m.col?.forEach { col.add(it) }
            val mids = HashMap<Long, Int>()
            fun long(a: Int, b: Int) = abs(m.uv[a * 2] - m.uv[b * 2]) > maxU + 1e-4f || abs(m.uv[a * 2 + 1] - m.uv[b * 2 + 1]) > maxV + 1e-4f
            fun mid(a: Int, b: Int) = mids.getOrPut((minOf(a, b).toLong() shl 32) or maxOf(a, b).toLong()) {
                val c = (m.p(a) + m.p(b)) * .5f; val n = (m.n(a) + m.n(b)).normalized()
                pos.add(c.x); pos.add(c.y); pos.add(c.z); nr.add(n.x); nr.add(n.y); nr.add(n.z)
                uv.add((m.uv[a * 2] + m.uv[b * 2]) / 2); uv.add((m.uv[a * 2 + 1] + m.uv[b * 2 + 1]) / 2); m.col?.let { col.add(mix(it[a], it[b])) }
                pos.size / 3 - 1 }
            val parts = m.parts.map { p -> val o = IntList(p.idx.size)
                fun t(a: Int, b: Int, c: Int) { o.add(a); o.add(b); o.add(c) }
                for (k in p.idx.indices step 3) {
                    var a = p.idx[k]; var b = p.idx[k + 1]; var c = p.idx[k + 2]
                    val n = (if (long(a, b)) 1 else 0) + (if (long(b, c)) 1 else 0) + (if (long(c, a)) 1 else 0)
                    if (n == 0) { t(a, b, c); continue }
                    any = true
                    if (n == 3) { val x = mid(a, b); val y = mid(b, c); val z = mid(c, a); t(a, x, z); t(x, b, y); t(z, y, c); t(x, y, z); continue }
                    // Rotar para que la arista ab sea larga y, con dos largas, sean ab y bc.
                    while (!(long(a, b) && (n == 1 || long(b, c)))) { val q = a; a = b; b = c; c = q }
                    val x = mid(a, b)
                    if (n == 1) { t(a, x, c); t(x, b, c) } else { val y = mid(b, c); t(x, b, y); t(a, x, y); t(a, y, c) }
                }
                MeshPart(p.slot, o.toArray()) }
            if (!any) return m
            m = Mesh(pos.toArray(), uv.toArray(), nr.toArray(), if (m.col != null) col.toArray() else null, parts)
            if (m.triCount > limit) return m
        }
        return m
    }

    // ---------------- Edición directa ----------------

    /** Mueve los vértices dentro de radius (con caída suave) alrededor de center. radius 0 = solo los que coinciden. */
    fun moveVertices(m: Mesh, center: Vec3, radius: Float, delta: Vec3): Mesh {
        val pos = m.pos.copyOf(); val r = maxOf(radius, 1e-3f)
        for (i in 0 until m.vertexCount) {
            val d = (m.p(i) - center).length(); if (d > r) continue
            val k = if (radius <= 1e-3f) 1f else { val x = 1f - d / r; x * x * (3 - 2 * x) }
            pos[i * 3] += delta.x * k; pos[i * 3 + 1] += delta.y * k; pos[i * 3 + 2] += delta.z * k
        }
        return recomputeNormals(m.with(pos = pos), 35f)
    }

    /** Triángulos conectados y coplanares con el indicado (índice global de triángulo). */
    fun faceRegion(m: Mesh, tri: Int): Set<Int> {
        val g = positionGroups(m); val t = flat(m)
        if (tri !in 0 until t.size / 3) return emptySet()
        fun n(i: Int) = (m.p(t[i * 3 + 1]) - m.p(t[i * 3])).cross(m.p(t[i * 3 + 2]) - m.p(t[i * 3])).normalized()
        val byEdge = HashMap<Long, IntList>()
        fun key(a: Int, b: Int) = (minOf(g[a], g[b]).toLong() shl 32) or maxOf(g[a], g[b]).toLong()
        for (i in 0 until t.size / 3) for (k in 0..2) byEdge.getOrPut(key(t[i * 3 + k], t[i * 3 + (k + 1) % 3])) { IntList(4) }.add(i)
        val n0 = n(tri); val out = linkedSetOf(tri); val st = ArrayList<Int>(); st.add(tri)
        while (st.isNotEmpty()) {
            val i = st.removeAt(st.size - 1)
            for (k in 0..2) { val l = byEdge[key(t[i * 3 + k], t[i * 3 + (k + 1) % 3])]!!; for (j in 0 until l.size) if (l.a[j] !in out && n(l.a[j]).dot(n0) > .9995f) { out.add(l.a[j]); st.add(l.a[j]) } }
        }
        return out
    }

    fun flat(m: Mesh): IntArray { val r = IntArray(m.triCount * 3); var o = 0; for (p in m.parts) { p.idx.copyInto(r, o); o += p.idx.size }; return r }

    private fun mapFaces(m: Mesh, f: (Int, String, Int, Int, Int) -> String?): Mesh {
        val parts = LinkedHashMap<String, IntList>(); var t = 0
        for (p in m.parts) for (k in p.idx.indices step 3) {
            val s = f(t++, p.slot, p.idx[k], p.idx[k + 1], p.idx[k + 2]) ?: continue
            val l = parts.getOrPut(s) { IntList() }; l.add(p.idx[k]); l.add(p.idx[k + 1]); l.add(p.idx[k + 2])
        }
        return m.with(parts = parts.map { MeshPart(it.key, it.value.toArray()) })
    }

    fun deleteFaces(m: Mesh, faces: Set<Int>) = compact(mapFaces(m) { i, s, _, _, _ -> if (i in faces) null else s })
    fun setSlot(m: Mesh, faces: Set<Int>, slot: String) = mapFaces(m) { i, s, _, _, _ -> if (i in faces) slot else s }

    /** Extruye un conjunto de caras a lo largo de su normal media, creando paredes laterales en el contorno. */
    fun extrude(m: Mesh, faces: Set<Int>, dist: Float): Mesh {
        val g = positionGroups(m); val t = flat(m); val slots = ArrayList<String>()
        for (p in m.parts) for (k in 0 until p.idx.size / 3) slots.add(p.slot)
        var n = Vec3.ZERO
        for (i in faces) n += (m.p(t[i * 3 + 1]) - m.p(t[i * 3])).cross(m.p(t[i * 3 + 2]) - m.p(t[i * 3]))
        if (n.length() < 1e-9f) return m
        val d = n.normalized() * dist
        val dir = HashSet<Long>()
        for (i in faces) for (k in 0..2) dir.add((g[t[i * 3 + k]].toLong() shl 32) or g[t[i * 3 + (k + 1) % 3]].toLong())
        val b = MeshBuilder()
        b.append(deleteFacesRaw(m, faces))
        for (i in faces) {
            val base = b.vertexCount
            for (k in 0..2) { val v = t[i * 3 + k]; b.v(m.p(v) + d, m.n(v), m.uv[v * 2], m.uv[v * 2 + 1], m.col?.get(v)) }
            b.idx(slots[i], base, base + 1, base + 2)
            for (k in 0..2) { val u = t[i * 3 + k]; val v = t[i * 3 + (k + 1) % 3]
                if (((g[v].toLong() shl 32) or g[u].toLong()) in dir) continue
                val pu = m.p(u); val pv = m.p(v); val w = (pv - pu).length()
                if (dist > 0) b.quad(slots[i], pu, pv, pv + d, pu + d, w, abs(dist)) else b.quad(slots[i], pu, pv, pv + d, pu + d, w, abs(dist)) }
        }
        return recomputeNormals(b.build(), 30f)
    }
    private fun deleteFacesRaw(m: Mesh, faces: Set<Int>) = mapFaces(m) { i, s, _, _, _ -> if (i in faces) null else s }

    /** Proyecta UV en cajas: cada cara usa el plano más paralelo; scale = repeticiones por metro. */
    fun boxUv(m: Mesh, scale: Float): Mesh {
        val t = flat(m); val b = MeshBuilder(); var i = 0
        for (p in m.parts) for (k in 0 until p.idx.size / 3) {
            val a = t[i * 3]; val n = (m.p(t[i * 3 + 1]) - m.p(a)).cross(m.p(t[i * 3 + 2]) - m.p(a)); val base = b.vertexCount
            for (c in 0..2) { val v = t[i * 3 + c]; val q = m.p(v)
                val (x, y) = if (abs(n.y) >= abs(n.x) && abs(n.y) >= abs(n.z)) q.x to q.z else if (abs(n.x) >= abs(n.z)) (if (n.x > 0) -q.z else q.z) to -q.y else (if (n.z > 0) q.x else -q.x) to -q.y
                b.v(q, m.n(v), x * scale, y * scale, m.col?.get(v)) }
            b.idx(p.slot, base, base + 1, base + 2); i++
        }
        return compact(b.build())
    }

    /** Une varias mallas (posición, matriz) en una sola. */
    fun merge(list: List<Pair<Mesh, FloatArray?>>): Mesh { val b = MeshBuilder(); for ((m, mat) in list) { b.m = mat; b.append(m) }; b.m = null; return compact(b.build()) }
}
