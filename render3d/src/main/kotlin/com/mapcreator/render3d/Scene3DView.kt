package com.mapcreator.render3d

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.GestureDetector
import android.view.MotionEvent
import com.mapcreator.core.*
import com.mapcreator.map.PlaySession
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/** Lo que el visor pide a quien edita. Todas las llamadas llegan en el hilo de interfaz. */
interface Scene3DHost {
    fun onTap(ray: Ray, view: Scene3DView)
    fun onLongPress(ray: Ray, x: Float, y: Float)
    fun onDragMove(delta: Vec3)
    /** Corrige el desplazamiento total del gesto (imanes). raw = sin ajustar; stepped = ajustado a pasos. */
    fun adjustMove(raw: Vec3, stepped: Vec3, axis: Int): Vec3
    /** Colocación de piezas: empieza al tocar o arrastrar con una pieza elegida. */
    fun onPlaceStart(ray: Ray)
    fun onPlaceDrag(ray: Ray)
    fun onPlaceEnd()
    fun onPlaceCancel()
    fun onDragRotate(axis: Int, degrees: Float)
    fun onDragScale(factor: Vec3)
    fun onSculpt(ray: Ray)
    fun onDragEnd()
    fun onGlError(msg: String)
    /** true si el rayo toca algo seleccionado: permite arrastrarlo directamente. */
    fun hitsSelection(ray: Ray): Boolean
    /** Cada cuadro de «Probar mapa». stick = centro del control y posición del dedo en píxeles, o null si no se toca. */
    fun onPlayFrame(stick: FloatArray?)
}

/**
 * Visor 3D táctil: un dedo selecciona, arrastra lo seleccionado o gira la cámara; dos dedos acercan, desplazan y rotan.
 * Solo dibuja cuando algo cambia, para ahorrar batería.
 */
@SuppressLint("ViewConstructor")
class Scene3DView(ctx: Context, private val host: Scene3DHost) : GLSurfaceView(ctx) {
    val camera = Camera()
    var preset = ViewPreset.PERSPECTIVE; private set
    var project: Project? = null; private set
    private var selection: Set<String> = emptySet(); private var pivot: Vec3? = null
    var tool = Tool3D.SELECT; private set
    var axis = -1; private set
    private var showGrid = true; private var showCol = true; private var showMk = true; private var wire = false; private var retro = true; private var faces: Pair<String, Set<Int>>? = null
    private var placing = false; private var guides: List<Pair<Vec3, Vec3>> = emptyList()
    private var snap = 0f; private var snapDeg = 0f
    private val renderer = SceneRenderer({ post { requestRender() } }, { m -> post { host.onGlError(m) } })
    private val dp = resources.displayMetrics.density

    init {
        setEGLContextClientVersion(3); setEGLConfigChooser(ConfigChooser()); preserveEGLContextOnPause = true
        setRenderer(renderer); renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun update(p: Project, sel: Set<String>, piv: Vec3?, t: Tool3D, ax: Int, snapMove: Float, snapRot: Float, grid: Boolean, collisions: Boolean, markers: Boolean, wireframe: Boolean, retroFx: Boolean, selFaces: Pair<String, Set<Int>>?, placePiece: Boolean, magnetGuides: List<Pair<Vec3, Vec3>>) {
        placing = placePiece; guides = magnetGuides
        project = p; selection = sel; pivot = piv; tool = t; axis = ax; snap = snapMove; snapDeg = snapRot; showGrid = grid; showCol = collisions; showMk = markers; wire = wireframe; retro = retroFx; faces = selFaces; refresh()
    }

    fun setPreset(v: ViewPreset) { preset = v; camera.preset(v); refresh() }
    private var pendingFrame: Aabb? = null
    /** Si el visor todavía no tiene tamaño, encuadra apenas lo tenga. */
    fun frame(b: Aabb?) { if (b != null) { if (width == 0) pendingFrame = b; camera.frame(b, aspect()); refresh() } }
    fun change(f: Camera.() -> Unit) { camera.f(); refresh() }
    private fun aspect() = if (height > 0) width.toFloat() / height else 1f

    fun refresh() {
        if (width == 0) return; val c = camera
        play?.let { s -> renderer.frame = Frame(s.visual ?: s.project, emptySet(), c.viewProj(aspect()), c.eye(), c.right(), c.up(), c.target, c.dist, false, ViewPreset.PERSPECTIVE, Tool3D.SELECT, -1, null, false, false, false, false, null, retro); requestRender(); return }
        val p = project ?: return
        renderer.frame = Frame(p, selection, c.viewProj(aspect()), c.eye(), c.right(), c.up(), c.target, c.dist, c.ortho, preset, tool, axis, pivot, showGrid, showCol, showMk, wire, faces, retro, guides)
        requestRender()
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); pendingFrame?.let { camera.frame(it, aspect()) }; pendingFrame = null; refresh() }

    // ---------------- Probar mapa ----------------

    private var play: PlaySession? = null; private var before: FloatArray? = null; private var beforeTarget = Vec3.ZERO; private var beforeOrtho = false
    private var moveId = -1; private var lookId = -1; private var sx = 0f; private var sy = 0f; private var mx = 0f; private var my = 0f; private var jump = false; private var last = 0L
    /** Radio del control de movimiento y lugar del botón de salto, en píxeles. */
    val stickRadius get() = 52 * dp
    fun jumpCenter() = floatArrayOf(width - 62 * dp, height - 78 * dp)
    private val loop = object : Runnable { override fun run() { val s = play ?: return; val now = System.nanoTime(); val dt = if (last == 0L) 0f else (now - last) / 1e9f; last = now
        s.step(dt, if (moveId < 0) 0f else ((mx - sx) / stickRadius).coerceIn(-1f, 1f), if (moveId < 0) 0f else ((sy - my) / stickRadius).coerceIn(-1f, 1f), jump); jump = false; follow(s); refresh()
        host.onPlayFrame(if (moveId < 0) null else floatArrayOf(sx, sy, mx, my)); postOnAnimation(this) } }
    private fun follow(s: PlaySession) { camera.ortho = false; camera.fov = 68f; camera.dist = .5f; camera.yaw = s.yaw + 180f; camera.pitch = -s.pitch; camera.target = s.eye + camera.forward() * .5f }
    /** Empieza la prueba en primera persona, o la termina con null y deja la cámara como estaba. */
    fun setPlay(s: PlaySession?) { if (s === play) return; removeCallbacks(loop); moveId = -1; lookId = -1; jump = false; last = 0L; mode = Mode.NONE; val c = camera
        if (s != null && play == null) { before = floatArrayOf(c.yaw, c.pitch, c.dist, c.fov); beforeTarget = c.target; beforeOrtho = c.ortho }
        play = s; if (s != null) { follow(s); postOnAnimation(loop) } else before?.let { c.yaw = it[0]; c.pitch = it[1]; c.dist = it[2]; c.fov = it[3]; c.target = beforeTarget; c.ortho = beforeOrtho; before = null }
        refresh() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (play != null) { last = 0L; removeCallbacks(loop); postOnAnimation(loop) } }
    override fun onDetachedFromWindow() { removeCallbacks(loop); super.onDetachedFromWindow() }

    /** Mitad izquierda: caminar. Derecha: mirar. Abajo a la derecha: saltar. Se pueden usar a la vez. */
    private fun playTouch(e: MotionEvent, s: PlaySession) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { val i = e.actionIndex; val x = e.getX(i); val y = e.getY(i); val j = jumpCenter(); parent?.requestDisallowInterceptTouchEvent(true)
                if (hypot(x - j[0], y - j[1]) < 44 * dp) { jump = true; if (lookId < 0) { lookId = e.getPointerId(i); lx = x; ly = y } } else if (x < width * .45f && moveId < 0) { moveId = e.getPointerId(i); sx = x; sy = y; mx = x; my = y } else if (lookId < 0) { lookId = e.getPointerId(i); lx = x; ly = y } }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) { val x = e.getX(i); val y = e.getY(i); when (e.getPointerId(i)) { moveId -> { mx = x; my = y } lookId -> { s.look((x - lx) / dp * .32f, (y - ly) / dp * .32f); lx = x; ly = y } } }
            MotionEvent.ACTION_POINTER_UP -> { val id = e.getPointerId(e.actionIndex); if (id == moveId) moveId = -1; if (id == lookId) lookId = -1 }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { moveId = -1; lookId = -1 }
        }
    }

    fun ray(x: Float, y: Float) = camera.ray(x / width * 2 - 1, 1 - y / height * 2, aspect())
    /** Posición en pantalla de un punto del mundo, o null si está detrás de la cámara. */
    fun project(p: Vec3): FloatArray? { val vp = camera.viewProj(aspect()); val w = Mat4.w(vp, p); if (w <= 0.001f) return null; val c = Mat4.point(vp, p); return floatArrayOf((c.x / w * .5f + .5f) * width, (.5f - c.y / w * .5f) * height) }

    private enum class Mode { NONE, PENDING, ORBIT, MOVE, ROTATE, SCALE, SCULPT, PLACE, TWO }
    private var mode = Mode.NONE; private var x0 = 0f; private var y0 = 0f; private var lx = 0f; private var ly = 0f; private var dragAxis = -1; private var applied = Vec3.ZERO; private var start: Vec3? = null; private var planeN = Vec3(0f, 1f, 0f); private var angle = 0f; private var scaleDone = Vec3.ONE; private var origin = Vec3.ZERO
    private var td = 0f; private var ta = 0f; private var longPressed = false
    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onLongPress(e: MotionEvent) { if (mode == Mode.PENDING && tool != Tool3D.SCULPT && !placing) { longPressed = true; host.onLongPress(ray(e.x, e.y), e.x, e.y) } }
    })

    private fun seg(px: Float, py: Float, a: FloatArray, b: FloatArray): Float { val dx = b[0] - a[0]; val dy = b[1] - a[1]; val l = dx * dx + dy * dy; val t = if (l < 1e-3f) 0f else (((px - a[0]) * dx + (py - a[1]) * dy) / l).coerceIn(0f, 1f); return hypot(px - a[0] - dx * t, py - a[1] - dy * t) }
    /** Eje del manipulador que está bajo el dedo, o -1. */
    private fun gizmoAxis(x: Float, y: Float): Int {
        val o = pivot ?: return -1; val len = camera.dist * SceneRenderer.GIZMO; var best = -1; var bd = 22 * dp; val so = project(o) ?: return -1
        for (a in 0..2) { var d = Float.MAX_VALUE
            if (tool == Tool3D.ROTATE) { val u = Vec3.ZERO.with((a + 1) % 3, len); val v = Vec3.ZERO.with((a + 2) % 3, len); var q = project(o + u); for (i in 1..24) { val t = i * Math.PI / 12; val n = project(o + u * Math.cos(t).toFloat() + v * Math.sin(t).toFloat()); if (q != null && n != null) d = minOf(d, seg(x, y, q, n)); q = n } }
            else { val e = project(o + Vec3.ZERO.with(a, len)) ?: continue; if (hypot(e[0] - so[0], e[1] - so[1]) < 12 * dp) continue; if (hypot(x - so[0], y - so[1]) < 14 * dp) continue; d = seg(x, y, so, e) }
            if (d < bd) { bd = d; best = a } }
        return best
    }
    private fun axisPoint(r: Ray, o: Vec3, a: Int): Vec3? { val u = Vec3.ZERO.with(a, 1f); val w = o - r.o; val b = u.dot(r.d); val den = 1 - b * b; if (den < 1e-4f) return null; val t = (b * w.dot(r.d) - w.dot(u)) / den; return o + u * t }

    private fun beginDrag(x: Float, y: Float): Mode {
        if (placing) { host.onPlaceStart(ray(x, y)); return Mode.PLACE }
        if (tool == Tool3D.SCULPT) return if (host.hitsSelection(ray(x, y))) Mode.SCULPT else Mode.ORBIT
        val o = pivot; if (o == null || tool == Tool3D.SELECT || tool == Tool3D.FACE) return Mode.ORBIT
        val g = gizmoAxis(x, y); val c = project(o); val onCenter = c != null && hypot(c[0] - x, c[1] - y) < 26 * dp
        if (g < 0 && !onCenter && (tool == Tool3D.VERTEX || !host.hitsSelection(ray(x, y)))) return Mode.ORBIT
        dragAxis = if (g >= 0) g else axis; origin = o; applied = Vec3.ZERO; angle = 0f; scaleDone = Vec3.ONE
        return when (tool) {
            Tool3D.ROTATE -> Mode.ROTATE; Tool3D.SCALE -> Mode.SCALE
            else -> { val f = camera.forward(); planeN = if (abs(f.y) > .22f) Vec3(0f, 1f, 0f) else f; start = movePoint(x, y); if (start == null) Mode.ORBIT else Mode.MOVE }
        }
    }
    private fun movePoint(x: Float, y: Float) = ray(x, y).let { r -> if (dragAxis >= 0) axisPoint(r, origin, dragAxis) else Picking.plane(r, origin, planeN) }
    private fun q(v: Float, s: Float) = if (s > 0) Math.round(v / s) * s else v

    private fun drag(x: Float, y: Float) {
        when (mode) {
            Mode.ORBIT -> { val dx = (x - lx) / dp; val dy = (y - ly) / dp; if (camera.ortho) camera.pan((x - lx) / height, (y - ly) / height) else camera.orbit(dx * .35f, dy * .35f); refresh() }
            Mode.MOVE -> { val s = start; val n = movePoint(x, y); if (s != null && n != null) { var t = n - s; if (t.length() > 2000f) return; t = host.adjustMove(t, Vec3(q(t.x, snap), q(t.y, snap), q(t.z, snap)), dragAxis); val d = t - applied; if (d != Vec3.ZERO) { applied = t; host.onDragMove(d) } } }
            Mode.ROTATE -> { val a = if (dragAxis < 0) 1 else dragAxis; val c = project(origin); val raw: Float
                // Si el eje mira a la cámara, el objeto sigue al dedo alrededor del centro; si no, se usa el desplazamiento horizontal.
                val facing = Vec3.ZERO.with(a, 1f).dot(camera.forward())
                raw = if (c != null && abs(facing) > .45f) { var d = Math.toDegrees((atan2(y - c[1], x - c[0]) - atan2(y0 - c[1], x0 - c[0])).toDouble()).toFloat(); if (d > 180) d -= 360; if (d < -180) d += 360; if (facing > 0) d else -d } else (if (a == 1) x - x0 else y - y0) / dp * .6f
                val t = q(raw, snapDeg); var d = t - angle; if (d > 180) d -= 360; if (d < -180) d += 360; if (d != 0f) { angle = t; host.onDragRotate(a, d) } }
            Mode.SCALE -> { val k = q(exp(((x - x0) - (y - y0)) / dp / 160f), if (snap > 0) .1f else 0f).coerceIn(.05f, 50f); val t = if (dragAxis < 0) Vec3(k, k, k) else Vec3.ONE.with(dragAxis, k); val f = Vec3(t.x / scaleDone.x, t.y / scaleDone.y, t.z / scaleDone.z); if (f != Vec3.ONE) { scaleDone = t; host.onDragScale(f) } }
            Mode.SCULPT -> host.onSculpt(ray(x, y))
            Mode.PLACE -> host.onPlaceDrag(ray(x, y))
            else -> {}
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        play?.let { playTouch(e, it); return true }
        gestures.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { mode = Mode.PENDING; longPressed = false; x0 = e.x; y0 = e.y; lx = x0; ly = y0; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_POINTER_DOWN -> { if (mode == Mode.PLACE) host.onPlaceCancel() else if (mode in EDIT) host.onDragEnd(); mode = Mode.TWO; two(e, true) }
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.TWO && e.pointerCount >= 2) two(e, false)
                else if (!longPressed) { if (mode == Mode.PENDING && hypot(e.x - x0, e.y - y0) > 9 * dp) { mode = beginDrag(x0, y0); lx = e.x; ly = e.y }; if (mode != Mode.PENDING && mode != Mode.NONE && mode != Mode.TWO) { drag(e.x, e.y); lx = e.x; ly = e.y } }
            }
            MotionEvent.ACTION_POINTER_UP -> { mode = Mode.TWO; if (e.pointerCount <= 2) mode = Mode.NONE }
            MotionEvent.ACTION_UP -> { if (mode == Mode.PENDING && !longPressed) { performClick(); if (placing) { host.onPlaceStart(ray(e.x, e.y)); host.onPlaceEnd() } else host.onTap(ray(e.x, e.y), this) } else if (mode == Mode.PLACE) host.onPlaceEnd() else if (mode in EDIT) host.onDragEnd(); mode = Mode.NONE }
            MotionEvent.ACTION_CANCEL -> { if (mode == Mode.PLACE) host.onPlaceCancel() else if (mode in EDIT) host.onDragEnd(); mode = Mode.NONE }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    private fun two(e: MotionEvent, init: Boolean) {
        val dx = e.getX(1) - e.getX(0); val dy = e.getY(1) - e.getY(0); val d = maxOf(1f, hypot(dx, dy)); val a = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat(); val cx = (e.getX(0) + e.getX(1)) / 2; val cy = (e.getY(0) + e.getY(1)) / 2
        if (!init) { camera.zoom(d / td); camera.pan((cx - lx) / height, (cy - ly) / height); if (!camera.ortho) { var r = a - ta; if (r > 180) r -= 360; if (r < -180) r += 360; camera.yaw += r }; refresh() }
        td = d; ta = a; lx = cx; ly = cy
    }
    private companion object { val EDIT = setOf(Mode.MOVE, Mode.ROTATE, Mode.SCALE, Mode.SCULPT) }
}

/** Prefiere 24 bits de profundidad y acepta 16, con o sin canal alfa: no todos los teléfonos ofrecen la misma combinación. */
private class ConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        for (depth in intArrayOf(24, 16)) {
            val spec = intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, depth, EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT, 0x3040 /* EGL_RENDERABLE_TYPE */, 0x40 /* OpenGL ES 3 */, EGL10.EGL_NONE)
            val list = arrayOfNulls<EGLConfig>(64); val n = IntArray(1)
            if (!egl.eglChooseConfig(display, spec, list, list.size, n)) continue
            fun get(c: EGLConfig, a: Int): Int { val v = IntArray(1); return if (egl.eglGetConfigAttrib(display, c, a, v)) v[0] else 0 }
            // Sin multimuestreo (el volcado de baja resolución lo exige) y con 8 bits por color.
            val ok = list.take(n[0]).filterNotNull().filter { get(it, EGL10.EGL_RED_SIZE) == 8 && get(it, EGL10.EGL_SAMPLE_BUFFERS) == 0 }
            ok.minByOrNull { get(it, EGL10.EGL_ALPHA_SIZE) }?.let { return it }
        }
        throw IllegalArgumentException("El dispositivo no ofrece OpenGL ES 3.0")
    }
}
