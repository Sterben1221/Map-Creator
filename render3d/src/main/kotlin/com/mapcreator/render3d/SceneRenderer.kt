package com.mapcreator.render3d

import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.graphics.Bitmap
import com.mapcreator.core.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.IdentityHashMap
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class Tool3D(val label: String) { SELECT("Seleccionar"), MOVE("Mover"), ROTATE("Rotar"), SCALE("Escalar"), VERTEX("Vértices"), FACE("Caras"), SCULPT("Esculpir") }

/** Todo lo necesario para dibujar un cuadro. Inmutable: se arma en el hilo de interfaz y se lee en el de OpenGL. */
class Frame(
    val project: Project, val selection: Set<String>, val viewProj: FloatArray, val eye: Vec3, val right: Vec3, val up: Vec3, val target: Vec3, val dist: Float, val ortho: Boolean, val preset: ViewPreset,
    val tool: Tool3D, val axis: Int, val pivot: Vec3?, val showGrid: Boolean, val showCollisions: Boolean, val showMarkers: Boolean, val wireframe: Boolean, val faces: Pair<String, Set<Int>>?, val retro: Boolean, /** Líneas donde actuó el imán. */ val guides: List<Pair<Vec3, Vec3>> = emptyList())

class SceneRenderer(private val onNeedFrame: () -> Unit, private val onError: (String) -> Unit) : GLSurfaceView.Renderer {
    @Volatile var frame: Frame? = null

    private class GpuMesh(val vao: Int, val vbo: Int, val ibo: Int, val offsets: IntArray, val counts: IntArray, val lineIbo: Int, val lineCount: Int) { var used = 0L }
    private class GpuTex(val id: Int) { var used = 0L }
    private val meshes = IdentityHashMap<Mesh, GpuMesh>(); private val texs = IdentityHashMap<Image, GpuTex>()
    private var tick = 0L; private var w = 1; private var h = 1
    private var prog = 0; private var lineProg = 0; private var lineVao = 0; private var lineVbo = 0
    private val loc = HashMap<String, Int>(); private var lineMvp = 0
    private var fbo = 0; private var fboCol = 0; private var fboDep = 0; private var fw = 0; private var fh = 0
    private var uploadBudget = 0; private var pending = false; private var failed = false

    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) {
        // El contexto es nuevo: los identificadores anteriores ya no existen.
        meshes.clear(); texs.clear(); loc.clear(); fbo = 0; fw = 0; fh = 0; failed = false
        try {
            prog = link(Shaders.MESH_VS, Shaders.MESH_FS); lineProg = link(Shaders.LINE_VS, Shaders.LINE_FS)
        } catch (e: IllegalStateException) { failed = true; onError("Este dispositivo no pudo iniciar el visor 3D: ${e.message}"); return }
        for (n in listOf("uMvp", "uModel", "uNrm", "uUvA", "uUvB", "uSnap", "uAffine", "uTex", "uHasTex", "uColor", "uShading", "uAlpha", "uSunDir", "uSunCol", "uAmbient", "uEye", "uFog", "uFogRange", "uLightPos", "uLightCol", "uTint", "uDither")) loc[n] = glGetUniformLocation(prog, n)
        lineMvp = glGetUniformLocation(lineProg, "uMvp")
        val a = IntArray(1); glGenVertexArrays(1, a, 0); lineVao = a[0]; glGenBuffers(1, a, 0); lineVbo = a[0]
        glBindVertexArray(lineVao); glBindBuffer(GL_ARRAY_BUFFER, lineVbo); glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 28, 0); glEnableVertexAttribArray(1); glVertexAttribPointer(1, 4, GL_FLOAT, false, 28, 12); glBindVertexArray(0)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = max(1, width); h = max(1, height) }

    private fun link(vs: String, fs: String): Int {
        fun sh(t: Int, s: String): Int { val i = glCreateShader(t); glShaderSource(i, s); glCompileShader(i); val ok = IntArray(1); glGetShaderiv(i, GL_COMPILE_STATUS, ok, 0); if (ok[0] == 0) throw IllegalStateException(glGetShaderInfoLog(i)); return i }
        val p = glCreateProgram(); glAttachShader(p, sh(GL_VERTEX_SHADER, vs)); glAttachShader(p, sh(GL_FRAGMENT_SHADER, fs)); glLinkProgram(p)
        val ok = IntArray(1); glGetProgramiv(p, GL_LINK_STATUS, ok, 0); if (ok[0] == 0) throw IllegalStateException(glGetProgramInfoLog(p)); return p
    }

    private fun upload(m: Mesh): GpuMesh? {
        meshes[m]?.let { return it }
        // Carga progresiva: se reparte la subida entre cuadros para no congelar la pantalla.
        if (uploadBudget <= 0) { pending = true; return null }
        val n = m.vertexCount; uploadBudget -= n * 36
        val b = ByteBuffer.allocateDirect(n * 36).order(ByteOrder.nativeOrder())
        for (i in 0 until n) { b.putFloat(m.pos[i * 3]).putFloat(m.pos[i * 3 + 1]).putFloat(m.pos[i * 3 + 2]).putFloat(m.nrm[i * 3]).putFloat(m.nrm[i * 3 + 1]).putFloat(m.nrm[i * 3 + 2]).putFloat(m.uv[i * 2]).putFloat(m.uv[i * 2 + 1]); val c = m.col?.get(i) ?: -1; b.put(c.cr.toByte()).put(c.cg.toByte()).put(c.cb.toByte()).put(c.ca.toByte()) }
        b.position(0)
        val t = MeshOps.flat(m); val ib = ByteBuffer.allocateDirect(max(4, t.size * 4)).order(ByteOrder.nativeOrder()); ib.asIntBuffer().put(t); ib.position(0)
        val ids = IntArray(3); glGenBuffers(3, ids, 0); val va = IntArray(1); glGenVertexArrays(1, va, 0)
        glBindVertexArray(va[0]); glBindBuffer(GL_ARRAY_BUFFER, ids[0]); glBufferData(GL_ARRAY_BUFFER, n * 36, b, GL_STATIC_DRAW)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 36, 0); glEnableVertexAttribArray(1); glVertexAttribPointer(1, 3, GL_FLOAT, false, 36, 12)
        glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, 36, 24); glEnableVertexAttribArray(3); glVertexAttribPointer(3, 4, GL_UNSIGNED_BYTE, true, 36, 32)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ids[1]); glBufferData(GL_ELEMENT_ARRAY_BUFFER, t.size * 4, ib, GL_STATIC_DRAW)
        glBindVertexArray(0)
        val lb = ByteBuffer.allocateDirect(max(4, t.size * 8)).order(ByteOrder.nativeOrder()); val li = lb.asIntBuffer(); for (k in t.indices step 3) { li.put(t[k]).put(t[k + 1]).put(t[k + 1]).put(t[k + 2]).put(t[k + 2]).put(t[k]) }
        lb.position(0); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ids[2]); glBufferData(GL_ELEMENT_ARRAY_BUFFER, t.size * 8, lb, GL_STATIC_DRAW); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0)
        val off = IntArray(m.parts.size); val cnt = IntArray(m.parts.size); var o = 0; m.parts.forEachIndexed { i, p -> off[i] = o * 4; cnt[i] = p.idx.size; o += p.idx.size }
        return GpuMesh(va[0], ids[0], ids[1], off, cnt, ids[2], t.size * 2).also { meshes[m] = it }
    }

    private fun texture(t: TextureAsset): GpuTex? {
        val i = t.image; texs[i]?.let { return it }
        if (uploadBudget <= 0) { pending = true; return null }
        uploadBudget -= i.w * i.h * 4
        val a = IntArray(1); glGenTextures(1, a, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, a[0])
        val b = Bitmap.createBitmap(i.w, i.h, Bitmap.Config.ARGB_8888); b.isPremultiplied = false; b.setPixels(i.px, 0, i.w, 0, 0, i.w, i.h)
        // Se sube como RGBA directo para que las zonas transparentes no se multipliquen por el alfa.
        val buf = ByteBuffer.allocateDirect(i.w * i.h * 4).order(ByteOrder.nativeOrder()); b.copyPixelsToBuffer(buf); buf.position(0); b.recycle()
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, i.w, i.h, 0, GL_RGBA, GL_UNSIGNED_BYTE, buf)
        if (t.gen == Gen.PS1) { glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST) }
        else { glGenerateMipmap(GL_TEXTURE_2D); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR) }
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        return GpuTex(a[0]).also { texs[i] = it }
    }

    /** Libera lo que lleva mucho sin dibujarse; así la memoria de video depende de lo visible y no del proyecto entero. */
    private fun collect() {
        if (tick % 60 != 0L) return
        val mi = meshes.entries.iterator(); while (mi.hasNext()) { val g = mi.next().value; if (tick - g.used > 240) { glDeleteBuffers(3, intArrayOf(g.vbo, g.ibo, g.lineIbo), 0); glDeleteVertexArrays(1, intArrayOf(g.vao), 0); mi.remove() } }
        val ti = texs.entries.iterator(); while (ti.hasNext()) { val g = ti.next().value; if (tick - g.used > 240) { glDeleteTextures(1, intArrayOf(g.id), 0); ti.remove() } }
    }

    private fun lowTarget(): Boolean {
        val nh = 240; val nw = max(16, nh * w / h)
        if (fbo != 0 && fw == nw && fh == nh) return true
        val a = IntArray(1)
        if (fbo != 0) { a[0] = fbo; glDeleteFramebuffers(1, a, 0); glDeleteRenderbuffers(2, intArrayOf(fboCol, fboDep), 0) }
        glGenFramebuffers(1, a, 0); fbo = a[0]; val r = IntArray(2); glGenRenderbuffers(2, r, 0); fboCol = r[0]; fboDep = r[1]
        glBindRenderbuffer(GL_RENDERBUFFER, fboCol); glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, nw, nh); glBindRenderbuffer(GL_RENDERBUFFER, fboDep); glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, nw, nh)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo); glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, fboCol); glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, fboDep)
        val ok = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE; glBindFramebuffer(GL_FRAMEBUFFER, 0); fw = nw; fh = nh; return ok
    }

    private fun u3(n: String, c: Int) = glUniform3f(loc[n]!!, c.cr / 255f, c.cg / 255f, c.cb / 255f)

    private fun culled(vp: FloatArray, b: Aabb): Boolean {
        val out = IntArray(5)
        for (i in 0..7) { val p = Vec3(if (i and 1 == 0) b.min.x else b.max.x, if (i and 2 == 0) b.min.y else b.max.y, if (i and 4 == 0) b.min.z else b.max.z); val c = Mat4.point(vp, p); val cw = Mat4.w(vp, p)
            if (c.x < -cw) out[0]++; if (c.x > cw) out[1]++; if (c.y < -cw) out[2]++; if (c.y > cw) out[3]++; if (c.z < -cw) out[4]++ }
        return out.any { it == 8 }
    }

    override fun onDrawFrame(gl: GL10?) {
        val f = frame; if (failed || f == null) { glClearColor(.1f, .11f, .13f, 1f); glClear(GL_COLOR_BUFFER_BIT); return }
        try { draw(f) } catch (e: OutOfMemoryError) { meshes.values.forEach { it.used = 0 }; texs.values.forEach { it.used = 0 }; onError("Falta memoria para mostrar toda la escena: ocultá capas o reducí texturas") }
    }

    private fun draw(f: Frame) {
        tick++; uploadBudget = 3 * 1024 * 1024; pending = false
        val p = f.project; val s = p.settings; val low = f.retro && s.lowRes && lowTarget(); val vp = f.viewProj
        glBindFramebuffer(GL_FRAMEBUFFER, if (low) fbo else 0); glViewport(0, 0, if (low) fw else w, if (low) fh else h)
        glClearColor(s.sky.cr / 255f, s.sky.cg / 255f, s.sky.cb / 255f, 1f); glDepthMask(true); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LEQUAL); glDisable(GL_BLEND); glFrontFace(GL_CCW); glCullFace(GL_BACK)
        glUseProgram(prog); val snap = f.retro && s.snapVertices; val sh = s.snapStrength.toFloat().coerceIn(20f, 1000f) / 2
        glUniform2f(loc["uSnap"]!!, if (snap) sh * w / h else 0f, if (snap) sh else 0f); glUniform1f(loc["uAffine"]!!, if (f.retro && s.affineTextures && !f.ortho) 1f else 0f); glUniform1f(loc["uDither"]!!, if (f.retro && s.dither) 1f else 0f)
        val sd = s.sunDir(); glUniform3f(loc["uSunDir"]!!, sd.x, sd.y, sd.z); u3("uSunCol", s.sunColor); u3("uAmbient", s.ambient); glUniform3f(loc["uEye"]!!, f.eye.x, f.eye.y, f.eye.z)
        glUniform4f(loc["uFog"]!!, s.fogColor.cr / 255f, s.fogColor.cg / 255f, s.fogColor.cb / 255f, if (s.fog && !f.ortho) 1f else 0f); glUniform2f(loc["uFogRange"]!!, s.fogNear, s.fogFar); glUniform1i(loc["uTex"]!!, 0)
        val lp = FloatArray(16); val lc = FloatArray(12)
        p.markers.filter { it.type == MarkerType.LIGHT }.sortedBy { (it.pos - f.target).length() }.take(Shaders.MAX_LIGHTS).forEachIndexed { i, m -> lp[i * 4] = m.pos.x; lp[i * 4 + 1] = m.pos.y; lp[i * 4 + 2] = m.pos.z; lp[i * 4 + 3] = max(.1f, m.value); lc[i * 3] = m.color.cr / 255f; lc[i * 3 + 1] = m.color.cg / 255f; lc[i * 3 + 2] = m.color.cb / 255f }
        glUniform4fv(loc["uLightPos"]!!, 4, lp, 0); glUniform3fv(loc["uLightCol"]!!, 4, lc, 0)

        class Item(val o: SceneObject, val m: Mesh, val g: GpuMesh, val part: Int, val mat: Material?, val d: Float)
        val opaque = ArrayList<Item>(); val blend = ArrayList<Item>()
        for (o in p.objects) {
            if (!p.isVisible(o)) continue
            val base = p.meshOf(o) ?: continue; val b = p.bounds(o) ?: continue; if (culled(vp, b)) continue
            val d = (b.center - f.eye).length(); var m = base
            if (!f.ortho && o.id !in f.selection) o.lods.filter { d > it.distance }.maxByOrNull { it.distance }?.let { l -> p.meshMap[l.meshId]?.let { m = it.mesh } }
            val g = upload(m) ?: continue; g.used = tick
            m.parts.forEachIndexed { i, q -> val mt = p.materialOf(o, q.slot); (if (mt?.alpha == AlphaMode.BLEND) blend else opaque).add(Item(o, m, g, i, mt, d)) }
        }
        blend.sortByDescending { it.d }
        var last: SceneObject? = null
        fun paint(it: Item) {
            if (last !== it.o) { last = it.o; val m = it.o.matrix; glUniformMatrix4fv(loc["uMvp"]!!, 1, false, Mat4.mul(vp, m), 0); glUniformMatrix4fv(loc["uModel"]!!, 1, false, m, 0)
                val inv = Mat4.invert(m) ?: Mat4.identity(); glUniformMatrix3fv(loc["uNrm"]!!, 1, false, floatArrayOf(inv[0], inv[4], inv[8], inv[1], inv[5], inv[9], inv[2], inv[6], inv[10]), 0)
                glFrontFace(if (Mat4.determinant3(m) < 0) GL_CW else GL_CCW); if (it.o.id in f.selection) glUniform4f(loc["uTint"]!!, 1f, .64f, .2f, .22f) else glUniform4f(loc["uTint"]!!, 0f, 0f, 0f, 0f) }
            val mt = it.mat; val c = mt?.color ?: 0xFFC0C0C8.toInt(); val t = mt?.textureId?.let { id -> p.textureMap[id] }?.let { x -> texture(x)?.also { g -> g.used = tick } }
            glUniform4f(loc["uColor"]!!, c.cr / 255f, c.cg / 255f, c.cb / 255f, c.ca / 255f); glUniform1f(loc["uHasTex"]!!, if (t != null) 1f else 0f); if (t != null) { glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t.id) }
            // Matriz 2x3 de UV obtenida evaluando la transformación del material en tres puntos.
            val o0 = mt?.uv(0f, 0f) ?: floatArrayOf(0f, 0f); val ox = mt?.uv(1f, 0f) ?: floatArrayOf(1f, 0f); val oy = mt?.uv(0f, 1f) ?: floatArrayOf(0f, 1f)
            glUniform3f(loc["uUvA"]!!, ox[0] - o0[0], oy[0] - o0[0], o0[0]); glUniform3f(loc["uUvB"]!!, ox[1] - o0[1], oy[1] - o0[1], o0[1])
            glUniform1i(loc["uShading"]!!, when (mt?.shading) { Shading.FLAT -> 0; Shading.UNLIT -> 2; else -> 1 }); glUniform1i(loc["uAlpha"]!!, mt?.alpha?.ordinal ?: 0)
            if (mt?.doubleSided == true) glDisable(GL_CULL_FACE) else glEnable(GL_CULL_FACE)
            glBindVertexArray(it.g.vao)
            if (f.wireframe) { glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, it.g.lineIbo); glDrawElements(GL_LINES, it.g.counts[it.part] * 2, GL_UNSIGNED_INT, it.g.offsets[it.part] * 2); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, it.g.ibo) }
            else glDrawElements(GL_TRIANGLES, it.g.counts[it.part], GL_UNSIGNED_INT, it.g.offsets[it.part])
        }
        for (i in opaque) paint(i)
        if (blend.isNotEmpty()) { glEnable(GL_BLEND); glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE); glDepthMask(false); for (i in blend) paint(i); glDepthMask(true); glDisable(GL_BLEND) }
        glBindVertexArray(0); glDisable(GL_CULL_FACE); glFrontFace(GL_CCW)
        if (f.showGrid) grid(f)
        if (low) { glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo); glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0); glViewport(0, 0, w, h); glBlitFramebuffer(0, 0, fw, fh, 0, 0, w, h, GL_COLOR_BUFFER_BIT, GL_NEAREST); glBindFramebuffer(GL_FRAMEBUFFER, 0); glClear(GL_DEPTH_BUFFER_BIT) }
        overlays(f)
        collect(); if (pending) onNeedFrame()
    }

    // ---- Líneas y superposiciones ----
    private val lines = FloatList(4096); private val fills = FloatList(4096); private var lineBuf: FloatBuffer? = null
    private fun put(l: FloatList, p: Vec3, c: Int, a: Float) { l.add(p.x); l.add(p.y); l.add(p.z); l.add(c.cr / 255f); l.add(c.cg / 255f); l.add(c.cb / 255f); l.add(a) }
    private fun line(a: Vec3, b: Vec3, c: Int, al: Float = 1f) { put(lines, a, c, al); put(lines, b, c, al) }
    private fun flush(l: FloatList, mode: Int, vp: FloatArray) {
        if (l.size == 0) return
        var b = lineBuf; if (b == null || b.capacity() < l.size) { b = ByteBuffer.allocateDirect(l.size * 4 + 4096).order(ByteOrder.nativeOrder()).asFloatBuffer(); lineBuf = b }
        b!!.clear(); b.put(l.a, 0, l.size); b.position(0)
        glUseProgram(lineProg); glUniformMatrix4fv(lineMvp, 1, false, vp, 0); glBindVertexArray(lineVao); glBindBuffer(GL_ARRAY_BUFFER, lineVbo); glBufferData(GL_ARRAY_BUFFER, l.size * 4, b, GL_STREAM_DRAW); glDrawArrays(mode, 0, l.size / 7); glBindVertexArray(0); l.size = 0
    }

    private fun grid(f: Frame) {
        var g = f.project.settings.gridSize.coerceIn(.05f, 100f); while (f.dist / g > 45) g *= 5; val n = 24
        val (a, b) = when (f.preset) { ViewPreset.FRONT -> 0 to 1; ViewPreset.SIDE -> 2 to 1; else -> 0 to 2 }
        val ca = Math.round(f.target[a] / g) * g; val cb = Math.round(f.target[b] / g) * g
        for (i in -n..n) {
            val x = ca + i * g; val y = cb + i * g; val major = 0xFF9AA4B2.toInt()
            val ma = Math.round(x / g) % 5 == 0; val mb = Math.round(y / g) % 5 == 0
            line(Vec3.ZERO.with(a, x).with(b, cb - n * g), Vec3.ZERO.with(a, x).with(b, cb + n * g), if (x == 0f) AXIS[b] else major, if (x == 0f) .8f else if (ma) .35f else .14f)
            line(Vec3.ZERO.with(b, y).with(a, ca - n * g), Vec3.ZERO.with(b, y).with(a, ca + n * g), if (y == 0f) AXIS[a] else major, if (y == 0f) .8f else if (mb) .35f else .14f)
        }
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); flush(lines, GL_LINES, f.viewProj); glDepthMask(true); glDisable(GL_BLEND)
    }

    private fun box(m: FloatArray, lo: Vec3, hi: Vec3, c: Int, fill: Float, la: Float = 1f) {
        val v = Array(8) { Mat4.point(m, Vec3(if (it and 1 == 0) lo.x else hi.x, if (it and 2 == 0) lo.y else hi.y, if (it and 4 == 0) lo.z else hi.z)) }
        for (i in 0..7) for (k in intArrayOf(1, 2, 4)) if (i and k == 0) line(v[i], v[i or k], c, la)
        if (fill > 0) for (q in FACES) { for (k in intArrayOf(0, 1, 2, 0, 2, 3)) put(fills, v[q[k]], c, fill) }
    }
    private fun cyl(m: FloatArray, s: Vec3, c: Int, fill: Float) { val n = 16; val h = s.y / 2
        fun q(i: Int, y: Float): Vec3 { val a = i * 2 * Math.PI / n; return Mat4.point(m, Vec3((cos(a) * s.x / 2).toFloat(), y, (sin(a) * s.z / 2).toFloat())) }
        val top = Mat4.point(m, Vec3(0f, h, 0f))
        for (i in 0 until n) { val a = q(i, -h); val b = q(i + 1, -h); val d = q(i, h); val e = q(i + 1, h); line(a, b, c); line(d, e, c); if (i % 4 == 0) line(a, d, c); for (x in arrayOf(a, b, e, a, e, d, top, d, e)) put(fills, x, c, fill) } }

    /** Segmento con grosor en píxeles, orientado a la cámara (glLineWidth no es fiable en móviles). */
    private fun thick(f: Frame, a: Vec3, b: Vec3, c: Int, px: Float) { val u = f.dist * .0011f * px; val view = f.right.cross(f.up); var s = (b - a).cross(view); if (s.length() < 1e-6f) s = f.right; s = s.normalized() * u
        for (x in arrayOf(a - s, b - s, b + s, a - s, b + s, a + s)) put(fills, x, c, 1f) }
    private fun dot(f: Frame, a: Vec3, c: Int, px: Float) { val u = f.dist * .0011f * px; val r = f.right * u; val q = f.up * u; for (x in arrayOf(a - r - q, a + r - q, a + r + q, a - r - q, a + r + q, a - r + q)) put(fills, x, c, 1f) }

    private fun overlays(f: Frame) {
        val p = f.project; val vp = f.viewProj; val sel = f.selection
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDisable(GL_CULL_FACE); glDepthMask(false)
        // Con salida de baja resolución el búfer de profundidad final está vacío y las guías se ven por encima.
        glEnable(GL_DEPTH_TEST)
        if (f.showCollisions) for (c in p.collisions) { val on = c.id in sel; val m = Mat4.trs(c.pos, Vec3(0f, c.rotY, 0f), Vec3.ONE); val col = if (on) SEL else c.kind.color
            when (c.shape) { CollisionShape.BOX -> box(m, c.size * -.5f, c.size * .5f, col, if (on) .35f else .18f); CollisionShape.CYLINDER -> cyl(m, c.size, col, if (on) .35f else .18f)
                CollisionShape.MESH -> p.meshMap[c.meshId]?.mesh?.let { me -> val t = MeshOps.flat(me); val mm = Mat4.trs(c.pos, Vec3(0f, c.rotY, 0f), c.size); if (t.size < 9000) for (k in t.indices step 3) { val a = Mat4.point(mm, me.p(t[k])); val b = Mat4.point(mm, me.p(t[k + 1])); val d = Mat4.point(mm, me.p(t[k + 2])); val o = Vec3(0f, .02f, 0f); line(a + o, b + o, col, .8f); line(b + o, d + o, col, .8f); line(d + o, a + o, col, .8f); put(fills, a + o, col, .2f); put(fills, b + o, col, .2f); put(fills, d + o, col, .2f) } } } }
        if (f.showMarkers) for (m in p.markers) { val on = m.id in sel; val col = if (on) SEL else if (m.type == MarkerType.LIGHT) m.color else m.type.color
            if (m.type == MarkerType.ROUTE) { val u = Vec3(0f, .25f, 0f); for (i in m.points.indices) { dot(f, m.points[i] + u, col, if (on) 11f else 8f); val n = m.points.getOrNull(i + 1) ?: if (m.loop && m.points.size > 2) m.points[0] else null; if (n != null) thick(f, m.points[i] + u, n + u, col, 2f) }; continue }
            val (c, s) = Picking.markerBox(m); val mt = Mat4.trs(c, Vec3(0f, m.rotY, 0f), Vec3.ONE); box(mt, s * -.5f, s * .5f, col, if (m.type.zone) .1f else .4f)
            if (m.type == MarkerType.LIGHT) { if (on) box(Mat4.trs(m.pos, Vec3.ZERO, Vec3.ONE), Vec3(-1f, -1f, -1f) * m.value, Vec3(1f, 1f, 1f) * m.value, col, 0f, .3f) }
            else { val a = Mat4.point(mt, Vec3(0f, 0f, s.z / 2)); val b = Mat4.point(mt, Vec3(0f, 0f, s.z / 2 + .8f)); thick(f, a, b, col, 3f); for (k in intArrayOf(-1, 1)) thick(f, b, Mat4.point(mt, Vec3(k * .22f, 0f, s.z / 2 + .5f)), col, 3f) } }
        glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(-1f, -1f); flush(fills, GL_TRIANGLES, vp); glDisable(GL_POLYGON_OFFSET_FILL); flush(lines, GL_LINES, vp)
        f.faces?.let { (id, set) -> val o = p.objectMap[id]; val m = o?.let { p.meshOf(it) }; if (m != null) { val t = MeshOps.flat(m); for (i in set) if (i * 3 + 2 < t.size) for (k in 0..2) put(fills, Mat4.point(o.matrix, m.p(t[i * 3 + k])), SEL, .55f) } }
        glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(-2f, -2f); flush(fills, GL_TRIANGLES, vp); glDisable(GL_POLYGON_OFFSET_FILL)
        glDisable(GL_DEPTH_TEST)
        for (o in p.objects) if (o.id in sel && p.isVisible(o)) { val b = p.meshOf(o)?.bounds ?: continue; box(o.matrix, b.min, b.max, SEL, 0f, .9f); if (f.tool == Tool3D.VERTEX) { val m = p.meshOf(o)!!; if (m.vertexCount <= 3000) { val seen = HashSet<Vec3>(); for (i in 0 until m.vertexCount) { val q = m.p(i); if (seen.add(q)) dot(f, Mat4.point(o.matrix, q), 0xFFE8ECF2.toInt(), 4f) } } } }
        flush(lines, GL_LINES, vp); flush(fills, GL_TRIANGLES, vp)
        for ((a, b) in f.guides) { thick(f, a, b, 0xFF36E0FF.toInt(), 3f); dot(f, a, 0xFF36E0FF.toInt(), 5f); dot(f, b, 0xFF36E0FF.toInt(), 5f) }
        gizmo(f); flush(fills, GL_TRIANGLES, vp)
        glEnable(GL_DEPTH_TEST); glDepthMask(true); glDisable(GL_BLEND)
    }

    private fun gizmo(f: Frame) {
        val o = f.pivot ?: return; val len = f.dist * GIZMO
        if (f.tool !in setOf(Tool3D.MOVE, Tool3D.ROTATE, Tool3D.SCALE, Tool3D.VERTEX)) return
        for (a in 0..2) { val c = if (f.axis == a) 0xFFFFFFFF.toInt() else AXIS[a]; val d = Vec3.ZERO.with(a, len)
            if (f.tool == Tool3D.ROTATE) { val u = Vec3.ZERO.with((a + 1) % 3, len); val v = Vec3.ZERO.with((a + 2) % 3, len); var q = o + u; for (i in 1..32) { val t = i * Math.PI / 16; val n = o + u * cos(t).toFloat() + v * sin(t).toFloat(); thick(f, q, n, c, 2.5f); q = n } }
            else { thick(f, o, o + d, c, 3f); dot(f, o + d, c, if (f.tool == Tool3D.SCALE) 9f else 7f) } }
        dot(f, o, if (f.axis < 0) 0xFFFFFFFF.toInt() else 0xFF9AA4B2.toInt(), 6f)
    }

    companion object {
        val AXIS = intArrayOf(0xFFF0554A.toInt(), 0xFF6CCB5F.toInt(), 0xFF4C8DFF.toInt()); const val SEL = 0xFFFFA63A.toInt()
        /** Largo de los ejes como fracción de la distancia de cámara. */
        const val GIZMO = .17f
        private val FACES = arrayOf(intArrayOf(0, 1, 3, 2), intArrayOf(4, 5, 7, 6), intArrayOf(0, 1, 5, 4), intArrayOf(2, 3, 7, 6), intArrayOf(0, 2, 6, 4), intArrayOf(1, 3, 7, 5))
    }
}
