package com.mapcreator.render2d

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.LruCache
import android.view.MotionEvent
import android.view.View
import com.mapcreator.core.*
import kotlin.math.floor
import kotlin.math.hypot

enum class Tool2D(val label: String) { PAN("Mover vista"), PAINT("Pintar"), ERASE("Borrar"), RECT("Rectángulo"), FILL("Rellenar"), PICK("Tomar tile"), SELECT("Seleccionar"), PASTE("Pegar"), COLLISION("Colisión") }

interface Map2DHost {
    fun onStroke(x0: Int, y0: Int, x1: Int, y1: Int)
    fun onStrokeEnd()
    fun onRegion(x0: Int, y0: Int, x1: Int, y1: Int)
    fun onCell(x: Int, y: Int)
}

/** Editor 2D sobre Canvas: solo dibuja las celdas visibles y usa una miniatura por capa cuando se ven muy chicas. */
@SuppressLint("ViewConstructor")
class Map2DView(ctx: Context, private val host: Map2DHost) : View(ctx) {
    private var p: Project? = null; private var tool = Tool2D.PAINT; private var layer = 0; private var showGrid = true; private var showCol = false; private var sel: IntArray? = null; private var clip: Pair<Int, Int>? = null
    private val dp = resources.displayMetrics.density; private var cell = 24 * dp; private var ox = 0f; private var oy = 0f; private var fitted = false
    private val bmp = Paint().apply { isFilterBitmap = false }; private val fill = Paint(); private val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 1f }; private val thick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = 0xFFFFA63A.toInt() }; private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 11 * dp; textAlign = Paint.Align.CENTER }
    private val images = object : LruCache<Image, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(k: Image, v: Bitmap) = v.byteCount }
    private val minis = java.util.WeakHashMap<IntArray, Pair<List<Tile>, Bitmap>>(); private val src = Rect(); private val dst = RectF()

    fun update(np: Project, t: Tool2D, l: Int, grid: Boolean, collision: Boolean, selection: IntArray?, clipSize: Pair<Int, Int>?) { val resized = p?.map2d?.let { it.w != np.map2d.w || it.h != np.map2d.h } ?: true; p = np; tool = t; layer = l; showGrid = grid; showCol = collision; sel = selection; clip = clipSize; if (resized) fitted = false; invalidate() }
    fun fit() { val m = p?.map2d ?: return; if (width == 0) return; cell = minOf(width / (m.w + 1f), height / (m.h + 1f)).coerceIn(2f, 160 * dp); ox = (width - m.w * cell) / 2; oy = (height - m.h * cell) / 2; fitted = true; invalidate() }
    fun zoom(k: Float, cx: Float = width / 2f, cy: Float = height / 2f) { val n = (cell * k).coerceIn(2f, 160 * dp); ox = cx - (cx - ox) * n / cell; oy = cy - (cy - oy) * n / cell; cell = n; invalidate() }
    override fun onSizeChanged(w: Int, h: Int, a: Int, b: Int) { super.onSizeChanged(w, h, a, b); fitted = false }

    private fun img(i: Image): Bitmap = images.get(i) ?: i.toBitmap().also { images.put(i, it) }
    private fun mini(m: TileMap, l: TileLayer, pr: Project): Bitmap { minis[l.cells]?.let { if (it.first === m.tiles && it.second.width == m.w) return it.second }
        val avg = HashMap<Int, Int>(); val px = IntArray(m.w * m.h) { i -> val id = l.cells[i]; if (id == 0) 0 else avg.getOrPut(id) { val t = m.tile(id) ?: return@getOrPut 0; val im = t.textureId?.let { pr.textureMap[it]?.image }; if (im == null) t.color or (255 shl 24) else { var r = 0L; var g = 0L; var b = 0L; for (c in im.px) { r += c.cr; g += c.cg; b += c.cb }; val n = im.px.size; rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt()) } } }
        return Bitmap.createBitmap(px, m.w, m.h, Bitmap.Config.ARGB_8888).also { minis[l.cells] = m.tiles to it } }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF15181D.toInt()); val pr = p ?: return; if (!fitted) fit(); val m = pr.map2d
        val mw = m.w * cell; val mh = m.h * cell; fill.color = 0xFF20252D.toInt(); c.drawRect(ox, oy, ox + mw, oy + mh, fill)
        m.refTextureId?.let { pr.textureMap[it] }?.let { bmp.alpha = (m.refOpacity * 255).toInt().coerceIn(0, 255); dst.set(ox, oy, ox + mw, oy + mh); c.drawBitmap(img(it.image), null, dst, bmp) }
        val x0 = floor(-ox / cell).toInt().coerceIn(0, m.w); val x1 = (floor((width - ox) / cell).toInt() + 1).coerceIn(0, m.w); val y0 = floor(-oy / cell).toInt().coerceIn(0, m.h); val y1 = (floor((height - oy) / cell).toInt() + 1).coerceIn(0, m.h)
        for (l in m.layers) { if (!l.visible) continue; val al = (l.opacity * 255).toInt().coerceIn(0, 255); bmp.alpha = al
            if (cell < 14) { dst.set(ox, oy, ox + mw, oy + mh); c.drawBitmap(mini(m, l, pr), null, dst, bmp); continue }
            for (y in y0 until y1) for (x in x0 until x1) { val t = m.tile(l.cells[y * m.w + x]) ?: continue; val im = t.textureId?.let { pr.textureMap[it]?.image }; val px = ox + x * cell; val py = oy + y * cell
                if (im != null) { dst.set(px, py, px + cell, py + cell); c.drawBitmap(img(im), null, dst, bmp) } else { fill.color = (t.color and 0xFFFFFF) or (al shl 24); c.drawRect(px, py, px + cell, py + cell, fill) }
                if (t.height > 0 && cell > 20) { fill.color = 0x40FFFFFF; c.drawRect(px, py, px + cell, py + cell * .08f, fill); fill.color = 0x50000000; c.drawRect(px, py + cell * .92f, px + cell, py + cell, fill) } } }
        if (showCol) for (y in y0 until y1) for (x in x0 until x1) { val k = CollisionKind.entries.getOrNull(m.collision[y * m.w + x] - 1) ?: continue; fill.color = (k.color and 0xFFFFFF) or 0x70000000; c.drawRect(ox + x * cell, oy + y * cell, ox + (x + 1) * cell, oy + (y + 1) * cell, fill) }
        if (showGrid && cell > 6) { line.color = m.gridColor; for (x in x0..x1) c.drawLine(ox + x * cell, oy + y0 * cell, ox + x * cell, oy + y1 * cell, line); for (y in y0..y1) c.drawLine(ox + x0 * cell, oy + y * cell, ox + x1 * cell, oy + y * cell, line) }
        line.color = 0xFF8C95A3.toInt(); c.drawRect(ox, oy, ox + mw, oy + mh, line)
        // Los elementos de juego se ven también en planta (coordenadas del mundo centradas en el mapa).
        for (k in pr.markers) { val gx = ox + (k.pos.x / m.cell + m.w / 2f) * cell; val gy = oy + (k.pos.z / m.cell + m.h / 2f) * cell; if (gx < 0 || gy < 0 || gx > width || gy > height || k.type == MarkerType.ROUTE) continue; fill.color = k.type.color; c.drawCircle(gx, gy, 7 * dp, fill); if (cell > 16 * dp) c.drawText(k.name, gx, gy - 10 * dp, text) }
        sel?.let { s -> c.drawRect(ox + s[0] * cell, oy + s[1] * cell, ox + (s[2] + 1) * cell, oy + (s[3] + 1) * cell, thick) }
        if (dragging && (tool == Tool2D.RECT || tool == Tool2D.SELECT)) c.drawRect(ox + minOf(ax, bx) * cell, oy + minOf(ay, by) * cell, ox + (maxOf(ax, bx) + 1) * cell, oy + (maxOf(ay, by) + 1) * cell, thick)
        if (dragging && tool == Tool2D.PASTE) clip?.let { c.drawRect(ox + bx * cell, oy + by * cell, ox + (bx + it.first) * cell, oy + (by + it.second) * cell, thick) }
    }

    private var ax = 0; private var ay = 0; private var bx = 0; private var by = 0; private var dragging = false; private var multi = false; private var lx = 0f; private var ly = 0f; private var ld = 0f; private var strokeOpen = false; private var sx = 0f; private var sy = 0f; private var moved = false
    private fun cx(x: Float) = floor((x - ox) / cell).toInt()
    private fun cy(y: Float) = floor((y - oy) / cell).toInt()
    private fun brush() = tool == Tool2D.PAINT || tool == Tool2D.ERASE || tool == Tool2D.COLLISION

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); multi = false; dragging = true; moved = false; sx = e.x; sy = e.y; lx = e.x; ly = e.y; ax = cx(e.x); ay = cy(e.y); bx = ax; by = ay; strokeOpen = false; invalidate() }
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; dragging = false; if (strokeOpen) { strokeOpen = false; host.onStrokeEnd() }; two(e, true); invalidate() }
            MotionEvent.ACTION_MOVE -> if (multi) { if (e.pointerCount >= 2) two(e, false) } else if (dragging) {
                // El trazo empieza al superar un umbral, para que apoyar dos dedos no pinte por accidente.
                if (!moved && hypot(e.x - sx, e.y - sy) < 6 * dp) return true
                moved = true; val nx = cx(e.x); val ny = cy(e.y)
                if (tool == Tool2D.PAN) { ox += e.x - lx; oy += e.y - ly } else if (brush()) { if (!strokeOpen || nx != bx || ny != by) { strokeOpen = true; host.onStroke(bx, by, nx, ny) } }
                bx = nx; by = ny; lx = e.x; ly = e.y; invalidate() }
            MotionEvent.ACTION_UP -> { if (dragging && !multi) { performClick(); when { brush() -> { if (!strokeOpen) host.onStroke(bx, by, bx, by); host.onStrokeEnd() } tool == Tool2D.RECT || tool == Tool2D.SELECT -> host.onRegion(ax, ay, bx, by); tool != Tool2D.PAN -> host.onCell(bx, by) } }; dragging = false; multi = false; invalidate() }
            MotionEvent.ACTION_CANCEL -> { if (strokeOpen) host.onStrokeEnd(); dragging = false; multi = false; invalidate() }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    private fun two(e: MotionEvent, init: Boolean) { val d = maxOf(1f, hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))); val x = (e.getX(0) + e.getX(1)) / 2; val y = (e.getY(0) + e.getY(1)) / 2; if (!init) { ox += x - lx; oy += y - ly; zoom(d / ld, x, y) }; ld = d; lx = x; ly = y }
}
