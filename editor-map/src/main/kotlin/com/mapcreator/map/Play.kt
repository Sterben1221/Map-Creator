package com.mapcreator.map

import com.mapcreator.collision.Solids
import com.mapcreator.core.*
import com.mapcreator.objects.Prefabs
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Triángulos sólidos del escenario, organizados en una cuadrícula para consultarlos rápido. */
class PlayWorld(p: Project) {
    private val tri = FloatList(4096); private val nrm = FloatList(4096); private val cells = HashMap<Long, IntList>()
    val bounds: Aabb
    init {
        for (o in p.objects) { if (!p.isVisible(o)) continue; val m = p.meshOf(o) ?: continue
            val flip = Mat4.determinant3(o.matrix) < 0
            for (part in m.parts) { // El follaje no frena al jugador.
                if (p.materialOf(o, part.slot)?.alpha == AlphaMode.CUTOUT) continue
                for (k in part.idx.indices step 3) { val a = Mat4.point(o.matrix, m.p(part.idx[k])); val b = Mat4.point(o.matrix, m.p(part.idx[k + 1])); val c = Mat4.point(o.matrix, m.p(part.idx[k + 2])); if (flip) add(a, c, b) else add(a, b, c) } } }
        for (s in Solids.ofVolumes(p)) { val m = MeshOps.transform(MeshBuilder().apply { box("c", Vec3(-s.hx, s.bottom, -s.hz), Vec3(s.hx, s.top, s.hz)) }.build(), Mat4.trs(Vec3(s.cx, 0f, s.cz), Vec3(0f, s.yaw, 0f), Vec3.ONE)); val f = MeshOps.flat(m); for (k in f.indices step 3) add(m.p(f[k]), m.p(f[k + 1]), m.p(f[k + 2])) }
        bounds = p.sceneBounds() ?: Aabb(Vec3.ZERO, Vec3.ZERO)
    }
    val triangles get() = tri.size / 9
    private fun key(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)
    private fun cell(v: Float) = floor(v / CELL).toInt()
    private fun add(a: Vec3, b: Vec3, c: Vec3) { val n = (b - a).cross(c - a); val l = n.length(); if (l < 1e-9f) return; val i = tri.size / 9
        for (v in arrayOf(a, b, c)) { tri.add(v.x); tri.add(v.y); tri.add(v.z) }; nrm.add(n.x / l); nrm.add(n.y / l); nrm.add(n.z / l)
        val x0 = cell(minOf(a.x, b.x, c.x)); val x1 = cell(maxOf(a.x, b.x, c.x)); val z0 = cell(minOf(a.z, b.z, c.z)); val z1 = cell(maxOf(a.z, b.z, c.z)); if ((x1 - x0 + 1L) * (z1 - z0 + 1L) > 40000) return
        for (z in z0..z1) for (x in x0..x1) cells.getOrPut(key(x, z)) { IntList(8) }.add(i) }

    /** Altura de la superficie transitable más alta que no supere maxY; null si no hay suelo. */
    fun ground(x: Float, z: Float, maxY: Float): Float? = vertical(x, z) { y, ny -> ny > WALK && y <= maxY }.maxOrNull()
    /** Techo más bajo por encima de minY. */
    fun ceiling(x: Float, z: Float, minY: Float): Float? = vertical(x, z) { y, ny -> ny < -.2f && y >= minY }.minOrNull()
    private inline fun vertical(x: Float, z: Float, ok: (Float, Float) -> Boolean): List<Float> { val l = cells[key(cell(x), cell(z))] ?: return emptyList(); val out = ArrayList<Float>(4); val t = tri.a
        for (j in 0 until l.size) { val i = l.a[j] * 9; val ny = nrm.a[l.a[j] * 3 + 1]; if (abs(ny) < .05f) continue
            val d = (t[i + 5] - t[i + 8]) * (t[i] - t[i + 6]) + (t[i + 6] - t[i + 3]) * (t[i + 2] - t[i + 8]); if (abs(d) < 1e-9f) continue
            val a = ((t[i + 5] - t[i + 8]) * (x - t[i + 6]) + (t[i + 6] - t[i + 3]) * (z - t[i + 8])) / d; val b = ((t[i + 8] - t[i + 2]) * (x - t[i + 6]) + (t[i] - t[i + 6]) * (z - t[i + 8])) / d
            if (a < -1e-4f || b < -1e-4f || a + b > 1.0001f) continue; val y = a * t[i + 1] + b * t[i + 4] + (1 - a - b) * t[i + 7]; if (ok(y, ny)) out.add(y) }
        return out }

    private val px = FloatArray(12); private val pz = FloatArray(12); private val py = FloatArray(12); private val qx = FloatArray(12); private val qz = FloatArray(12); private val qy = FloatArray(12)
    private fun clip(n: Int, y: Float, above: Boolean): Int { var m = 0
        for (i in 0 until n) { val j = (i + 1) % n; val a = if (above) py[i] - y else y - py[i]; val b = if (above) py[j] - y else y - py[j]
            if (a >= 0) { qx[m] = px[i]; qy[m] = py[i]; qz[m] = pz[i]; m++ }
            if ((a >= 0) != (b >= 0)) { val t = a / (a - b); qx[m] = px[i] + (px[j] - px[i]) * t; qy[m] = y; qz[m] = pz[i] + (pz[j] - pz[i]) * t; m++ } }
        for (i in 0 until m) { px[i] = qx[i]; py[i] = qy[i]; pz[i] = qz[i] }; return m }

    /** Saca un cilindro de radio r, entre y0 e y1, de las superficies empinadas. */
    fun push(pos: Vec3, r: Float, y0: Float, y1: Float): Vec3 { var x = pos.x; var z = pos.z; val t = tri.a
        repeat(4) { var moved = false
            for (cz in cell(z - r)..cell(z + r)) for (cx in cell(x - r)..cell(x + r)) { val l = cells[key(cx, cz)] ?: continue
                for (j in 0 until l.size) { val k = l.a[j]; if (nrm.a[k * 3 + 1] > WALK) continue; val i = k * 9
                    for (v in 0..2) { px[v] = t[i + v * 3]; py[v] = t[i + v * 3 + 1]; pz[v] = t[i + v * 3 + 2] }
                    if (maxOf(py[0], py[1], py[2]) <= y0 || minOf(py[0], py[1], py[2]) >= y1) continue
                    var n = clip(3, y0, true); if (n > 0) n = clip(n, y1, false); if (n < 2) continue
                    var best = r * r; var bx = 0f; var bz = 0f
                    for (a in 0 until n) { val b = (a + 1) % n; val dx = px[b] - px[a]; val dz = pz[b] - pz[a]; val len = dx * dx + dz * dz; val s = if (len < 1e-9f) 0f else (((x - px[a]) * dx + (z - pz[a]) * dz) / len).coerceIn(0f, 1f); val ex = x - px[a] - dx * s; val ez = z - pz[a] - dz * s; val d = ex * ex + ez * ez; if (d < best) { best = d; bx = ex; bz = ez } }
                    if (best < r * r) { val d = sqrt(best); if (d < 1e-5f) { bx = nrm.a[k * 3]; bz = nrm.a[k * 3 + 2]; x += bx * r; z += bz * r } else { x += bx / d * (r - d + 1e-4f); z += bz / d * (r - d + 1e-4f) }; moved = true } } }
            if (!moved) return Vec3(x, pos.y, z) }
        return Vec3(x, pos.y, z) }

    companion object { private const val CELL = 2f; const val WALK = .6f }
}

/** Recorrido en primera persona. Usa las medidas de movimiento de CONTRAATAQUE, para que se sienta igual que en el juego. */
class PlaySession(source: Project, fallback: Vec3) {
    /** Escenario con las puertas abiertas: se quitan las hojas y quedan los marcos. */
    val project: Project = openDoors(source)
    val world = PlayWorld(project)
    /** Otra versión del mapa para dibujar, por ejemplo la optimizada. Los choques siguen saliendo del original. */
    var visual: Project? = null; private set
    fun show(p: Project) { visual = openDoors(p) }
    private val spawnMark = source.markers.firstOrNull { it.type == MarkerType.PLAYER_SPAWN }
    val hasSpawn get() = spawnMark != null
    var pos = Vec3.ZERO; private set
    var yaw = 0f
    var pitch = 0f
    var grounded = false; private set
    var hp = 100f; private set
    private var vy = 0f; private var home: Vec3; private val inside = HashSet<String>(); private val taken = HashSet<String>()
    /** Último aviso para mostrar en pantalla. */
    var message: String? = null; private set

    init { val s = spawnMark?.pos ?: fallback; home = Vec3(s.x, (world.ground(s.x, s.z, s.y + .6f) ?: s.y), s.z); pos = home; yaw = spawnMark?.rotY ?: 0f; if (!hasSpawn) message = "Sin punto de aparición: empezás donde miraba la cámara" }

    val eye get() = pos + Vec3(0f, EYE, 0f)
    fun look(dx: Float, dy: Float) { yaw = SceneOps.wrap(yaw - dx); pitch = (pitch - dy).coerceIn(-85f, 85f) }
    fun respawn(why: String) { pos = home; vy = 0f; hp = 100f; message = why }

    /** strafe y forward van de -1 a 1; dt en segundos. */
    fun step(dt0: Float, strafe: Float, forward: Float, jump: Boolean) {
        val dt = dt0.coerceIn(0f, .066f); val a = Math.toRadians(yaw.toDouble()); val f = Vec3(sin(a).toFloat(), 0f, cos(a).toFloat()); val r = Vec3(-f.z, 0f, f.x)
        var mv = r * strafe + f * forward; val l = mv.length(); if (l > 1f) mv = mv * (1f / l)
        val water = zone(CollisionKind.WATER) != null; val d = mv * (SPEED * dt * if (water) .5f else 1f)
        // Pasos cortos para no atravesar paredes finas.
        val n = ceil(d.length() / .12f).toInt().coerceAtLeast(1); val climb = project.markers.any { it.type == MarkerType.LADDER && contains(it, pos) }
        repeat(n) { pos = pos + d * (1f / n); pos = world.push(pos, RADIUS, pos.y + STEP, pos.y + HEIGHT); if (grounded) floorAt(pos.y + STEP)?.let { if (it >= pos.y) pos = pos.copy(y = it) } }
        if (climb && forward > .2f) { vy = 2.6f; grounded = false } else { if (jump && grounded) { vy = JUMP; grounded = false }; vy -= GRAVITY * dt * if (climb || water) .4f else 1f }
        var y = pos.y + vy * dt
        if (vy > 0) world.ceiling(pos.x, pos.z, pos.y + HEIGHT * .6f)?.let { if (y + HEIGHT > it) { y = maxOf(pos.y, it - HEIGHT); vy = 0f } }
        val g = floorAt(pos.y + STEP)
        // Bajando rampas y escalones se mantiene pegado al suelo en vez de caer a saltitos.
        if (g != null && (y <= g || (grounded && vy <= 0 && y - g < STEP))) { y = g; vy = 0f; grounded = true } else grounded = false
        pos = pos.copy(y = y); if (pos.y < world.bounds.min.y - 15f) respawn("Caíste fuera del mapa")
        events(dt)
    }
    private fun floorAt(max: Float): Float? { var b: Float? = null; val k = RADIUS * .6f; for ((x, z) in OFF) { val g = world.ground(pos.x + x * k, pos.z + z * k, max); if (g != null && (b == null || g > b!!)) b = g }; return b }

    private fun inBox(c: Vec3, s: Vec3, rot: Float, q: Vec3): Boolean { val a = Math.toRadians(rot.toDouble()); val dx = q.x - c.x; val dz = q.z - c.z; val x = dx * cos(a) - dz * sin(a); val z = dx * sin(a) + dz * cos(a); return abs(x) <= s.x / 2 + RADIUS * .5 && abs(z) <= s.z / 2 + RADIUS * .5 && q.y + HEIGHT > c.y - s.y / 2 && q.y < c.y + s.y / 2 }
    private fun contains(m: Marker, q: Vec3) = if (m.type.zone) inBox(m.pos + Vec3(0f, m.size.y / 2, 0f), m.size, m.rotY, q) else (m.pos - q).let { it.x * it.x + it.z * it.z < .8f && abs(it.y) < 1.5f }
    private fun zone(k: CollisionKind) = project.collisions.firstOrNull { it.kind == k && it.shape != CollisionShape.MESH && inBox(it.pos, it.size, it.rotY, pos) }
    private fun enter(id: String, now: Boolean, text: () -> String) { if (now) { if (inside.add(id)) message = text() } else inside.remove(id) }
    private fun events(dt: Float) {
        for (m in project.markers) { if (m.type == MarkerType.LIGHT || m.type == MarkerType.ROUTE || m.type == MarkerType.PLAYER_SPAWN || m.type == MarkerType.ENEMY_SPAWN || m.id in taken) continue
            val on = contains(m, pos); if (m.type == MarkerType.ITEM_SPAWN) { if (on) { taken.add(m.id); message = "Recogiste: ${m.tag.ifEmpty { m.name }}" }; continue }
            enter(m.id, on) { if (m.type == MarkerType.CHECKPOINT) { home = pos; "Punto de control guardado" } else m.name + if (m.tag.isEmpty()) "" else " (${m.tag})" } }
        for (c in project.collisions) if (c.kind == CollisionKind.TRIGGER && c.shape != CollisionShape.MESH) enter(c.id, inBox(c.pos, c.size, c.rotY, pos)) { "Se activa: ${c.event.ifEmpty { c.name }}" }
        val dm = zone(CollisionKind.DAMAGE); if (dm != null) { hp -= dm.value * dt; if (hp <= 0) respawn("Te quedaste sin vida") }
    }
    fun clearMessage() { message = null }

    companion object {
        const val EYE = 1.62f; const val HEIGHT = 1.75f; const val RADIUS = .32f; const val STEP = .42f; const val SPEED = 5.2f; const val GRAVITY = 16f; const val JUMP = 5.6f
        private val OFF = listOf(0f to 0f, 1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)

        fun openDoors(p: Project): Project { val made = HashMap<String, MeshAsset?>()
            val objs = p.objects.map { o -> if (o.category != Prefabs.DOORS) o else { val a = made.getOrPut(o.meshId) { p.meshMap[o.meshId]?.let { m -> val left = m.mesh.parts.filter { it.slot != "d" }; if (left.size == m.mesh.parts.size || left.isEmpty()) null else m.copy(id = m.id + "_abierta", mesh = MeshOps.compact(m.mesh.with(parts = left))) } }; if (a == null) o else o.copy(meshId = a.id, lods = emptyList()) } }
            return p.copy(objects = objs, meshes = p.meshes + made.values.filterNotNull()) }
    }
}
