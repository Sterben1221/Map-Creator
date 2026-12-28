package com.mapcreator.exporters

import com.mapcreator.collision.Solid
import com.mapcreator.collision.Solids
import com.mapcreator.core.*
import com.mapcreator.map.PlaySession
import com.mapcreator.textures.TexOps
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Exporta el mapa a CONTRAATAQUE (github.com/Sterben1221/contraataque): genera map.c y map.h listos para reemplazar los del juego.
 * El juego usa X derecha, Y arriba y Z hacia adelante; por eso se invierte Z respecto del editor.
 */
object ContraataqueExporter : MapExporter {
    override val id = "contraataque"; override val title = "CONTRAATAQUE"
    override val description = "map.c y map.h para reemplazar en tu juego: gráficos, choques, bots y apariciones"
    override val targets get() = Platform.entries.toSet()
    const val TEX = 64; const val MAX_TEX = 15; const val MAX_SIZE = 88f; private const val MAX_CELLS = 150; private const val BUCKET = 4f; private const val R = .34f; private const val STEP = .42f
    /** Lugar que game.c usa para mostrar a los soldados al elegir equipo. */
    private const val TITLE_X = 23f; private const val TITLE_Z = 32.4f

    class ExportException(m: String) : Exception(m)
    private class S(val cx: Float, val cz: Float, val hx: Float, val hz: Float, val y0: Float, val y1: Float, val y2: Float, /** eje Z local */ val sx: Float, val sz: Float) {
        val top get() = maxOf(y1, y2)
        fun local(x: Float, z: Float): Pair<Float, Float> { val dx = x - cx; val dz = z - cz; return dx * sz - dz * sx to dx * sx + dz * sz }
        fun topAt(lz: Float) = if (y1 == y2) y1 else y1 + (y2 - y1) * ((lz + hz) / (2 * hz)).coerceIn(0f, 1f)
        fun moved(ox: Float, oz: Float) = S(cx + ox, cz + oz, hx, hz, y0, y1, y2, sx, sz)
        val ex get() = abs(sz) * hx + abs(sx) * hz
        val ez get() = abs(sx) * hx + abs(sz) * hz
    }

    private fun dist(s: S, x: Float, z: Float): Pair<Float, Float> { val (lx, lz) = s.local(x, z)
    val px = lx.coerceIn(-s.hx, s.hx); val pz = lz.coerceIn(-s.hz, s.hz); return sqrt((lx - px) * (lx - px) + (lz - pz) * (lz - pz)) to pz }

    override fun export(p: Project, o: ExportOptions): ExportResult {
        val warn = ArrayList<String>(); fun ready(x: Project) = PlaySession.openDoors(x).let { if (o.includeHidden) it.copy(objects = it.objects.map { x -> x.copy(visible = true) }, layers = it.layers.map { l -> l.copy(visible = true) }) else it }
        // Los choques salen de las piezas originales; el dibujo, del mapa optimizado si lo hay.
        val q = ready(o.source ?: p); val look = if (o.source == null) q else ready(p); val drawn = Bake.objects(look, o)
        val objs = Bake.objects(q, o); if (objs.isEmpty()) throw ExportException("No hay objetos 3D visibles para exportar")
        fun team(m: Marker): Int { val t = (m.tag + " " + m.name).lowercase(); return if ("gign" in t || "antiterror" in t) 1 else if ("guerrilla" in t || "terror" in t) 0 else if (m.type == MarkerType.PLAYER_SPAWN) 1 else 0 }
        val marks = p.markers.filter { it.type == MarkerType.PLAYER_SPAWN || it.type == MarkerType.ENEMY_SPAWN }
        val t0 = marks.filter { team(it) == 0 }; val t1 = marks.filter { team(it) == 1 }
        if (t0.isEmpty() || t1.isEmpty()) throw ExportException("Contraataque necesita un lugar de aparición por equipo. Agregá «Aparición del jugador» (GIGN) y «Aparición de enemigo» (GUERRILLA) desde el panel Juego. También podés escribir GIGN o GUERRILLA en su etiqueta")

        // ---- Sólidos en coordenadas del juego, con el suelo de las apariciones en 0 ----
        val yBase = marks.map { it.pos.y }.sorted()[marks.size / 2]; val b = q.copy(objects = objs).sceneBounds()!!
        val approx = ArrayList<String>(); val solids = ArrayList<S>()
        fun conv(s: Solid) = s.uz.let { S(s.cx, -s.cz, s.hx, s.hz, s.bottom - yBase, s.top - yBase, s.topEnd - yBase, it.x, -it.z) }
        val terrainObjs = objs.filter { it.role == Role.TERRAIN || it.prim?.kind == PrimKind.TERRAIN || it.prim?.kind == PrimKind.ROAD && it.pos.y - yBase > .1f }
        val bigImports = ArrayList<SceneObject>()
        for (x in objs) { if (x in terrainObjs || x.prim?.kind == PrimKind.ROAD) continue
            val big = q.meshOf(x)!!; val (l, a) = Solids.of(q, x)
            if (a && q.bounds(x)!!.size.let { it.x > 9f && it.z > 9f }) { val w = MeshOps.transform(big, x.matrix); fun low(l: List<Solid>) = l.filter { it.top - yBase > .2f }
            solids.addAll((low(voxels(w, .25f)).takeIf { it.size in 1..2400 } ?: low(voxels(w, .4f))).map { conv(it) }); bigImports.add(x); approx.add(x.name) } else { solids.addAll(l.map { conv(it) }); if (a && x.category == "Importados") approx.add(x.name) } }
        solids.addAll(Solids.ofVolumes(p).map { conv(it) })
        solids.removeAll { it.top <= .03f || it.hx < .01f || it.hz < .01f }
        if (approx.isNotEmpty()) warn.add("Choques aproximados con cajas en: ${approx.distinct().take(8).joinToString()}")
        if (solids.size > 3000) throw ExportException("El mapa tiene ${solids.size} volúmenes sólidos y el máximo es 3000. Uní o quitá objetos chicos")
        val ter = if (terrainObjs.isEmpty()) null else com.mapcreator.map.PlayWorld(q.copy(objects = terrainObjs, collisions = emptyList()))
        // De un modelo importado se toma lo que se puede pisar hasta 2,2 m; más arriba son techos o bordes de paredes.
        val imp = if (bigImports.isEmpty()) null else com.mapcreator.map.PlayWorld(q.copy(objects = bigImports, collisions = emptyList())); val relief = ter != null || imp != null
        fun terAt(x: Float, z: Float): Float { val a = ter?.ground(x, -z, 1e6f); val c = imp?.ground(x, -z, yBase + 2.2f); return (if (a == null) c else if (c == null) a else maxOf(a, c))?.let { it - yBase } ?: 0f }

        val floor = com.mapcreator.map.PlayWorld(q.copy(objects = objs, collisions = emptyList())); fun hasFloor(x: Float, z: Float) = floor.ground(x, z, yBase + 6f)?.let { it > yBase - 1f } == true || ter?.ground(x, z, 1e6f) != null
        var floorless = marks.none { hasFloor(it.pos.x, it.pos.z) }; if (floorless) warn.add("El mapa no tiene piso dibujado: en el juego se va a caminar sobre el color del cielo. Agregá un plano o terreno")

        // ---- Grilla de caminos ----
        val gx0 = b.min.x; val gz0 = -b.max.z; val gw = b.size.x; val gh = b.size.z
        if (gw > MAX_SIZE || gh > MAX_SIZE) throw ExportException("El mapa mide ${gw.toInt()}×${gh.toInt()} m. Contraataque admite hasta ${MAX_SIZE.toInt()} m por lado")
        fun build(c: Float, ox: Float, oz: Float): Grid { val s = solids.map { it.moved(ox - gx0, oz - gz0) }; return Grid(c, ceil((ox + gw) / c).toInt().coerceAtLeast(4), ceil((oz + gh) / c).toInt().coerceAtLeast(4), s, ox, oz, gw, gh, { x, z -> terAt(x - ox + gx0, z - oz + gz0) }) { x, z -> floorless || hasFloor(x - ox + gx0, -(z - oz + gz0)) } }
        // Se prueban varias medidas y posiciones de celda: así un pasillo angosto coincide con el centro de una fila de celdas.
        fun best(): Grid? { var b: Grid? = null; var bs = 0f
            for ((c, w) in listOf(.8f to 1f, 1f to .98f, .6f to .93f)) for (ph in 0..3) { val g = build(c, if (ph and 1 == 0) 0f else c / 2, if (ph and 2 == 0) 0f else c / 2); val a = t0.mapNotNull { g.near(it.pos, gx0 - g.ox, gz0 - g.oz) }; val e = t1.mapNotNull { g.near(it.pos, gx0 - g.ox, gz0 - g.oz) }; if (a.isEmpty() || e.isEmpty()) continue
                g.flood(a[0]); if (e.none { g.reach[it] }) continue; val sc = g.reach.count { it } * c * c * w; if (sc > bs * 1.01f) { bs = sc; b = g } }
            return b }
        var probe = best()
        if (probe == null && !floorless) { floorless = true; probe = best(); if (probe != null) warn.add("Hay partes sin piso entre los dos equipos: en el juego se cruzan caminando sobre el color del cielo. Agregá un piso que una las zonas") }
        if (probe == null) { val g = build(.8f, 0f, 0f); for ((t, n) in listOf(t0 to "GUERRILLA", t1 to "GIGN")) if (t.none { g.near(it.pos, gx0, gz0) != null }) throw ExportException("La aparición de $n está dentro de una pared, sobre un objeto o a otra altura que la mayoría. Movela a un lugar libre del suelo")
            throw ExportException("No hay camino entre las apariciones de los dos equipos: los bots no podrían encontrarse. Revisá que haya puertas o pasillos de al menos 1 m") }
        val cs = probe.c
        // La pantalla de elección de equipo mira siempre el mismo punto: se corre el mapa, de a celdas enteras, para que ahí haya lugar libre.
        var ox = probe.ox; var oz = probe.oz; var bestCost = Float.MAX_VALUE; var found = false; val need = ceil(1.6f / cs).toInt()
        for (cz in 0 until probe.h) for (cx in 0 until probe.w) { val kx = Math.round(TITLE_X / cs - cx - .5f); val kz = Math.round(TITLE_Z / cs - cz - .5f); if (kx < 0 || kz < 0) continue; val dx = probe.ox + kx * cs; val dz = probe.oz + kz * cs
            val cw = (dx + gw) / cs; val ch = (dz + gh) / cs; if (cw > MAX_CELLS || ch > MAX_CELLS || cw * ch >= bestCost) continue
            if ((-need..need).all { a -> (-need..need).all { c -> probe.free(cx + a, cz + c) && abs(probe.height[(cz + c) * probe.w + cx + a]) < .3f } }) { bestCost = cw * ch; ox = dx; oz = dz; found = true } }
        if (!found) warn.add("No hay un espacio libre de 4×4 m bien ubicado para la pantalla de elegir equipo: ahí los soldados pueden verse dentro de una pared. La partida no se afecta")
        val grid = build(cs, ox, oz)
        fun cell(m: Marker) = grid.near(m.pos, gx0 - ox, gz0 - oz)
        val c0 = t0.mapNotNull { cell(it) }; val c1 = t1.mapNotNull { cell(it) }
        grid.flood(c0[0])
        val sp0 = grid.around(c0.filter { grid.reach[it] }, 9); val sp1 = grid.around(c1.filter { grid.reach[it] }, 9)
        val free = grid.reach.indices.filter { grid.reach[it] && grid.spawnable(it) }
        if (free.size < 20) throw ExportException("Hay muy poco suelo libre para jugar"); if (sp0.size < 4 || sp1.size < 4) warn.add("Hay menos de 4 lugares para aparecer en un equipo: algunos soldados van a salir juntos")

        // ---- Geometría ----
        val place = { v: Vec3 -> Vec3(v.x - gx0 + ox, v.y - yBase, -v.z - gz0 + oz) }
        // Pisos, calles y plataformas que tapan el terreno que tienen debajo.
        val covers = objs.filter { it.role == Role.FLOOR || it.prim?.kind == PrimKind.ROAD || it.prim?.kind == PrimKind.PLATFORM }.flatMap { sheets(q, it) }.map { conv(it).moved(ox - gx0, oz - gz0) }
        fun geo(d: Float) = Geometry(look, drawn, d, covers, place).let { a -> if (o.source == null) a else Geometry(q, objs, d, covers, place).let { b -> if (b.tris < a.tris) b else a } }
        var g = geo(o.tile); for (k in floatArrayOf(1.3f, 1.6f)) if (g.tris > 4500) g = geo(o.tile * k).let { n -> if (n.tris < g.tris) n else g }
        warn.addAll(g.warnings)
        if (g.tris > 5000) warn.add("El mapa tiene ${g.tris} triángulos una vez dividido para PS2. Con más de 5000 el juego puede ir lento: probá otro nivel de Optimizar o quitá detalles")
        val c = write(p, grid, g, sp0, sp1, free, relief)
        val readme = "MAPA «${p.name}» PARA CONTRAATAQUE\n\n1. Guardá una copia de los archivos map.c y map.h de tu repositorio.\n2. Subí estos map.c y map.h a la raíz del repositorio, reemplazando los anteriores.\n3. GitHub Actions compila el juego solo.\n\nMapa: ${grid.w}×${grid.h} celdas de ${f(cs).trimEnd('f')} m, ${g.tris} triángulos, ${g.textures.size} texturas, ${grid.solids.size} sólidos.\nGUERRILLA: ${sp0.size} lugares. GIGN: ${sp1.size} lugares.\n\nLas puertas se exportan abiertas. No se exportan objetos para recoger, zonas ni luces, porque el juego todavía no los usa.\n" + if (warn.isEmpty()) "" else "\nAvisos:\n" + warn.joinToString("\n") { "- $it" } + "\n"
        return ExportResult(linkedMapOf("map.c" to c.toByteArray(Charsets.US_ASCII), "map.h" to ContraataqueCode.header(grid.w, grid.h, f(cs)).toByteArray(Charsets.US_ASCII), "LEEME.txt" to readme.toByteArray()), warn)
    }

    /** Rectángulos horizontales que se pisan en un objeto sin inclinar, aunque sean láminas sin espesor como el asfalto. */
    private fun sheets(p: Project, o: SceneObject): List<Solid> { if (o.rot.x != 0f || o.rot.z != 0f || o.scale.x <= 0 || o.scale.y <= 0 || o.scale.z <= 0) return emptyList(); val m = p.meshOf(o)!!; val f = MeshOps.flat(m); val by = HashMap<Int, FloatArray>()
        if (m.parts.any { p.materialOf(o, it.slot)?.alpha.let { a -> a != null && a != AlphaMode.OPAQUE } }) return emptyList()
        for (t in f.indices step 3) { val a = m.p(f[t]); val b = m.p(f[t + 1]); val c = m.p(f[t + 2]); val n = (b - a).cross(c - a); if (n.length() < 1e-9f || n.normalized().y < .9999f) continue
            val r = by.getOrPut(Math.round(a.y * 1000)) { floatArrayOf(1e9f, 1e9f, -1e9f, -1e9f, 0f) }; r[0] = minOf(r[0], a.x, b.x, c.x); r[1] = minOf(r[1], a.z, b.z, c.z); r[2] = maxOf(r[2], a.x, b.x, c.x); r[3] = maxOf(r[3], a.z, b.z, c.z); r[4] += n.length() / 2 }
        // Solo cuenta si las caras llenan todo el rectángulo.
        return by.filter { (_, r) -> val full = (r[2] - r[0]) * (r[3] - r[1]); full > .01f && abs(r[4] - full) < full * .01f }.map { (y, r) -> val c = Mat4.point(o.matrix, Vec3((r[0] + r[2]) / 2, y / 1000f, (r[1] + r[3]) / 2)); Solid(c.x, c.z, (r[2] - r[0]) / 2 * o.scale.x, (r[3] - r[1]) / 2 * o.scale.z, c.y - .01f, c.y, c.y, o.rot.y) } }

    /** Celdas donde puede pararse un soldado. Dos celdas vecinas libres siempre se pueden recorrer. */
    private class Grid(val c: Float, val w: Int, val h: Int, val solids: List<S>, val ox: Float, val oz: Float, val gw: Float, val gh: Float, val ter: (Float, Float) -> Float, floor: (Float, Float) -> Boolean) {
        val base = BooleanArray(w * h) { floor((it % w + .5f) * c, (it / w + .5f) * c) }; val height = FloatArray(w * h); val reach = BooleanArray(w * h); val bw = ceil(w * c / BUCKET).toInt(); val bh = ceil(h * c / BUCKET).toInt(); val buckets = Array(bw * bh) { IntList(8) }
        init { solids.forEachIndexed { i, s -> val m = .75f; for (z in ((s.cz - s.ez - m) / BUCKET).toInt().coerceIn(0, bh - 1)..((s.cz + s.ez + m) / BUCKET).toInt().coerceIn(0, bh - 1)) for (x in ((s.cx - s.ex - m) / BUCKET).toInt().coerceIn(0, bw - 1)..((s.cx + s.ex + m) / BUCKET).toInt().coerceIn(0, bw - 1)) buckets[z * bw + x].add(i) } }
        private inline fun near(x: Float, z: Float, f: (S) -> Unit) { val l = buckets[(z / BUCKET).toInt().coerceIn(0, bh - 1) * bw + (x / BUCKET).toInt().coerceIn(0, bw - 1)]; for (i in 0 until l.size) f(solids[l.a[i]]) }
        fun ground(x: Float, z: Float, max: Float): Float { var g = ter(x, z); near(x, z) { s -> val (lx, lz) = s.local(x, z); if (abs(lx) <= s.hx && abs(lz) <= s.hz) { val t = s.topAt(lz); if (t <= max && t > g) g = t } }; return g }
        fun clear(x: Float, z: Float, y: Float, r: Float): Boolean { if (x < ox + .45f || z < oz + .45f || x > ox + gw - .45f || z > oz + gh - .45f) return false; near(x, z) { s -> val (d, pz) = dist(s, x, z)
        if (d < r && s.y0 < y + 1.7f && s.topAt(pz) > y + STEP) return false }; return true }
        fun cx(i: Int) = (i % w + .5f) * c
        fun cz(i: Int) = (i / w + .5f) * c
        /** El juego hace aparecer siempre a altura 0: sirve el suelo cercano a 0 y también el relieve, porque sube solo. */
        fun spawnable(i: Int) = abs(height[i]) < .3f || abs(height[i] - ter(cx(i), cz(i))) < .02f
        fun free(x: Int, z: Int) = x in 0 until w && z in 0 until h && reach[z * w + x]
        /** Celda libre más cercana a un punto del editor. */
        fun near(v: Vec3, sx: Float, sz: Float): Int? { val x = v.x - sx; val z = -v.z - sz; return (0 until w * h).filter { val dx = cx(it) - x; val dz = cz(it) - z; dx * dx + dz * dz < 9f }.sortedBy { val dx = cx(it) - x; val dz = cz(it) - z; dx * dx + dz * dz }.firstOrNull { val y = ground(cx(it), cz(it), STEP); base[it] && (abs(y) < .3f || y == ter(cx(it), cz(it))) && clear(cx(it), cz(it), y, R) } }
        private fun step(a: Int, b: Int, ha: Float): Float? { if (!base[b]) return null; val g = ground(cx(b), cz(b), ha + STEP); if (abs(g - ha) > STEP || !clear(cx(b), cz(b), g, R)) return null; for (k in 1..3) { val x = cx(a) + (cx(b) - cx(a)) * k / 4; val z = cz(a) + (cz(b) - cz(a)) * k / 4; if (!clear(x, z, maxOf(ha, g), R - .06f)) return null }; return g }
        private fun around(i: Int, f: (Int) -> Unit) { val x = i % w; val z = i / w; if (x > 0) f(i - 1); if (x < w - 1) f(i + 1); if (z > 0) f(i - w); if (z < h - 1) f(i + w) }
        fun flood(start: Int) { val blocked = BooleanArray(w * h)
            repeat(6) { reach.fill(false); val order = IntList(); reach[start] = true; height[start] = ground(cx(start), cz(start), STEP); order.add(start); var k = 0
                while (k < order.size) { val i = order.a[k++]; around(i) { j -> if (!reach[j] && !blocked[j]) step(i, j, height[i])?.let { reach[j] = true; height[j] = it; order.add(j) } } }
                // Una pared justo entre dos celdas libres confundiría a los bots: se anula la que quedó más lejos.
                var bad = false; for (n in order.size - 1 downTo 0) { val i = order.a[n]; if (blocked[i]) continue; around(i) { j -> if (reach[j] && !blocked[j] && !blocked[i] && (step(i, j, height[i]) == null || abs(height[i] - height[j]) > STEP)) { if (i != start) { blocked[i] = true; bad = true } } } }
                if (!bad) return } }
        fun around(seeds: List<Int>, n: Int): List<Int> { val out = LinkedHashSet<Int>(); val q = ArrayDeque(seeds); val seen = seeds.toHashSet(); while (q.isNotEmpty() && out.size < n) { val i = q.removeFirst(); if (spawnable(i) && out.none { abs(it % w - i % w) + abs(it / w - i / w) < 2 }) out.add(i); around(i) { j -> if (reach[j] && seen.add(j)) q.addLast(j) }; if (seen.size > 400) break }; return out.toList() }
    }

    /** Cajas de v metros donde pasan superficies empinadas; se usa con modelos importados grandes. */
    private fun voxels(m: Mesh, v: Float): List<Solid> { val b = m.bounds; val nx = ceil(b.size.x / v).toInt() + 1; val ny = ceil(b.size.y / v).toInt() + 1; val nz = ceil(b.size.z / v).toInt() + 1; if (nx.toLong() * ny * nz > 3_000_000) return listOf(); val fill = BooleanArray(nx * ny * nz); val f = MeshOps.flat(m)
        for (t in f.indices step 3) { val a = m.p(f[t]); val e1 = m.p(f[t + 1]) - a; val e2 = m.p(f[t + 2]) - a; val n = e1.cross(e2); if (n.length() < 1e-9f || n.normalized().y > .6f) continue; val k = ceil(maxOf(e1.length(), e2.length(), (e1 - e2).length()) / (v * .5f)).toInt().coerceIn(1, 400)
            for (i in 0..k) for (j in 0..k - i) { val q = a + e1 * (i.toFloat() / k) + e2 * (j.toFloat() / k) - b.min; fill[((q.y / v).toInt() * nz + (q.z / v).toInt()) * nx + (q.x / v).toInt()] = true } }
        val out = ArrayList<Solid>(); fun at(x: Int, y: Int, z: Int) = fill[(y * nz + z) * nx + x]
        for (z in 0 until nz) for (x in 0 until nx) for (y in 0 until ny) { if (!at(x, y, z)) continue; var y1 = y; while (y1 + 1 < ny && at(x, y1 + 1, z)) y1++; var x1 = x; while (x1 + 1 < nx && (y..y1).all { at(x1 + 1, it, z) }) x1++; var z1 = z; while (z1 + 1 < nz && (y..y1).all { q -> (x..x1).all { at(it, q, z1 + 1) } }) z1++
            for (q in y..y1) for (r in z..z1) for (s in x..x1) fill[(q * nz + r) * nx + s] = false
            val lo = b.min + Vec3(x * v, y * v, z * v); val hi = b.min + Vec3((x1 + 1) * v, (y1 + 1) * v, (z1 + 1) * v); out.add(Solid((lo.x + hi.x) / 2, (lo.z + hi.z) / 2, (hi.x - lo.x) / 2, (hi.z - lo.z) / 2, lo.y, hi.y, hi.y, 0f)) }
        return out }

    // ---- Geometría dividida para el GS: sin repetición de textura y con triángulos chicos, porque el juego usa UV afines ----

    private class V(val p: Vec3, val u: Float, val v: Float)
    private class Batch(val tex: Int, val small: Boolean) { val pos = ArrayList<IntArray>(); val map = HashMap<List<Int>, Int>(); val idx = IntList(); val uv = IntList(); val n = ArrayList<Vec3>(); val col = IntList()
        fun vert(p: Vec3): Int { val k = intArrayOf(Math.round(p.x * 256), Math.round(p.y * 256), Math.round(p.z * 256)); return map.getOrPut(k.toList()) { pos.add(k); pos.size - 1 } } }

    private class Geometry(p: Project, objs: List<SceneObject>, tile: Float, covers: List<S>, conv: (Vec3) -> Vec3) {
        val warnings = ArrayList<String>()
        val textures = ArrayList<IntArray>(); val batches = ArrayList<Batch>(); var tris = 0
        private class Use(val m: Material, val img: Image) { var area = 0.0; var uvArea = 0.0; var repeats = false; val tint = HashMap<Int, Int>() }
        init {
            val keys = HashMap<String, String>(); fun key(m: Material, img: Image) = keys.getOrPut(m.id) { "${img.w}x${img.h}|${img.px.contentHashCode()}|${m.color}|${m.alpha}" }
            class T(val key: String?, val m: Material?, val v: List<V>, val col: Int, val small: Boolean)
            val all = ArrayList<T>(); val uses = LinkedHashMap<String, Use>()
            for (o in objs) { val s = p.bounds(o)!!.size; val small = maxOf(s.x, s.y, s.z) < 3.2f; val flip = Mat4.determinant3(o.matrix) < 0
                for (part in Bake.parts(p, o)) { val me = part.mesh; val f = MeshOps.flat(me); val m = part.material; val img = m?.textureId?.let { p.textureMap[it]?.image }; val k0 = if (img != null) key(m, img) else null; val u = if (img != null) uses.getOrPut(key(m, img)) { Use(m, img) } else null
                    for (t in f.indices step 3) { val q = (0..2).map { k -> val i = f[t + k]; V(conv(Mat4.point(o.matrix, me.p(i))), me.uv[i * 2], me.uv[i * 2 + 1]) }
                        // Invertir Z ya cambia el sentido de las caras; los objetos espejados lo cambian otra vez.
                        val l = if (flip) q else listOf(q[0], q[2], q[1]); val n = (l[1].p - l[0].p).cross(l[2].p - l[0].p); val a = n.length() / 2; if (a < 1e-7f) continue; val nn = n * (.5f / a)
                        // Caras apoyadas en el suelo que nunca se ven.
                        if (nn.y < -.9f && l.all { it.p.y < .05f }) continue
                        if (u != null) { u.area += a; u.uvArea += abs((l[1].u - l[0].u) * (l[2].v - l[0].v) - (l[2].u - l[0].u) * (l[1].v - l[0].v)) / 2.0; if (l.any { it.u < -.02f || it.u > 1.02f || it.v < -.02f || it.v > 1.02f }) u.repeats = true }
                        val vc = me.col?.let { c -> MeshOps.mix(c[f[t]], MeshOps.mix(c[f[t + 1]], c[f[t + 2]])) } ?: -1
                        all.add(T(k0, m, l, SoftRenderer.mul(m?.color ?: rgb(200, 200, 200), vc), small)); if (m?.doubleSided == true) all.add(T(k0, m, listOf(l[0], l[2], l[1]), SoftRenderer.mul(m.color, vc), small)) } } }
            val ranked = uses.values.sortedByDescending { it.area }; if (ranked.size > MAX_TEX) warnings.add("El juego admite $MAX_TEX texturas de mapa. Las que menos superficie cubren van con color liso: ${ranked.drop(MAX_TEX).joinToString { it.m.name }}")
            class Tx(val id: Int, val k: Int); val tx = HashMap<String, Tx>()
            ranked.take(MAX_TEX).forEachIndexed { i, u -> val metres = if (u.uvArea > 1e-9) sqrt(u.area / u.uvArea) else 1.0; val k = if (u.repeats) Math.round(tile / metres).toInt().coerceIn(1, 4) else 1
                val cell = TexOps.smooth(u.img, TEX / k, TEX / k); val solid = cell.px.filter { it.ca >= 128 }; val avg = if (solid.isEmpty()) 0 else rgb(solid.sumOf { it.cr } / solid.size, solid.sumOf { it.cg } / solid.size, solid.sumOf { it.cb } / solid.size); textures.add(IntArray(TEX * TEX) { q -> val c0 = cell[(q % TEX) % cell.w, (q / TEX) % cell.h]; val c = SoftRenderer.mul(if (c0.ca < 128 && u.m.alpha == AlphaMode.CUTOUT) avg and 0xFFFFFF else c0, u.m.color); val a = when (u.m.alpha) { AlphaMode.OPAQUE -> 128; AlphaMode.CUTOUT -> if (c.ca < 128) 0 else 128; else -> c.ca * 128 / 255 }; (a shl 24) or (c.cb shl 16) or (c.cg shl 8) or c.cr }); tx[key(u.m, u.img)] = Tx(i, k) }
            val by = LinkedHashMap<String, Batch>()
            fun emit(t: T, tex: Int, tri: List<V>, col: Int) { val c = (tri[0].p + tri[1].p + tri[2].p) * (1 / 3f); val alpha = t.m != null && t.m.alpha != AlphaMode.OPAQUE
                var n = 0; var b: Batch; while (true) { b = by.getOrPut("${if (alpha) 1 else 0}|${floor(c.x / 8).toInt()}|${floor(c.z / 8).toInt()}|$tex|${t.small}|$n") { Batch(tex, t.small) }; if (b.pos.size < 900) break; n++ }
                val i = tri.map { b.vert(it.p) }; if (i[0] == i[1] || i[1] == i[2] || i[0] == i[2]) return
                for (x in i) b.idx.add(x); if (tex >= 0) for (x in tri) { b.uv.add(Math.round(x.u.coerceIn(0f, 1f) * TEX * 16)); b.uv.add(Math.round(x.v.coerceIn(0f, 1f) * TEX * 16)) } else { b.n.add((tri[1].p - tri[0].p).cross(tri[2].p - tri[0].p).normalized()); b.col.add(col and 0xFFFFFF) }; tris++ }
            fun half(a: V, b: V) = V((a.p + b.p) * .5f, (a.u + b.u) / 2, (a.v + b.v) / 2)
            fun cut(t: T, tex: Int, a: V, b: V, c: V, col: Int, d: Int) { val l = floatArrayOf((b.p - a.p).length(), (c.p - b.p).length(), (a.p - c.p).length()); val m = l.indices.maxByOrNull { l[it] }!!
                if (l[m] <= tile * 1.52f || d > 10) { emit(t, tex, listOf(a, b, c), col); return }
                when (m) { 0 -> { val q = half(a, b); cut(t, tex, a, q, c, col, d + 1); cut(t, tex, q, b, c, col, d + 1) } 1 -> { val q = half(b, c); cut(t, tex, a, b, q, col, d + 1); cut(t, tex, a, q, c, col, d + 1) } else -> { val q = half(c, a); cut(t, tex, a, b, q, col, d + 1); cut(t, tex, q, b, c, col, d + 1) } } }
            fun T.same(o: T) = key == o.key && m === o.m && col == o.col && small == o.small
            for ((t, shape) in convex(all, { it.v }, { a, b -> a.same(b) })) { val x = t.key?.let { tx[it] }; val col = if (x != null) 0 else { val u = t.key?.let { uses[it] }; if (u == null) t.col else u.tint.getOrPut(t.col) { var r = 0L; var g = 0L; var b = 0L; for (c in u.img.px) { r += c.cr; g += c.cg; b += c.cb }; val n = u.img.px.size; SoftRenderer.mul(rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt()), t.col) } }
                for (part in uncovered(shape, covers)) for (h in 1 until part.size - 1) { val v = listOf(part[0], part[h], part[h + 1])
                    if (x == null) { cut(t, -1, v[0], v[1], v[2], col, 0); continue }
                    for (poly in tiles(v.map { V(it.p, it.u / x.k, it.v / x.k) })) for (i in 1 until poly.size - 1) cut(t, x.id, poly[0], poly[i], poly[i + 1], 0, 0) } }
            // Lo transparente se dibuja al final.
            for ((k, b) in by.entries.sortedBy { it.key }) if (b.idx.size > 0) batches.add(b)
        }
        /**
         * Quita de un suelo la parte tapada por otro apoyado casi a la misma altura. Hace falta porque el juego calcula la
         * profundidad en línea recta dentro de cada triángulo, y el de abajo asomaría a través del de arriba.
         */
        private fun uncovered(t: List<V>, covers: List<S>): List<List<V>> { val n = (t[1].p - t[0].p).cross(t[2].p - t[0].p); if (n.normalized().y < .9f) return listOf(t); var out = listOf(t)
            for (c in covers) { if (t.none { c.top > it.p.y + .008f && c.top < it.p.y + .3f }) continue; val next = ArrayList<List<V>>()
                for (poly in out) { var inside = poly; val keep = ArrayList<List<V>>()
                    for (side in 0..3) { fun d(v: V): Float { val (x, z) = c.local(v.p.x, v.p.z)
                    return when (side) { 0 -> x - c.hx + .15f; 1 -> -x - c.hx + .15f; 2 -> z - c.hz + .15f; else -> -z - c.hz + .15f } }; val outer = split(inside, 1) { d(it) }; if (outer.size > 2 && area(outer) > 1e-4f) keep.add(outer); inside = split(inside, -1) { d(it) }; if (inside.size < 3) break }
                    val y = if (inside.size < 3) 0f else inside.map { it.p.y }.average().toFloat(); if (inside.size < 3 || area(inside) < 1e-4f || c.top <= y + .008f || c.top >= y + .3f) next.add(poly) else next.addAll(keep) }
                out = next }
            return out }
        private fun area(l: List<V>): Float { var a = Vec3.ZERO; for (i in 1 until l.size - 1) a += (l[i].p - l[0].p).cross(l[i + 1].p - l[0].p); return a.length() / 2 }
        private inline fun split(l: List<V>, sign: Int, d: (V) -> Float): List<V> { val o = ArrayList<V>(); for (i in l.indices) { val a = l[i]; val b = l[(i + 1) % l.size]; val da = d(a) * sign; val db = d(b) * sign; if (da >= 0) o.add(a); if ((da > 1e-5f && db < -1e-5f) || (da < -1e-5f && db > 1e-5f)) { val k = da / (da - db); o.add(V(a.p + (b.p - a.p) * k, a.u + (b.u - a.u) * k, a.v + (b.v - a.v) * k)) } }; return o }
        /** Une triángulos vecinos del mismo plano y con la textura continua en polígonos convexos: al dividirlos en baldosas salen menos pedazos. */
        private fun <X> convex(all: List<X>, get: (X) -> List<V>, same: (X, X) -> Boolean): List<Pair<X, List<V>>> {
            fun k(v: V) = Triple(Math.round(v.p.x * 1000), Math.round(v.p.y * 1000), Math.round(v.p.z * 1000))
            class P(val x: X, var v: List<V>) { var live = true; val n = (v[1].p - v[0].p).cross(v[2].p - v[0].p).normalized() }
            val l = all.map { P(it, get(it)) }; val edge = HashMap<Any, ArrayList<P>>(); for (q in l) for (i in q.v.indices) edge.getOrPut(k(q.v[i]) to k(q.v[(i + 1) % q.v.size])) { ArrayList(1) }.add(q)
            fun uvAt(q: P, at: V): Boolean { val a = q.v[0]; val b = q.v[1]; val c = q.v[2]; val m = (b.p - a.p).cross(c.p - a.p); val d = m.dot(m); if (d < 1e-14f) return false; val y = (at.p - a.p).cross(c.p - a.p).dot(m) / d; val z = (b.p - a.p).cross(at.p - a.p).dot(m) / d; val x = 1 - y - z; return abs(a.u * x + b.u * y + c.u * z - at.u) < 2e-3f && abs(a.v * x + b.v * y + c.v * z - at.v) < 2e-3f && abs((at.p - a.p).dot(q.n)) < 2e-3f }
            for (q in l) { if (!q.live) continue; var again = true
                while (again) { again = false
                    for (i in q.v.indices) { val a = q.v[i]; val b = q.v[(i + 1) % q.v.size]; val o = edge[k(b) to k(a)]?.firstOrNull { it.live && it !== q && it.n.dot(q.n) > .99995f && same(q.x, it.x) } ?: continue
                        if (o.v.any { !uvAt(q, it) }) continue; val j = o.v.indices.firstOrNull { k(o.v[it]) == k(b) && k(o.v[(it + 1) % o.v.size]) == k(a) } ?: continue
                        val r = ArrayList<V>(); for (s in 1..q.v.size) r.add(q.v[(i + s) % q.v.size]); for (s in 2 until o.v.size) r.add(o.v[(j + s) % o.v.size])
                        // r empieza en b, recorre q hasta a y sigue por el otro polígono hasta volver a b.
                        var ok = true; val c = ArrayList<V>(); for (s in r.indices) { val p0 = r[(s + r.size - 1) % r.size].p; val p1 = r[s].p; val p2 = r[(s + 1) % r.size].p; val e = (p1 - p0).normalized().cross((p2 - p1).normalized()).dot(q.n); if (e < -1e-3f || (abs(e) <= 1e-3f && (p1 - p0).dot(p2 - p1) < 0)) { ok = false; break }; if (e > 1e-3f) c.add(r[s]) }
                        if (!ok || c.size < 3 || c.size > 12) continue
                        o.live = false; q.v = c; for (s in c.indices) edge.getOrPut(k(c[s]) to k(c[(s + 1) % c.size])) { ArrayList(1) }.add(q); again = true; break } } }
            return l.filter { it.live }.map { it.x to it.v } }
        /** Corta un triángulo por los bordes de cada repetición y lleva las UV al rango 0..1. */
        private fun tiles(t: List<V>): List<List<V>> {
            fun clip(l: List<V>, axis: Int, at: Float, keepAbove: Boolean): List<V> { val o = ArrayList<V>(); fun d(x: V) = ((if (axis == 0) x.u else x.v) - at) * if (keepAbove) 1 else -1
                for (i in l.indices) { val a = l[i]; val b = l[(i + 1) % l.size]; val da = d(a); val db = d(b); if (da >= 0) o.add(a); if ((da > 1e-6f && db < -1e-6f) || (da < -1e-6f && db > 1e-6f)) { val k = da / (da - db); o.add(V(a.p + (b.p - a.p) * k, a.u + (b.u - a.u) * k, a.v + (b.v - a.v) * k)) } }; return o }
            fun range(f: (V) -> Float): IntRange { val lo = floor(t.minOf(f) + 1e-3f).toInt(); val hi = ceil(t.maxOf(f) - 1e-3f).toInt() - 1; return lo..maxOf(lo, hi) }
            val out = ArrayList<List<V>>(); val ur = range { it.u }; val vr = range { it.v }; if ((ur.last - ur.first + 1L) * (vr.last - vr.first + 1L) > 4000) return listOf(t.map { V(it.p, it.u - ur.first, it.v - vr.first) })
            for (i in ur) for (j in vr) { var l = t; if (ur.first != ur.last) { l = clip(l, 0, i.toFloat(), true); l = clip(l, 0, i + 1f, false) }; if (vr.first != vr.last && l.size > 2) { l = clip(l, 1, j.toFloat(), true); l = clip(l, 1, j + 1f, false) }; if (l.size > 2) out.add(l.map { V(it.p, it.u - i, it.v - j) }) }
            return out }
    }

    private fun f(v: Float) = String.format(Locale.US, "%.4f", v).trimEnd('0').let { if (it.endsWith('.')) it + "0" else it } + "f"

    private fun write(p: Project, g: Grid, geo: Geometry, sp0: List<Int>, sp1: List<Int>, free: List<Int>, terrain: Boolean): String {
        val s = StringBuilder(1 shl 20); s.append("/* map.c - mapa \"${safe(p.name)}\", generado por PS1 & PS2 MAP CREATOR para CONTRAATAQUE.\n * Reemplaza al map.c original. Para cambiarlo, edita el mapa en la aplicacion y volve a exportar. */\n#include \"map.h\"\n#include <stdio.h>\n\n")
        fun arr(d: String, l: List<String>, per: Int) { s.append("static const $d = {\n"); if (l.isEmpty()) s.append("0") else l.chunked(per).forEach { s.append(it.joinToString(",")).append(",\n") }; s.append("};\n") }
        s.append("typedef struct { float cx, cz, hx, hz, y0, y1, y2, sx, sz; int tall; } solid_t;\ntypedef struct { int v0, nv, i0, nt, f0, tex, small; float x, y, z, r; } batch_t;\n\n")
        s.append("#define BUCKET ${f(BUCKET)}\n#define BUCK_W ${g.bw}\n#define BUCK_H ${g.bh}\n#define EDGE_X0 ${f(g.ox)}\n#define EDGE_Z0 ${f(g.oz)}\n#define EDGE_X1 ${f(g.ox + g.gw)}\n#define EDGE_Z1 ${f(g.oz + g.gh)}\n#define TEX_S $TEX\n#define N_TEX ${geo.textures.size}\n#define N_SP0 ${sp0.size}\n#define N_SP1 ${sp1.size}\n#define N_FREE ${free.size}\n")
        val vs = ArrayList<String>(); val ix = ArrayList<String>(); val uv = ArrayList<String>(); val fn = ArrayList<String>(); val fc = ArrayList<String>(); val bs = ArrayList<String>(); var i0 = 0
        // Los triángulos sin textura van al principio, así sus normales y colores comparten numeración.
        for (b in geo.batches) { val v0 = vs.size; val nt = b.idx.size / 3; b.pos.forEach { vs.add("{${it[0]},${it[1]},${it[2]}}") }; val f0 = fn.size
            for (i in 0 until b.idx.size) ix.add(b.idx.a[i].toString()); if (b.tex >= 0) for (i in 0 until b.uv.size) uv.add(b.uv.a[i].toString()) else repeat(nt * 6) { uv.add("0") }
            for (n in b.n) fn.add("{${Math.round(n.x * 127)},${Math.round(n.y * 127)},${Math.round(n.z * 127)}}"); for (i in 0 until b.col.size) fc.add("0x${Integer.toHexString(b.col.a[i])}u")
            val lo = IntArray(3) { k -> b.pos.minOf { it[k] } }; val hi = IntArray(3) { k -> b.pos.maxOf { it[k] } }; val c = FloatArray(3) { (lo[it] + hi[it]) / 512f }; val r = b.pos.maxOf { q -> var d = 0f; for (k in 0..2) { val e = q[k] / 256f - c[k]; d += e * e }; sqrt(d) } + .05f
            bs.add("{$v0,${b.pos.size},$i0,$nt,$f0,${b.tex},${if (b.small) 1 else 0},${f(c[0])},${f(c[1])},${f(c[2])},${f(r)}}"); i0 += nt }
        s.append("#define N_VERTS ${vs.size}\n#define N_BATCH ${bs.size}\n#define N_FLAT ${fn.size}\n#define MAX_BV ${geo.batches.maxOfOrNull { it.pos.size } ?: 1}\n")
        val tw = if (terrain) g.w + 1 else 1; val th = if (terrain) g.h + 1 else 1; s.append("#define TER_W $tw\n#define TER_H $th\n#define TER_S ${f(g.c)}\n\n")
        arr("char *const M_TILES[MAP_H]", (0 until g.h).map { z -> "\"" + (0 until g.w).joinToString("") { x -> if (g.reach[z * g.w + x]) "." else "#" } + "\"" }, 1)
        arr("short M_SP0[]", sp0.map { it.toString() }, 16); arr("short M_SP1[]", sp1.map { it.toString() }, 16); arr("short M_FREE[]", free.map { it.toString() }, 24)
        arr("solid_t M_SOL[]", g.solids.map { "{${listOf(it.cx, it.cz, it.hx, it.hz, it.y0, it.y1, it.y2, it.sx, it.sz).joinToString(",") { v -> f(v) }},${if (it.y0 < .8f && minOf(it.y1, it.y2) > 2f) 1 else 0}}" }, 1)
        val st = ArrayList<String>(); val bl = ArrayList<String>(); for (l in g.buckets) { st.add(bl.size.toString()); for (i in 0 until l.size) bl.add(l.a[i].toString()) }; st.add(bl.size.toString()); arr("int M_BS[]", st, 24); arr("short M_BL[]", bl, 24)
        if (terrain) arr("short M_TER[]", (0 until tw * th).map { i -> Math.round(g.ter(i % tw * g.c, i / tw * g.c) * 100).toString() }, 24)
        arr("short M_V[][3]", vs, 8); arr("uint16_t M_I[]", ix, 24); arr("uint16_t M_UV[]", uv, 24); arr("signed char M_FN[][3]", fn, 12).let { if (fn.isEmpty()) { val e = "static const signed char M_FN[][3] = {\n0};\n"; val k = s.lastIndexOf(e); if (k >= 0) s.replace(k, k + e.length, "static const signed char M_FN[1][3] = {{0,0,0}};\n") } }; arr("uint32_t M_FC[]", fc, 12); arr("batch_t M_B[]", bs, 1)
        s.append("static const uint32_t M_TEX[N_TEX + 1][TEX_S * TEX_S] __attribute__((aligned(128))) = {\n"); for (t in geo.textures) { s.append("{"); t.toList().chunked(16).forEach { l -> s.append(l.joinToString(",") { "0x" + Integer.toHexString(it) }).append(",\n") }; s.append("},\n") }; s.append("{0}};\n")
        return s.append(ContraataqueCode.BODY).toString()
    }
}
