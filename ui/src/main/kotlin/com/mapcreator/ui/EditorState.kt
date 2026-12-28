package com.mapcreator.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mapcreator.collision.CollisionOps
import com.mapcreator.core.*
import com.mapcreator.map.*
import com.mapcreator.objects.*
import com.mapcreator.render2d.Map2DHost
import com.mapcreator.render2d.Tool2D
import com.mapcreator.render3d.*
import kotlin.math.abs

enum class Panel(val label: String, val icon: Int, val in3d: Boolean, val in2d: Boolean) {
    BUILD("Construir", R.drawable.ic_add, true, false), TILES("Tiles", R.drawable.ic_grid, false, true), OBJECTS("Objetos", R.drawable.ic_library, true, false), PROPS("Propiedades", R.drawable.ic_props, true, false),
    MATERIALS("Materiales", R.drawable.ic_sphere, true, false), TEXTURES("Texturas", R.drawable.ic_image, true, true), COLLISION("Colisión", R.drawable.ic_shield, true, true), GAME("Juego", R.drawable.ic_flag, true, false),
    LAYERS("Capas", R.drawable.ic_layers, true, true), CONVERT("PS1 a PS2", R.drawable.ic_convert, true, false), SCENE("Escena", R.drawable.ic_sun, true, false), MAP("Mapa", R.drawable.ic_frame, false, true)
}

/** Estado del editor abierto: herramientas activas y respuesta a los gestos de los visores. */
class EditorState(p: Project) : Scene3DHost, Map2DHost {
    val session = EditorSession(p)
    private var rev by mutableStateOf(0)
    private var savedRev by mutableStateOf(0L)
    init { session.onChange = { rev++ } }

    val project: Project get() { rev; return session.project }
    val selection: Set<String> get() { rev; return session.selection }
    val dirty: Boolean get() { rev; return session.revision != savedRev }
    fun saved(r: Long) { savedRev = r }
    fun markDirty() { savedRev = -1 }
    val canUndo: Boolean get() { rev; return session.canUndo }
    val canRedo: Boolean get() { rev; return session.canRedo }

    var mode2d by mutableStateOf(p.mapType == MapType.MAP_2D)
    var panel by mutableStateOf<Panel?>(null)
    /** Panel agrandado (solo en vertical). */
    var tall by mutableStateOf(false)
    var zoomButtons by mutableStateOf(false)

    // 3D
    var tool by mutableStateOf(Tool3D.SELECT)
    var axis by mutableStateOf(-1)
    var snap by mutableStateOf(true)
    var snapStep by mutableStateOf(.5f)
    var multi by mutableStateOf(false)
    var insideGroups by mutableStateOf(false)
    var grid by mutableStateOf(true)
    /** Si está apagado, las colisiones solo se ven al trabajar con ellas. */
    var showCollisions by mutableStateOf(false)
    val collisionsVisible: Boolean get() = showCollisions || panel == Panel.COLLISION || piece is Piece.Volume || collisionSelected
    private val collisionSelected: Boolean get() { val s = selection; return s.isNotEmpty() && project.collisions.any { it.id in s } }
    var magnet by mutableStateOf(true)
    var guides by mutableStateOf<List<Pair<Vec3, Vec3>>>(emptyList())
    /** Pieza elegida para colocar tocando el mapa. */
    var piece by mutableStateOf<Piece?>(null); private set
    var pieceRot by mutableStateOf(0f)
    var showMarkers by mutableStateOf(true)
    var wire by mutableStateOf(false)
    var retro by mutableStateOf(true)
    var flyPad by mutableStateOf(false)
    var layer by mutableStateOf(p.layers[0].id)
    var materialId by mutableStateOf<String?>(null)
    var menuAt by mutableStateOf<Pair<Float, Float>?>(null)
    var vertex by mutableStateOf<Vec3?>(null)
    var radius by mutableStateOf(0f)
    var sculptRadius by mutableStateOf(3f)
    var sculptForce by mutableStateOf(.12f)
    var faces by mutableStateOf<Pair<String, Set<Int>>?>(null)

    // Probar mapa
    var play by mutableStateOf<PlaySession?>(null); private set
    var playHp by mutableStateOf(100); private set
    var playMsg by mutableStateOf<String?>(null); private set
    var playStick by mutableStateOf<FloatArray?>(null); private set
    private var hadMapOnly = false; private var msgUntil = 0L
    /** visual: versión optimizada para ver cómo quedaría lo que se exporta. */
    fun startPlay(visual: Project? = null) {
        val p = session.project; if (p.objects.none { p.isVisible(it) }) { App.report = "Todavía no hay nada para recorrer" to listOf("Probar mapa usa las piezas en 3D.", "Si trabajaste en 2D, abrí el panel Mapa y convertí la cuadrícula a 3D."); return }
        val at = insertAt(); drop(); App.run("Preparando la prueba", { PlaySession(p, at).also { s -> visual?.let { s.show(it) } } }) { s -> hadMapOnly = App.mapOnly; mode2d = false; menuAt = null; playHp = 100; playMsg = null; playStick = null; msgUntil = 0L; play = s; App.showMapOnly(true) }
    }
    fun stopPlay() { if (play == null) return; play = null; playStick = null; App.showMapOnly(hadMapOnly) }
    override fun onPlayFrame(stick: FloatArray?) { val s = play ?: return; val now = System.currentTimeMillis(); val h = s.hp.toInt(); if (h != playHp) playHp = h
        s.message?.let { playMsg = it; msgUntil = now + 2600; s.clearMessage() }; if (playMsg != null && now > msgUntil) playMsg = null
        if (stick != null || playStick != null) playStick = stick }

    // 2D
    var tool2 by mutableStateOf(Tool2D.PAINT)
    var tile by mutableStateOf(p.map2d.tiles.firstOrNull()?.id ?: 0)
    var layer2 by mutableStateOf(0)
    var brush by mutableStateOf(1)
    var grid2 by mutableStateOf(true)
    var showCol2 by mutableStateOf(false)
    var colKind by mutableStateOf<CollisionKind?>(CollisionKind.BLOCKED)
    var rectBorder by mutableStateOf(false)
    var region by mutableStateOf<TileOps.Region?>(null)
    var clip by mutableStateOf<TileOps.Clip?>(null)

    fun edit(label: String, sel: Set<String>? = null, f: (Project) -> Project) { try { session.edit(label, sel, f) } catch (e: OutOfMemoryError) { session.trimHistory(4); App.say("Memoria insuficiente: se acortó el historial") } catch (e: Exception) { App.report = "No se pudo aplicar" to listOf(e.message ?: e.javaClass.simpleName) }; afterEdit() }
    fun live(label: String, f: (Project) -> Project) { try { session.gesture(label, f) } catch (e: Exception) { App.say(e.message ?: "No se pudo aplicar") } }
    fun endLive() = session.endGesture()
    /** Descarta referencias de herramientas que ya no existen después de editar o deshacer. */
    private fun afterEdit() { val q = session.project; if (q.layerMap[layer] == null) layer = q.layers[0].id; layer2 = layer2.coerceIn(0, q.map2d.layers.size - 1); if (q.map2d.tile(tile) == null) tile = q.map2d.tiles.firstOrNull()?.id ?: 0; if (materialId != null && q.materialMap[materialId!!] == null) materialId = null
        faces = null; if (tool != Tool3D.VERTEX) vertex = null; region?.let { r -> if (r.x1 >= q.map2d.w || r.y1 >= q.map2d.h) region = null } }
    fun undo() { session.undo()?.let { App.say("Deshecho: $it") }; vertex = null; afterEdit() }
    fun redo() { session.redo()?.let { App.say("Rehecho: $it") }; vertex = null; afterEdit() }

    val selectedObjects: List<SceneObject> get() { val s = selection; return if (s.isEmpty()) emptyList() else project.objects.filter { it.id in s } }
    val selectedObjectIds: Set<String> get() = selectedObjects.map { it.id }.toSet()
    fun chooseTool(t: Tool3D) { drop(); tool = t; if (t != Tool3D.VERTEX) vertex = null; if (t != Tool3D.FACE) faces = null
        if (t in setOf(Tool3D.VERTEX, Tool3D.FACE, Tool3D.SCULPT)) { panel = Panel.PROPS; if (selectedObjects.size != 1) App.say("Tocá un objeto para editar su geometría") } }

    fun pivot(): Vec3? { if (tool == Tool3D.VERTEX) return vertex; val s = selection; if (s.isEmpty()) return null; val p = project; if (s.size == 1) { val id = s.first(); p.objectMap[id]?.let { return it.pos }; p.collisions.firstOrNull { it.id == id }?.let { return it.pos }; p.markers.firstOrNull { it.id == id }?.let { if (it.type != MarkerType.ROUTE) return it.pos } }
        return SceneOps.bounds(p, s)?.let { Vec3(it.center.x, it.min.y, it.center.z) } }
    /** Dónde aparece lo nuevo: el punto que mira la cámara, sobre el suelo y ajustado a la cuadrícula. */
    fun insertAt(): Vec3 { val t = App.view3d?.camera?.target ?: Vec3.ZERO; val g = if (snap) snapStep else 0f; return Vec3(SceneOps.snap(t.x, g), 0f, SceneOps.snap(t.z, g)) }

    /** Todos los miembros del grupo, salvo que se esté editando dentro de los grupos. */
    private fun expand(id: String): Set<String> { val o = session.project.objectMap[id] ?: return setOf(id); val g = o.groupId; return if (g == null || insideGroups) setOf(id) else session.project.objects.filter { it.groupId == g }.map { it.id }.toSet() }
    fun pick(id: String) { val e = expand(id); val s = session.selection; session.select(if (!multi) e else if (id in s) s - e else s + e); vertex = null; faces = null }

    // ---- Scene3DHost ----
    override fun onTap(ray: Ray, view: Scene3DView) {
        val p = session.project; val one = session.selection.singleOrNull()?.let { p.objectMap[it] }
        if (tool == Tool3D.FACE && one != null) { val m = p.meshOf(one); val h = m?.let { Picking.mesh(ray, it, one.matrix) }; if (h != null) { val r = MeshOps.faceRegion(m, h.second); val old = faces?.takeIf { it.first == one.id && multi }?.second ?: emptySet(); faces = one.id to (if (old.containsAll(r) && old.isNotEmpty()) old - r else old + r); return } }
        if (tool == Tool3D.VERTEX && one != null) { val m = p.meshOf(one); val h = m?.let { Picking.mesh(ray, it, one.matrix) }
            if (m != null) { val hit = h?.let { ray.o + ray.d * it.first }; var best: Vec3? = null; var bd = Float.MAX_VALUE
                for (i in 0 until m.vertexCount) { val w = Mat4.point(one.matrix, m.p(i)); val v = w - ray.o; val t = v.dot(ray.d); if (t < 0) continue; val off = (v - ray.d * t).length(); val score = off + if (hit != null && t > h.first + .3f) (t - h.first) * .5f else 0f; if (score < bd) { bd = score; best = w } }
                val b = best; if (b != null && (hit != null || bd < view.camera.dist * .05f)) { vertex = b; return } } }
        val hits = ArrayList<Picking.Hit>(); Picking.objects(ray, p)?.let { hits.add(it) }
        if (panel == Panel.COLLISION) Picking.collisions(ray, p)?.let { hits.add(it.copy(t = it.t - 1e4f)) }
        if (showMarkers) Picking.markers(ray, p)?.let { hits.add(it) }
        val h = hits.minByOrNull { it.t }; if (h != null) pick(h.id) else if (!multi) { session.select(emptySet()); vertex = null; faces = null }
    }
    override fun onLongPress(ray: Ray, x: Float, y: Float) { val h = Picking.objects(ray, session.project); if (h != null && h.id !in session.selection) pick(h.id); menuAt = x to y }
    override fun hitsSelection(ray: Ray): Boolean { val p = session.project; val s = session.selection; if (s.isEmpty()) return false; if (Picking.objects(ray, p.copy(objects = p.objects.filter { it.id in s })) != null) return true; if (tool == Tool3D.SCULPT) return false
        return Picking.collisions(ray, p.copy(collisions = p.collisions.filter { it.id in s })) != null || Picking.markers(ray, p.copy(markers = p.markers.filter { it.id in s })) != null }
    override fun onDragMove(delta: Vec3) {
        if (tool == Tool3D.VERTEX) { val o = session.selection.singleOrNull()?.let { session.project.objectMap[it] } ?: return; val c = vertex ?: return; val inv = Mat4.invert(o.matrix) ?: return; val l = Mat4.point(inv, c); val s = (Math.abs(o.scale.x) + Math.abs(o.scale.y) + Math.abs(o.scale.z)) / 3
            live("Mover vértice") { p -> ObjectOps.setMesh(p, o.id, MeshOps.moveVertices(p.meshOf(p.objectMap[o.id]!!)!!, l, radius / s, Mat4.dir(inv, delta))) }; vertex = c + delta; return }
        live("Mover") { SceneOps.move(it, session.selection, delta) } }
    /** El centro de giro o escala se fija al empezar el gesto para que el conjunto no se corra. */
    private var dragPivot: Vec3? = null
    private fun gesturePivot(): Vec3? = dragPivot ?: pivot().also { dragPivot = it }
    override fun onDragRotate(axis: Int, degrees: Float) { val pv = gesturePivot() ?: return; live("Rotar") { SceneOps.rotate(it, session.selection, axis, degrees, pv) } }
    override fun onDragScale(factor: Vec3) { val pv = gesturePivot() ?: return; live("Escalar") { SceneOps.scale(it, session.selection, factor, pv) } }
    override fun onSculpt(ray: Ray) { val o = session.selection.singleOrNull()?.let { session.project.objectMap[it] } ?: return; val m = session.project.meshOf(o) ?: return; val h = Picking.mesh(ray, m, o.matrix) ?: return; val inv = Mat4.invert(o.matrix) ?: return; val s = (Math.abs(o.scale.x) + Math.abs(o.scale.z)) / 2
        live("Esculpir") { p -> ObjectOps.setMesh(p, o.id, MeshOps.moveVertices(m, Mat4.point(inv, ray.o + ray.d * h.first), sculptRadius / s, Mat4.dir(inv, Vec3(0f, sculptForce, 0f)))) } }
    override fun onDragEnd() { dragPivot = null; dragBox = null; guides = emptyList(); session.endGesture() }

    // ---- Imanes y colocación ----
    private var dragBox: Aabb? = null
    /** Alcance del imán según el acercamiento: siempre se siente parecido bajo el dedo. */
    private fun reach() = ((App.view3d?.camera?.dist ?: 15f) * .02f).coerceIn(.12f, .7f)
    override fun adjustMove(raw: Vec3, stepped: Vec3, axis: Int): Vec3 {
        val s = session.selection; val p = session.project
        if (!magnet || tool != Tool3D.MOVE || s.none { p.objectMap[it]?.let { o -> Magnet.square(o) } ?: false }) { guides = emptyList(); return stepped }
        val b = dragBox ?: (SceneOps.bounds(p, s) ?: return stepped).also { dragBox = it }
        val r = Magnet.adjust(p, s, Aabb(b.min + raw, b.max + raw), reach(), axis == 1 || abs(raw.y) > .01f)
        fun use(k: Int, on: Boolean) = on && (axis < 0 || axis == k)
        guides = r.guides.map { it.a to it.b }.filter { axis < 0 || use(axis, if (axis == 0) r.onX else if (axis == 1) r.onY else r.onZ) }
        return Vec3(if (use(0, r.onX)) raw.x + r.delta.x else stepped.x, if (use(1, r.onY)) raw.y + r.delta.y else stepped.y, if (use(2, r.onZ)) raw.z + r.delta.z else stepped.z)
    }

    private var placeBase: Project? = null; private var placeFrom: Placer.Surface? = null
    /** Deja una pieza lista: cada toque coloca una hasta tocar Listo. En pantalla compacta cierra el panel para ver el mapa. */
    fun arm(x: Piece) { session.endGesture(); tool = Tool3D.SELECT; vertex = null; faces = null; session.select(emptySet()); piece = x; pieceRot = 0f; mode2d = false; if (App.compact) panel = null }
    /** Termina de colocar. */
    fun drop() { if (piece != null) { onPlaceCancel(); piece = null } }
    private fun settings() = Placer.Settings(if (snap) snapStep else 0f, magnet, reach(), layer, pieceRot)
    private fun put(end: Vec3?, from: Placer.Surface) { val x = piece ?: return; val base = placeBase ?: return
        try { val r = Placer.place(base, x, from, end, settings()); session.gesture("Colocar ${x.label.lowercase()}") { r.project }; session.select(r.ids); guides = r.guides.map { it.a to it.b } }
        catch (e: OutOfMemoryError) { onPlaceCancel(); App.say("Memoria insuficiente para colocar la pieza") } catch (e: Exception) { onPlaceCancel(); App.say(e.message ?: "No se pudo colocar la pieza") } }
    override fun onPlaceStart(ray: Ray) { val x = piece ?: return; session.endGesture(); val p = session.project
        val s = Placer.surface(p, ray); if (s == null) { App.say("Ahí no hay suelo: usá la vista en perspectiva o la superior"); return }
        // Los materiales nuevos se preparan una sola vez, así arrastrar no genera texturas a cada paso.
        placeBase = p; placeFrom = s
        try { val r = Placer.place(p, x, s, null, settings()); placeBase = p.copy(materials = r.project.materials, textures = r.project.textures) } catch (e: Exception) { }
        put(null, s) }
    override fun onPlaceDrag(ray: Ray) { val x = piece ?: return; val base = placeBase ?: return; val s = placeFrom ?: return
        if (x.stretches) { val y = s.point.y; Picking.plane(ray, Vec3(0f, y, 0f), Vec3(0f, 1f, 0f))?.takeIf { (it - s.point).length() < 300f }?.let { put(it, s) } } else Placer.surface(base, ray)?.let { put(null, it) } }
    override fun onPlaceEnd() { placeBase = null; placeFrom = null; guides = emptyList(); session.endGesture(); afterEdit() }
    override fun onPlaceCancel() { placeBase = null; placeFrom = null; guides = emptyList(); if (piece != null) session.cancelGesture() }
    /** Alternativa sin tocar el mapa: coloca donde mira la cámara. */
    fun placeAtCenter() { val t = App.view3d?.camera?.target ?: Vec3.ZERO; if (piece == null) return; onPlaceStart(Ray(Vec3(t.x, 60f, t.z), Vec3(0f, -1f, 0f))); onPlaceEnd() }
    override fun onGlError(msg: String) { App.report = "Visor 3D" to listOf(msg) }

    // ---- Acciones comunes ----
    fun moveBy(d: Vec3) = edit("Mover") { SceneOps.move(it, session.selection, d) }
    fun step(sign: Int) { // Botones − y + de la barra: alternativa visible a los gestos.
        val a = if (axis < 0) (if (tool == Tool3D.ROTATE) 1 else 0) else axis
        when (tool) {
            Tool3D.MOVE, Tool3D.SELECT -> moveBy(Vec3.ZERO.with(a, sign * snapStep))
            Tool3D.ROTATE -> pivot()?.let { pv -> edit("Rotar") { SceneOps.rotate(it, session.selection, a, sign * 15f, pv) } }
            Tool3D.SCALE -> pivot()?.let { pv -> val k = if (sign > 0) 1.1f else 1 / 1.1f; edit("Escalar") { SceneOps.scale(it, session.selection, if (axis < 0) Vec3(k, k, k) else Vec3.ONE.with(axis, k), pv) } }
            Tool3D.VERTEX -> if (vertex != null) { onDragMove(Vec3.ZERO.with(a, sign * snapStep / 2)); endLive() }
            Tool3D.FACE -> faces?.let { extrudeFaces(sign * snapStep) }
            Tool3D.SCULPT -> sculptForce = sign * Math.abs(sculptForce)
        }
    }
    fun extrudeFaces(d: Float) { val (id, f) = faces ?: return
    edit("Extruir") { p -> ObjectOps.setMesh(p, id, MeshOps.extrude(p.meshOf(p.objectMap[id]!!)!!, f, d)) } }
    fun duplicate() { val s = session.selection; if (s.isEmpty()) return; var out: Set<String> = emptySet(); val g = maxOf(snapStep, 1f); edit("Duplicar") { p -> ObjectOps.duplicate(p, s, Vec3(g, 0f, g)).also { out = it.second }.first }; session.select(out) }
    fun delete() { val s = session.selection; if (s.isNotEmpty()) edit("Eliminar", emptySet()) { ObjectOps.delete(it, s) } }
    fun group() { val s = selectedObjectIds; if (s.size < 2) { App.say("Elegí al menos dos objetos (activá «Varios»)"); return }; edit("Agrupar") { ObjectOps.group(it, s, "Grupo ${it.groups.size + 1}").first } }
    fun ungroup() { val s = selectedObjectIds; if (s.isNotEmpty()) edit("Desagrupar") { ObjectOps.ungroup(it, s) } }
    fun <T> insert(label: String, f: (Project) -> Pair<Project, T>) { var id: T? = null; edit(label) { p -> f(p).also { id = it.second }.first }; when (val i = id) { is String -> session.select(setOf(i)); is Set<*> -> session.select(i.filterIsInstance<String>().toSet()) } }
    fun selectRoom(id: String) = session.select(session.project.objects.filter { it.groupId == id }.map { it.id }.toSet())
    /** Habitaciones que tienen alguna pieza seleccionada, en el orden del proyecto. */
    val selectedRooms: List<Room> get() { val g = selectedObjects.mapNotNull { it.groupId }.toSet(); return project.rooms.filter { it.id in g } }

    // ---- Map2DHost ----
    private fun map(label: String, live: Boolean, f: (TileMap) -> TileMap) { val g = { p: Project -> val m = f(p.map2d); if (m === p.map2d) p else p.copy(map2d = m) }; if (live) live(label, g) else edit(label, null, g) }
    private fun checkLayer(): Boolean { if (project.map2d.layers.getOrNull(layer2)?.locked == true) { App.say("La capa activa está bloqueada"); return false }; return true }
    override fun onStroke(x0: Int, y0: Int, x1: Int, y1: Int) { when (tool2) {
        Tool2D.COLLISION -> map("Colisión 2D", true) { TileOps.strokeCollision(it, x0, y0, x1, y1, brush, (colKind?.ordinal ?: -1) + 1) }
        else -> if (checkLayer()) map(if (tool2 == Tool2D.ERASE) "Borrar tiles" else "Pintar tiles", true) { TileOps.stroke(it, layer2, x0, y0, x1, y1, brush, if (tool2 == Tool2D.ERASE) 0 else tile) } } }
    override fun onStrokeEnd() = session.endGesture()
    override fun onRegion(x0: Int, y0: Int, x1: Int, y1: Int) { val r = TileOps.Region.of(x0, y0, x1, y1, project.map2d); if (tool2 == Tool2D.SELECT) region = r else if (checkLayer()) map("Rectángulo", false) { TileOps.rect(it, layer2, r, tile, rectBorder) } }
    override fun onCell(x: Int, y: Int) { val m = project.map2d; when (tool2) {
        Tool2D.FILL -> if (checkLayer()) map("Rellenar", false) { TileOps.fill(it, layer2, x, y, tile) }
        Tool2D.PASTE -> clip?.let { c -> if (checkLayer()) map("Pegar", false) { TileOps.paste(it, layer2, c, x, y) } }
        Tool2D.PICK -> if (x in 0 until m.w && y in 0 until m.h) m.layers.indices.reversed().firstOrNull { m.layers[it].visible && m.layers[it].cells[y * m.w + x] != 0 }?.let { tile = m.layers[it].cells[y * m.w + x]; layer2 = it; tool2 = Tool2D.PAINT }
        else -> {} } }
    fun mapEdit(label: String, f: (TileMap) -> TileMap) = map(label, false, f)
    fun copyRegion(cut: Boolean) { val r = region ?: return App.say("Primero marcá una zona con Seleccionar"); clip = TileOps.copy(project.map2d, layer2, r); if (cut && checkLayer()) map("Cortar", false) { TileOps.rect(it, layer2, r, 0) }; tool2 = Tool2D.PASTE; App.say("Tocá el mapa para pegar") }
    fun duplicateRegion() { val r = region ?: return App.say("Primero marcá una zona con Seleccionar"); val m = project.map2d; val c = TileOps.copy(m, layer2, r) ?: return; val x = if (r.x1 + r.w < m.w) r.x1 + 1 else r.x0; val y = if (x == r.x0) r.y1 + 1 else r.y0; if (y >= m.h) return App.say("No queda lugar al lado: usá Copiar y pegalo donde quieras"); if (checkLayer()) { map("Duplicar zona", false) { TileOps.paste(it, layer2, c, x, y) }; region = TileOps.Region.of(x, y, x + r.w - 1, y + r.h - 1, m) } }
    fun collisionsFromGrid() = edit("Colisiones 3D desde 2D") { CollisionOps.fromGrid(it) }
}
