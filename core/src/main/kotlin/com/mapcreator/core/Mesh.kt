package com.mapcreator.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Grupo de triángulos que comparte una ranura de material. */
class MeshPart(val slot: String, val idx: IntArray)

/**
 * Malla indexada. Los arreglos se tratan como inmutables; cualquier edición crea otra malla.
 * pos/nrm: 3 por vértice, uv: 2 por vértice (V=0 es la fila superior de la imagen), col: ARGB opcional por vértice.
 * Caras en sentido antihorario vistas desde fuera.
 */
class Mesh(val pos: FloatArray, val uv: FloatArray, val nrm: FloatArray, val col: IntArray?, val parts: List<MeshPart>) {
    val vertexCount get() = pos.size / 3
    val triCount: Int by lazy { parts.sumOf { it.idx.size } / 3 }
    fun p(i: Int) = Vec3(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2])
    fun n(i: Int) = Vec3(nrm[i * 3], nrm[i * 3 + 1], nrm[i * 3 + 2])
    val bounds: Aabb by lazy {
        if (vertexCount == 0) Aabb(Vec3.ZERO, Vec3.ZERO)
        else Aabb.of((0 until vertexCount).map { p(it) })!!
    }
    fun with(pos: FloatArray = this.pos, uv: FloatArray = this.uv, nrm: FloatArray = this.nrm, col: IntArray? = this.col, parts: List<MeshPart> = this.parts) =
        Mesh(pos, uv, nrm, col, parts)

    /** Comprueba tamaños, índices y valores finitos. Se usa al importar y al abrir proyectos. */
    fun validate(): String? {
        val n = vertexCount
        if (pos.size % 3 != 0 || uv.size != n * 2 || nrm.size != n * 3 || (col != null && col.size != n)) return "arreglos de tamaño incoherente"
        if (pos.any { it.isNaN() || it.isInfinite() }) return "posiciones no numéricas"
        for (p in parts) { if (p.idx.size % 3 != 0) return "índices incompletos"; if (p.idx.any { it < 0 || it >= n }) return "índices fuera de rango" }
        return null
    }

    companion object { val EMPTY = Mesh(FloatArray(0), FloatArray(0), FloatArray(0), null, emptyList()) }
}

/** Lista de floats/ints que crece sin crear objetos por elemento. */
class FloatList(cap: Int = 64) { var a = FloatArray(cap); var size = 0
    fun add(v: Float) { if (size == a.size) a = a.copyOf(size * 2 + 8); a[size++] = v }
    fun toArray() = a.copyOf(size) }
class IntList(cap: Int = 64) { var a = IntArray(cap); var size = 0
    fun add(v: Int) { if (size == a.size) a = a.copyOf(size * 2 + 8); a[size++] = v }
    fun toArray() = a.copyOf(size) }

/** Construye mallas cara por cara. Las normales salen de la geometría si no se indican. */
class MeshBuilder {
    private val pos = FloatList(); private val uv = FloatList(); private val nrm = FloatList(); private val col = IntList()
    private var hasCol = false
    private val parts = LinkedHashMap<String, IntList>()
    /** Matriz aplicada a lo que se agrega a continuación. */
    var m: FloatArray? = null
    val vertexCount get() = pos.size / 3

    fun v(p: Vec3, n: Vec3, u: Float, v: Float, c: Int? = null): Int {
        val mm = m
        val q = if (mm != null) Mat4.point(mm, p) else p
        val nn = if (mm != null) Mat4.dir(mm, n).normalized() else n
        pos.add(q.x); pos.add(q.y); pos.add(q.z); nrm.add(nn.x); nrm.add(nn.y); nrm.add(nn.z); uv.add(u); uv.add(v)
        if (c != null) hasCol = true
        col.add(c ?: -1)
        return vertexCount - 1
    }

    fun idx(slot: String, a: Int, b: Int, c: Int) { val l = parts.getOrPut(slot) { IntList() }; l.add(a); l.add(b); l.add(c) }

    /** Cuadrilátero a-b-c-d antihorario; a = abajo-izquierda. uvs opcionales en ese orden. */
    fun quad(slot: String, a: Vec3, b: Vec3, c: Vec3, d: Vec3, uw: Float = 1f, vh: Float = 1f, u0: Float = 0f, v0: Float = 0f) {
        val n = (b - a).cross(d - a).normalized()
        val i = v(a, n, u0, v0 + vh); v(b, n, u0 + uw, v0 + vh); v(c, n, u0 + uw, v0); v(d, n, u0, v0)
        idx(slot, i, i + 1, i + 2); idx(slot, i, i + 2, i + 3)
    }

    fun tri(slot: String, a: Vec3, b: Vec3, c: Vec3, ua: Float = 0f, va: Float = 1f, ub: Float = 1f, vb: Float = 1f, uc: Float = .5f, vc: Float = 0f) {
        val n = (b - a).cross(c - a).normalized()
        val i = v(a, n, ua, va); v(b, n, ub, vb); v(c, n, uc, vc)
        idx(slot, i, i + 1, i + 2)
    }

    /**
     * Caja entre dos esquinas. fit = cada cara muestra la textura completa; si no, 1 repetición por metro.
     * skip: letras de caras a omitir (T arriba, B abajo, N -Z, S +Z, E +X, W -X).
     */
    fun box(slot: String, lo: Vec3, hi: Vec3, fit: Boolean = false, top: String = slot, bottom: String = slot, skip: String = "") {
        val s = hi - lo
        fun p(x: Int, y: Int, z: Int) = Vec3(if (x == 0) lo.x else hi.x, if (y == 0) lo.y else hi.y, if (z == 0) lo.z else hi.z)
        val w = if (fit) 1f else s.x; val h = if (fit) 1f else s.y; val d = if (fit) 1f else s.z
        if ('S' !in skip) quad(slot, p(0, 0, 1), p(1, 0, 1), p(1, 1, 1), p(0, 1, 1), w, h)
        if ('N' !in skip) quad(slot, p(1, 0, 0), p(0, 0, 0), p(0, 1, 0), p(1, 1, 0), w, h)
        if ('E' !in skip) quad(slot, p(1, 0, 1), p(1, 0, 0), p(1, 1, 0), p(1, 1, 1), d, h)
        if ('W' !in skip) quad(slot, p(0, 0, 0), p(0, 0, 1), p(0, 1, 1), p(0, 1, 0), d, h)
        if ('T' !in skip) quad(top, p(0, 1, 1), p(1, 1, 1), p(1, 1, 0), p(0, 1, 0), w, d)
        if ('B' !in skip) quad(bottom, p(0, 0, 0), p(1, 0, 0), p(1, 0, 1), p(0, 0, 1), w, d)
    }

    /** Cilindro o tronco de cono vertical con base en y0. */
    fun cylinder(slot: String, cx: Float, y0: Float, cz: Float, r0: Float, r1: Float, h: Float, seg: Int, cap: String? = slot, smooth: Boolean = true, uRep: Float = 1f) {
        val n = seg.coerceIn(3, 64)
        fun d(i: Int): Vec3 { val a = i * 2.0 * PI / n; return Vec3(sin(a).toFloat(), 0f, cos(a).toFloat()) }
        val slope = (r0 - r1) / maxOf(h, 1e-4f)
        for (i in 0 until n) {
            val a = d(i); val b = d(i + 1)
            val c = Vec3(cx, y0, cz)
            val p0 = c + a * r0; val p1 = c + b * r0; val p2 = c + b * r1 + Vec3(0f, h, 0f); val p3 = c + a * r1 + Vec3(0f, h, 0f)
            val mid = (a + b).normalized()
            val na = (if (smooth) a else mid).copy(y = slope).normalized(); val nb = (if (smooth) b else mid).copy(y = slope).normalized()
            val u0 = i * uRep / n; val u1 = (i + 1) * uRep / n
            val k = v(p0, na, u0, 1f); v(p1, nb, u1, 1f); v(p2, nb, u1, 0f); v(p3, na, u0, 0f)
            if (r0 > 0f) idx(slot, k, k + 1, k + 2)
            if (r1 > 0f) idx(slot, k, k + 2, k + 3)
            if (cap != null) {
                val up = Vec3(0f, 1f, 0f)
                if (r1 > 0f) { val q = v(Vec3(cx, y0 + h, cz), up, .5f, .5f); v(p3, up, .5f + a.x / 2, .5f + a.z / 2); v(p2, up, .5f + b.x / 2, .5f + b.z / 2); idx(cap, q, q + 1, q + 2) }
                if (r0 > 0f) { val q = v(Vec3(cx, y0, cz), up * -1f, .5f, .5f); v(p1, up * -1f, .5f + b.x / 2, .5f - b.z / 2); v(p0, up * -1f, .5f + a.x / 2, .5f - a.z / 2); idx(cap, q, q + 1, q + 2) }
            }
        }
    }

    /** Agrega otra malla completa (aplicando la matriz actual). */
    fun append(mesh: Mesh, slotMap: (String) -> String = { it }) {
        val base = vertexCount
        for (i in 0 until mesh.vertexCount) v(mesh.p(i), mesh.n(i), mesh.uv[i * 2], mesh.uv[i * 2 + 1], mesh.col?.get(i))
        val flip = m?.let { Mat4.determinant3(it) < 0 } ?: false
        for (p in mesh.parts) for (t in p.idx.indices step 3) {
            val a = p.idx[t] + base; val b = p.idx[t + 1] + base; val c = p.idx[t + 2] + base
            if (flip) idx(slotMap(p.slot), a, c, b) else idx(slotMap(p.slot), a, b, c)
        }
    }

    fun build() = Mesh(pos.toArray(), uv.toArray(), nrm.toArray(), if (hasCol) col.toArray() else null,
        parts.filter { it.value.size > 0 }.map { MeshPart(it.key, it.value.toArray()) })
}
