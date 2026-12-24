package com.mapcreator.map

import com.mapcreator.collision.CollisionOps
import com.mapcreator.core.*
import com.mapcreator.objects.ObjectOps
import com.mapcreator.textures.TexOps

/** Edición de la cuadrícula 2D. */
object TileOps {
    data class Region(val x0: Int, val y0: Int, val x1: Int, val y1: Int) { val w get() = x1 - x0 + 1; val h get() = y1 - y0 + 1
        companion object { fun of(ax: Int, ay: Int, bx: Int, by: Int, m: TileMap) = Region(minOf(ax, bx).coerceIn(0, m.w - 1), minOf(ay, by).coerceIn(0, m.h - 1), maxOf(ax, bx).coerceIn(0, m.w - 1), maxOf(ay, by).coerceIn(0, m.h - 1)) } }
    /** Portapapeles de celdas; collision es opcional. */
    class Clip(val w: Int, val h: Int, val cells: IntArray)

    private fun layer(m: TileMap, l: Int, f: (IntArray) -> IntArray?): TileMap {
        val t = m.layers.getOrNull(l) ?: return m; if (t.locked) return m
        val n = f(t.cells) ?: return m
        return m.copy(layers = m.layers.mapIndexed { i, x -> if (i == l) x.copy(cells = n) else x })
    }
    private inline fun line(x0: Int, y0: Int, x1: Int, y1: Int, f: (Int, Int) -> Unit) { val n = maxOf(1, Math.abs(x1 - x0), Math.abs(y1 - y0)); for (i in 0..n) f(Math.round(x0 + (x1 - x0) * i / n.toFloat()), Math.round(y0 + (y1 - y0) * i / n.toFloat())) }

    /** Pinta una línea de celdas con pincel cuadrado; tile 0 borra. */
    fun stroke(m: TileMap, l: Int, x0: Int, y0: Int, x1: Int, y1: Int, size: Int, tile: Int): TileMap = layer(m, l) { src ->
        var out: IntArray? = null
        line(x0, y0, x1, y1) { cx, cy -> for (dy in 0 until size) for (dx in 0 until size) { val x = cx + dx - size / 2; val y = cy + dy - size / 2; if (x in 0 until m.w && y in 0 until m.h && (out ?: src)[y * m.w + x] != tile) { if (out == null) out = src.copyOf(); out!![y * m.w + x] = tile } } }
        out }
    fun rect(m: TileMap, l: Int, r: Region, tile: Int, border: Boolean = false) = layer(m, l) { s -> s.copyOf().also { for (y in r.y0..r.y1) for (x in r.x0..r.x1) if (!border || x == r.x0 || x == r.x1 || y == r.y0 || y == r.y1) it[y * m.w + x] = tile } }
    fun fill(m: TileMap, l: Int, x: Int, y: Int, tile: Int): TileMap = layer(m, l) { s ->
        if (x !in 0 until m.w || y !in 0 until m.h || s[y * m.w + x] == tile) null else { val o = s.copyOf(); val from = o[y * m.w + x]; val st = IntList(); st.add(y * m.w + x)
            while (st.size > 0) { val k = st.a[--st.size]; if (o[k] != from) continue; o[k] = tile; val cx = k % m.w; val cy = k / m.w; if (cx > 0) st.add(k - 1); if (cx < m.w - 1) st.add(k + 1); if (cy > 0) st.add(k - m.w); if (cy < m.h - 1) st.add(k + m.w) }
            o } }
    fun copy(m: TileMap, l: Int, r: Region): Clip? = m.layers.getOrNull(l)?.let { t -> Clip(r.w, r.h, IntArray(r.w * r.h) { t.cells[(r.y0 + it / r.w) * m.w + r.x0 + it % r.w] }) }
    fun paste(m: TileMap, l: Int, c: Clip, x: Int, y: Int) = layer(m, l) { s -> s.copyOf().also { for (j in 0 until c.h) for (i in 0 until c.w) if (x + i in 0 until m.w && y + j in 0 until m.h) it[(y + j) * m.w + x + i] = c.cells[j * c.w + i] } }

    fun strokeCollision(m: TileMap, x0: Int, y0: Int, x1: Int, y1: Int, size: Int, v: Int): TileMap {
        val c = m.collision.copyOf(); var ch = false
        line(x0, y0, x1, y1) { cx, cy -> for (dy in 0 until size) for (dx in 0 until size) { val x = cx + dx - size / 2; val y = cy + dy - size / 2; if (x in 0 until m.w && y in 0 until m.h && c[y * m.w + x].toInt() != v) { c[y * m.w + x] = v.toByte(); ch = true } } }
        return if (ch) m.copy(collision = c) else m
    }
    fun rectCollision(m: TileMap, r: Region, v: Int) = m.copy(collision = m.collision.copyOf().also { for (y in r.y0..r.y1) for (x in r.x0..r.x1) it[y * m.w + x] = v.toByte() })
    /** Marca bloqueado donde hay tiles con altura y transitable donde hay suelo. */
    fun autoCollision(m: TileMap) = m.copy(collision = ByteArray(m.w * m.h) { i -> var v = 0; for (l in m.layers) if (l.visible) { val t = m.tile(l.cells[i]) ?: continue; if (t.height > 0) { v = CollisionKind.BLOCKED.ordinal + 1; break }; v = if (t.name.contains("agua", true)) CollisionKind.WATER.ordinal + 1 else CollisionKind.WALKABLE.ordinal + 1 }; v.toByte() })

    fun resize(m: TileMap, w0: Int, h0: Int): TileMap { val w = w0.coerceIn(1, TileMap.MAX); val h = h0.coerceIn(1, TileMap.MAX)
        fun <T> at(i: Int, d: T, f: (Int) -> T): T { val x = i % w; val y = i / w; return if (x < m.w && y < m.h) f(y * m.w + x) else d }
        return m.copy(w = w, h = h, layers = m.layers.map { l -> l.copy(cells = IntArray(w * h) { at(it, 0) { k -> l.cells[k] } }) }, collision = ByteArray(w * h) { at(it, 0.toByte()) { k -> m.collision[k] } }) }

    fun addLayer(m: TileMap) = m.copy(layers = m.layers + TileLayer(newId("t"), "Capa ${m.layers.size + 1}", IntArray(m.w * m.h)))
    fun deleteLayer(m: TileMap, i: Int) = if (m.layers.size < 2) m else m.copy(layers = m.layers.filterIndexed { k, _ -> k != i })
    fun moveLayer(m: TileMap, i: Int, d: Int): TileMap { val j = i + d; if (i !in m.layers.indices || j !in m.layers.indices) return m; val l = m.layers.toMutableList(); val t = l[i]; l[i] = l[j]; l[j] = t; return m.copy(layers = l) }
    fun addTile(m: TileMap, name: String, color: Int, tex: String?, height: Float): Pair<TileMap, Int> { val id = (m.tiles.maxOfOrNull { it.id } ?: 0) + 1; return m.copy(tiles = m.tiles + Tile(id, name, color, tex, height)) to id }
    fun deleteTile(m: TileMap, id: Int) = m.copy(tiles = m.tiles.filter { it.id != id }, layers = m.layers.map { l -> if (id in l.cells) l.copy(cells = IntArray(l.cells.size) { if (l.cells[it] == id) 0 else l.cells[it] }) else l })

    /** Corta una imagen en tiles únicos, los agrega al juego de tiles y arma con ellos una capa nueva. */
    fun importImage(p: Project, img: Image, name: String, px: Int, gen: Gen): Pair<Project, Int> {
        val s = px.coerceIn(4, 256); val cw = (img.w + s - 1) / s; val ch = (img.h + s - 1) / s
        require(cw <= TileMap.MAX && ch <= TileMap.MAX) { "La imagen tiene ${cw}×$ch tiles; el máximo es ${TileMap.MAX}×${TileMap.MAX}. Usá un tamaño de tile mayor" }
        val seen = HashMap<Int, MutableList<Pair<Image, Int>>>(); val tiles = ArrayList<Tile>(); val tex = ArrayList<TextureAsset>(); var next = (p.map2d.tiles.maxOfOrNull { it.id } ?: 0) + 1
        val cells = IntArray(cw * ch) { i ->
            val t = TexOps.crop(img, i % cw * s, i / cw * s, s, s)
            if (t.px.all { it.ca == 0 }) return@IntArray 0
            val l = seen.getOrPut(t.px.contentHashCode()) { ArrayList() }
            l.firstOrNull { it.first.px.contentEquals(t.px) }?.second ?: run {
                require(tiles.size < 1024) { "Se superan los 1024 tiles distintos. Usá un tamaño de tile mayor" }
                val id = next++; l.add(t to id); val a = TextureAsset(newId("tx"), "$name $id", t, gen); tex.add(a)
                var r = 0L; var g = 0L; var b = 0L; for (q in t.px) { r += q.cr; g += q.cg; b += q.cb }; val n = t.px.size
                tiles.add(Tile(id, "$name $id", rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt()), a.id)); id }
        }
        val m0 = p.map2d; val m = resize(m0, maxOf(m0.w, cw), maxOf(m0.h, ch))
        val lay = TileLayer(newId("t"), name, IntArray(m.w * m.h) { val x = it % m.w; val y = it / m.w; if (x < cw && y < ch) cells[y * cw + x] else 0 })
        return p.copy(textures = p.textures + tex, map2d = m.copy(tiles = m.tiles + tiles, layers = m.layers + lay)) to tiles.size
    }

    /** Imagen del mapa completo (para exportar o usar como textura). */
    fun render(p: Project, px: Int): Image {
        val m = p.map2d; val s = px.coerceIn(1, minOf(64, 4096 / maxOf(m.w, m.h))); val w = m.w * s; val out = IntArray(w * m.h * s)
        for (l in m.layers) if (l.visible) for (y in 0 until m.h) for (x in 0 until m.w) { val t = m.tile(l.cells[y * m.w + x]) ?: continue; val img = t.textureId?.let { p.textureMap[it]?.image }
            for (j in 0 until s) for (i in 0 until s) { val c = if (img != null) img[i * img.w / s, j * img.h / s] else t.color or (255 shl 24); if (c.ca >= 128) out[(y * s + j) * w + x * s + i] = c or (255 shl 24) } }
        return Image(w, m.h * s, out)
    }

    private const val CHUNK = 16
    const val CAT = "Mapa 2D"
    /** Convierte el mapa 2D en geometría: suelos y bloques unidos en rectángulos, por sectores de 16×16. */
    fun to3d(p0: Project, layer: String): Pair<Project, Set<String>> {
        val m = p0.map2d; val gen = ObjectOps.genOf(p0); var p = ObjectOps.delete(p0, p0.objects.filter { it.category == CAT }.map { it.id }.toSet())
        val floor = IntArray(m.w * m.h); val solid = IntArray(m.w * m.h)
        for (l in m.layers) if (l.visible) for (i in l.cells.indices) { val t = m.tile(l.cells[i]) ?: continue; if (t.height > 0) solid[i] = t.id else floor[i] = t.id }
        val mats = HashMap<Int, String>(); val ids = LinkedHashSet<String>()
        fun mat(t: Tile): String = mats.getOrPut(t.id) { val name = "Tile ${t.name}"; val want = Material("", name, t.textureId, if (t.textureId != null) -1 else t.color or (255 shl 24), 1f / m.cell, 1f / m.cell, gen = gen)
            p.materials.firstOrNull { it.copy(id = "") == want }?.id ?: want.copy(id = newId("mt")).let { p = p.copy(materials = p.materials + it); it.id } }
        val gid = newId("gr")
        for (cy in 0 until m.h step CHUNK) for (cx in 0 until m.w step CHUNK) {
            val w = minOf(CHUNK, m.w - cx); val h = minOf(CHUNK, m.h - cy)
            for (kind in 0..1) {
                val src = if (kind == 0) floor else solid; val b = MeshBuilder(); val used = LinkedHashMap<String, String>()
                // El origen del sector es su esquina, para que las UV coincidan entre sectores vecinos.
                for (r in CollisionOps.rects(w, h) { i -> val k = (cy + i / w) * m.w + cx + i % w; if (kind == 0 && solid[k] != 0) 0 else src[k] }) {
                    val t = m.tile(r.v)!!; val slot = "tile${t.id}"; used[slot] = mat(t); val x0 = r.x * m.cell; val z0 = r.y * m.cell; val x1 = x0 + r.w * m.cell; val z1 = z0 + r.h * m.cell
                    if (kind == 0) b.quad(slot, Vec3(x0, 0f, z1), Vec3(x1, 0f, z1), Vec3(x1, 0f, z0), Vec3(x0, 0f, z0), x1 - x0, z1 - z0) else b.box(slot, Vec3(x0, 0f, z0), Vec3(x1, t.height, z1), skip = "B")
                }
                if (b.vertexCount == 0) continue
                val (q, id) = ObjectOps.addMesh(p, MeshOps.compact(b.build()), "${if (kind == 0) "Suelo" else "Bloques"} ${cx / CHUNK},${cy / CHUNK}", Vec3((cx - m.w / 2f) * m.cell, 0f, (cy - m.h / 2f) * m.cell), layer, gen, used, CAT, if (kind == 0) Role.FLOOR else Role.WALL, group = gid)
                p = q; ids.add(id)
            }
        }
        if (ids.isNotEmpty()) p = p.copy(groups = p.groups + (gid to "Mapa 2D"))
        return p to ids
    }
}
