package com.mapcreator.render2d

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.mapcreator.core.Image
import kotlin.math.floor
import kotlin.math.hypot

/** Lienzo de píxeles para el editor de texturas: un dedo dibuja, dos dedos acercan y desplazan. */
@SuppressLint("ViewConstructor")
class PaintView(ctx: Context, private val onStroke: (Int, Int, Int, Int) -> Unit, private val onEnd: () -> Unit) : View(ctx) {
    private var img: Image? = null; private var bmp: Bitmap? = null; private var tiled = false; private val dp = resources.displayMetrics.density
    private var z = 1f; private var ox = 0f; private var oy = 0f; private var fitted = false
    private val paint = Paint().apply { isFilterBitmap = false }; private val fill = Paint(); private val line = Paint().apply { color = 0x30FFFFFF; strokeWidth = 1f }; private val dst = RectF()
    fun update(i: Image, showTiled: Boolean) { if (i !== img) { if (img?.w != i.w || img?.h != i.h) fitted = false; img = i; bmp = i.toBitmap() }; if (tiled != showTiled) { tiled = showTiled; fitted = false }; invalidate() }
    fun zoom(k: Float) = zoomAt(k, width / 2f, height / 2f)
    private fun zoomAt(k: Float, cx: Float, cy: Float) { val n = (z * k).coerceIn(.2f, 80 * dp); ox = cx - (cx - ox) * n / z; oy = cy - (cy - oy) * n / z; z = n; invalidate() }
    fun fit() { val i = img ?: return; if (width == 0) return; val n = if (tiled) 3 else 1; z = minOf(width * .94f / (i.w * n), height * .94f / (i.h * n)); ox = (width - i.w * z) / 2; oy = (height - i.h * z) / 2; fitted = true; invalidate() }
    override fun onSizeChanged(w: Int, h: Int, a: Int, b: Int) { super.onSizeChanged(w, h, a, b); fitted = false }
    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF15181D.toInt()); val i = img ?: return; val b = bmp ?: return; if (!fitted) fit(); val w = i.w * z; val h = i.h * z; val s = 10 * dp
        c.save(); c.clipRect(ox, oy, ox + w, oy + h); fill.color = 0xFF3A404A.toInt(); c.drawRect(ox, oy, ox + w, oy + h, fill); fill.color = 0xFF2B3038.toInt()
        var y = maxOf(0f, floor(-oy / s) * s); var r = (y / s).toInt(); while (y < h && oy + y < height) { var x = if (r % 2 == 0) 0f else s; while (x < w) { if (ox + x < width && ox + x + s > 0) c.drawRect(ox + x, oy + y, ox + x + s, oy + y + s, fill); x += 2 * s }; y += s; r++ }
        c.restore()
        val n = if (tiled) 1 else 0; for (dy in -n..n) for (dx in -n..n) { paint.alpha = if (dx == 0 && dy == 0) 255 else 170; dst.set(ox + dx * w, oy + dy * h, ox + (dx + 1) * w, oy + (dy + 1) * h); c.drawBitmap(b, null, dst, paint) }
        if (z > 7 * dp) { for (x in 0..i.w) c.drawLine(ox + x * z, oy, ox + x * z, oy + h, line); for (q in 0..i.h) c.drawLine(ox, oy + q * z, ox + w, oy + q * z, line) }
    }
    private var bx = 0; private var by = 0; private var lx = 0f; private var ly = 0f; private var ld = 1f; private var multi = false; private var open = false; private var sx = 0f; private var sy = 0f
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        fun px(v: Float) = floor((v - ox) / z).toInt()
        fun py(v: Float) = floor((v - oy) / z).toInt()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); multi = false; open = false; sx = e.x; sy = e.y; bx = px(e.x); by = py(e.y) }
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; if (open) { open = false; onEnd() }; two(e, true) }
            MotionEvent.ACTION_MOVE -> if (multi) { if (e.pointerCount >= 2) two(e, false) } else { if (!open && hypot(e.x - sx, e.y - sy) < 5 * dp) return true; val x = px(e.x); val y = py(e.y); if (!open || x != bx || y != by) { open = true; onStroke(bx, by, x, y) }; bx = x; by = y }
            MotionEvent.ACTION_UP -> { if (!multi) { performClick(); if (!open) onStroke(bx, by, bx, by); onEnd() }; open = false }
            MotionEvent.ACTION_CANCEL -> { if (open) onEnd(); open = false }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    private fun two(e: MotionEvent, init: Boolean) { val d = maxOf(1f, hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))); val x = (e.getX(0) + e.getX(1)) / 2; val y = (e.getY(0) + e.getY(1)) / 2; if (!init) { ox += x - lx; oy += y - ly; zoomAt(d / ld, x, y) }; ld = d; lx = x; ly = y }
}
