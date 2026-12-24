package com.mapcreator.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

enum class ViewPreset(val label: String) { PERSPECTIVE("Perspectiva"), TOP("Superior"), FRONT("Frontal"), SIDE("Lateral") }

class Ray(val o: Vec3, val d: Vec3)

/** Cámara orbital con vistas ortográficas y movimiento libre. */
class Camera {
    var target = Vec3(0f, 1f, 0f)
    var yaw = 35f
    var pitch = 30f
    var dist = 18f
    var ortho = false
    val fov = 55f

    fun forward(): Vec3 {
        val y = Math.toRadians(yaw.toDouble()); val p = Math.toRadians(pitch.toDouble())
        return Vec3((-sin(y) * cos(p)).toFloat(), -sin(p).toFloat(), (-cos(y) * cos(p)).toFloat())
    }
    fun right(): Vec3 { val y = Math.toRadians(yaw.toDouble()); return Vec3(cos(y).toFloat(), 0f, -sin(y).toFloat()) }
    fun up(): Vec3 = right().cross(forward())
    fun eye() = target - forward() * dist
    fun view() = eye().let { Mat4.lookAt(it, it + forward(), up()) }
    fun proj(aspect: Float): FloatArray {
        val far = max(400f, dist * 6)
        if (!ortho) return Mat4.perspective(fov, aspect, max(.05f, dist * .004f), far)
        val h = dist * tan(Math.toRadians(fov / 2.0)).toFloat()
        return Mat4.ortho(h * aspect, h, -far, far)
    }
    fun viewProj(aspect: Float) = Mat4.mul(proj(aspect), view())

    fun orbit(dx: Float, dy: Float) { yaw = (yaw - dx) % 360f; pitch = (pitch + dy).coerceIn(-89.9f, 89.9f) }
    fun zoom(f: Float) { dist = (dist / f).coerceIn(.3f, 600f) }
    /** dx/dy en fracciones de la altura de la pantalla. */
    fun pan(dx: Float, dy: Float) { val s = 2 * dist * tan(Math.toRadians(fov / 2.0)).toFloat(); target = target - right() * (dx * s) + up() * (dy * s) }
    /** Cámara libre: avanza en la dirección en que se mira. */
    fun fly(fwd: Float, side: Float, vert: Float) { target = target + forward() * fwd + right() * side + Vec3(0f, vert, 0f) }
    fun preset(v: ViewPreset) {
        ortho = v != ViewPreset.PERSPECTIVE
        when (v) { ViewPreset.TOP -> { yaw = 0f; pitch = 89.9f } ViewPreset.FRONT -> { yaw = 0f; pitch = 0f } ViewPreset.SIDE -> { yaw = 90f; pitch = 0f } ViewPreset.PERSPECTIVE -> { yaw = 35f; pitch = 30f } }
    }
    fun frame(b: Aabb) { target = b.center; dist = max(1.5f, b.size.length() * 1.05f) }
    /** Encuadre que aprovecha pantallas verticales: se aleja solo lo necesario para que entre el ancho. */
    fun frame(b: Aabb, aspect: Float) { frame(b); dist = max(1.5f, b.size.length() * .8f / min(1f, max(.3f, aspect))) }

    /** Rayo desde coordenadas normalizadas de pantalla (-1..1, Y hacia arriba). */
    fun ray(nx: Float, ny: Float, aspect: Float): Ray {
        val t = tan(Math.toRadians(fov / 2.0)).toFloat()
        if (ortho) { val h = dist * t; return Ray(eye() + right() * (nx * h * aspect) + up() * (ny * h) - forward() * 300f, forward()) }
        return Ray(eye(), (forward() + right() * (nx * t * aspect) + up() * (ny * t)).normalized())
    }
}

/** Selección por rayo. */
object Picking {
    data class Hit(val id: String, val t: Float, val tri: Int, val point: Vec3)

    fun rayAabb(r: Ray, b: Aabb): Float? {
        var lo = 0f; var hi = Float.MAX_VALUE
        for (a in 0..2) {
            val d = r.d[a]; val o = r.o[a]
            if (abs(d) < 1e-9f) { if (o < b.min[a] || o > b.max[a]) return null; continue }
            val t0 = (b.min[a] - o) / d; val t1 = (b.max[a] - o) / d
            lo = max(lo, min(t0, t1)); hi = min(hi, max(t0, t1))
        }
        return if (lo <= hi) lo else null
    }

    fun rayTri(r: Ray, a: Vec3, b: Vec3, c: Vec3): Float? {
        val e1 = b - a; val e2 = c - a; val p = r.d.cross(e2); val det = e1.dot(p)
        if (abs(det) < 1e-12f) return null
        val inv = 1 / det; val s = r.o - a; val u = s.dot(p) * inv
        if (u < 0 || u > 1) return null
        val q = s.cross(e1); val v = r.d.dot(q) * inv
        if (v < 0 || u + v > 1) return null
        val t = e2.dot(q) * inv
        return if (t > 1e-5f) t else null
    }

    fun mesh(r: Ray, m: Mesh, mat: FloatArray): Pair<Float, Int>? {
        val inv = Mat4.invert(mat) ?: return null
        val l = Ray(Mat4.point(inv, r.o), Mat4.dir(inv, r.d))
        val b = m.bounds
        if (rayAabb(l, Aabb(b.min - Vec3(.001f, .001f, .001f), b.max + Vec3(.001f, .001f, .001f))) == null) return null
        var best = Float.MAX_VALUE; var tri = -1; var i = 0
        for (p in m.parts) for (k in p.idx.indices step 3) { val t = rayTri(l, m.p(p.idx[k]), m.p(p.idx[k + 1]), m.p(p.idx[k + 2])); if (t != null && t < best) { best = t; tri = i }; i++ }
        return if (tri >= 0) best to tri else null
    }

    fun objects(r: Ray, p: Project, includeLocked: Boolean = false): Hit? {
        var best: Hit? = null
        for (o in p.objects) {
            if (!p.isVisible(o) || (!includeLocked && p.isLocked(o))) continue
            val m = p.meshOf(o) ?: continue
            val h = mesh(r, m, o.matrix) ?: continue
            if (best == null || h.first < best.t) best = Hit(o.id, h.first, h.second, r.o + r.d * h.first)
        }
        return best
    }

    fun boxAt(r: Ray, pos: Vec3, size: Vec3, rotY: Float): Float? {
        val inv = Mat4.invert(Mat4.trs(pos, Vec3(0f, rotY, 0f), Vec3.ONE)) ?: return null
        val h = Vec3.max(size * .5f, Vec3(.05f, .05f, .05f))
        return rayAabb(Ray(Mat4.point(inv, r.o), Mat4.dir(inv, r.d)), Aabb(h * -1f, h))
    }

    /** Centro y tamaño del icono o volumen de un marcador (pos está en su base). */
    fun markerBox(m: Marker): Pair<Vec3, Vec3> {
        val s = if (m.type.zone) m.size else if (m.type == MarkerType.LIGHT) Vec3(.5f, .5f, .5f) else Vec3(.7f, 1.8f, .7f)
        return (if (m.type == MarkerType.LIGHT) m.pos else m.pos + Vec3(0f, s.y / 2, 0f)) to s
    }

    fun collisions(r: Ray, p: Project): Hit? = p.collisions.mapNotNull { c ->
        val t = if (c.shape == CollisionShape.MESH && c.meshId != null) p.meshMap[c.meshId]?.let { mesh(r, it.mesh, Mat4.trs(c.pos, Vec3(0f, c.rotY, 0f), c.size)) }?.first else boxAt(r, c.pos, c.size, c.rotY)
        t?.let { Hit(c.id, it, -1, r.o + r.d * it) } }.minByOrNull { it.t }

    fun markers(r: Ray, p: Project): Hit? = p.markers.mapNotNull { m ->
        var t: Float? = null
        if (m.type == MarkerType.ROUTE) for (q in m.points) { val x = boxAt(r, q + Vec3(0f, .25f, 0f), Vec3(.6f, .6f, .6f), 0f); if (x != null && (t == null || x < t!!)) t = x }
        else { val (c, s) = markerBox(m); t = boxAt(r, c, s, m.rotY) }
        t?.let { Hit(m.id, it, -1, r.o + r.d * it) } }.minByOrNull { it.t }

    /** Intersección con un plano; null si es paralelo o queda detrás. */
    fun plane(r: Ray, point: Vec3, n: Vec3): Vec3? { val d = r.d.dot(n); if (abs(d) < 1e-5f) return null; val t = (point - r.o).dot(n) / d; return if (t < 0) null else r.o + r.d * t }
}

/** Dibuja miniaturas por software (sin GPU): biblioteca, lista de proyectos y pruebas automáticas. */
object SoftRenderer {
    fun render(p: Project, w: Int, h: Int, cam: Camera = Camera().also { c -> p.sceneBounds()?.let { c.frame(it) } }, bg: Int = p.settings.sky): Image {
        val px = IntArray(w * h) { bg }; val zb = FloatArray(w * h) { 2f }
        val vp = cam.viewProj(w.toFloat() / h); val sun = p.settings.sunDir(); val amb = p.settings.ambient; val sc = p.settings.sunColor
        for (o in p.objects) {
            if (!p.isVisible(o)) continue
            val m = p.meshOf(o) ?: continue; val mvp = Mat4.mul(vp, o.matrix); val n = m.vertexCount
            val cx = FloatArray(n); val cy = FloatArray(n); val cz = FloatArray(n); val cw = FloatArray(n); val li = FloatArray(n)
            for (i in 0 until n) { val q = m.p(i); val c = Mat4.point(mvp, q); val ww = Mat4.w(mvp, q); cw[i] = ww; cx[i] = (c.x / ww * .5f + .5f) * w; cy[i] = (.5f - c.y / ww * .5f) * h; cz[i] = c.z / ww
                li[i] = max(0f, Mat4.dir(o.matrix, m.n(i)).normalized().dot(sun)) }
            for (part in m.parts) {
                val mat = p.materialOf(o, part.slot); val tex = mat?.textureId?.let { p.textureMap[it]?.image }; val base = mat?.color ?: rgb(190, 190, 195)
                for (t in part.idx.indices step 3) {
                    val a = part.idx[t]; val b = part.idx[t + 1]; val c = part.idx[t + 2]
                    if (cw[a] < .01f || cw[b] < .01f || cw[c] < .01f) continue
                    val area = (cx[b] - cx[a]) * (cy[c] - cy[a]) - (cx[c] - cx[a]) * (cy[b] - cy[a])
                    if (area == 0f || (area > 0 && mat?.doubleSided != true)) continue
                    val x0 = max(0, min(cx[a], min(cx[b], cx[c])).toInt()); val x1 = min(w - 1, max(cx[a], max(cx[b], cx[c])).toInt())
                    val y0 = max(0, min(cy[a], min(cy[b], cy[c])).toInt()); val y1 = min(h - 1, max(cy[a], max(cy[b], cy[c])).toInt())
                    for (y in y0..y1) for (x in x0..x1) {
                        val fx = x + .5f; val fy = y + .5f
                        val wb = ((fx - cx[a]) * (cy[c] - cy[a]) - (cx[c] - cx[a]) * (fy - cy[a])) / area
                        val wc = ((cx[b] - cx[a]) * (fy - cy[a]) - (fx - cx[a]) * (cy[b] - cy[a])) / area
                        val wa = 1 - wb - wc
                        if (wa < 0 || wb < 0 || wc < 0) continue
                        val z = wa * cz[a] + wb * cz[b] + wc * cz[c]; val o2 = y * w + x
                        if (z >= zb[o2] || z < -1f) continue
                        val ia = wa / cw[a]; val ib = wb / cw[b]; val ic = wc / cw[c]; val s = ia + ib + ic
                        var col = base
                        if (tex != null) {
                            val uv = mat!!.uv((ia * m.uv[a * 2] + ib * m.uv[b * 2] + ic * m.uv[c * 2]) / s, (ia * m.uv[a * 2 + 1] + ib * m.uv[b * 2 + 1] + ic * m.uv[c * 2 + 1]) / s)
                            val tx = tex.wrap(Math.floor(uv[0] * tex.w.toDouble()).toInt(), Math.floor(uv[1] * tex.h.toDouble()).toInt()); col = mul(tx, base)
                            if (mat.alpha != AlphaMode.OPAQUE && tx.ca < 128) continue
                        }
                        m.col?.let { col = mul(col, mix3(it[a], it[b], it[c], ia / s, ib / s, ic / s)) }
                        if (mat?.shading != Shading.UNLIT) {
                            val l = (ia * li[a] + ib * li[b] + ic * li[c]) / s
                            col = rgb(col.cr * (amb.cr + (sc.cr * l).toInt()) / 255, col.cg * (amb.cg + (sc.cg * l).toInt()) / 255, col.cb * (amb.cb + (sc.cb * l).toInt()) / 255)
                        }
                        if (mat?.alpha == AlphaMode.BLEND) { px[o2] = MeshOps.mix(px[o2], col) or (255 shl 24); continue }
                        px[o2] = col or (255 shl 24); zb[o2] = z
                    }
                }
            }
        }
        return Image(w, h, px)
    }
    fun mul(a: Int, b: Int) = argb(a.ca * b.ca / 255, a.cr * b.cr / 255, a.cg * b.cg / 255, a.cb * b.cb / 255)
    private fun mix3(a: Int, b: Int, c: Int, x: Float, y: Float, z: Float) = argb((a.ca * x + b.ca * y + c.ca * z).toInt(), (a.cr * x + b.cr * y + c.cr * z).toInt(), (a.cg * x + b.cg * y + c.cg * z).toInt(), (a.cb * x + b.cb * y + c.cb * z).toInt())
}
