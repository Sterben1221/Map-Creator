package com.mapcreator.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mapcreator.core.*
import com.mapcreator.exporters.*
import com.mapcreator.map.Piece
import com.mapcreator.map.SceneOps
import com.mapcreator.objects.ObjectOps
import com.mapcreator.render2d.Map2DView
import com.mapcreator.render2d.Tool2D
import com.mapcreator.render3d.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Composable fun EditorScreen(e: EditorState) {
    var leaving by remember { mutableStateOf(false) }; var exporting by remember { mutableStateOf(false) }; var saveAs by remember { mutableStateOf(false) }; var importing by remember { mutableStateOf(false) }
    fun back() { if (e.dirty) leaving = true else App.closeEditor(false) }
    BackHandler { if (e.play != null) e.stopPlay() else if (e.piece != null) e.drop() else if (App.mapOnly) App.showMapOnly(false) else if (e.panel != null) e.panel = null else back() }
    val conf = LocalConfiguration.current; val land = conf.screenWidthDp > conf.screenHeightDp; val wide = conf.screenWidthDp >= 1000
    val full = App.mapOnly; val names = !App.compact
    // El visor conserva siempre su lugar en el árbol: así no se vuelve a crear al abrir paneles o pasar a pantalla completa.
    Column(Modifier.fillMaxSize()) {
        if (!full) TopBar(e, land, { back() }, { saveAs = true }, { importing = true }) { exporting = true }
        if (land) Row(Modifier.weight(1f)) {
            if (!full) Tabs(e)
            // En tabletas la lista de objetos queda siempre a la vista además del panel activo.
            if (!full && wide && !e.mode2d && e.panel != Panel.OBJECTS) Column(Modifier.width(250.dp).fillMaxHeight().background(Ui.panel)) { ObjectsPanel(e) }
            Column(Modifier.weight(1f)) { Viewport(e, Modifier.weight(1f)); if (!full) ToolStrip(e, false) }
            if (!full) e.panel?.let { p -> Column(Modifier.width(if (names) 320.dp else 280.dp).fillMaxHeight().background(Ui.panel)) { PanelContent(e, p) } }
        } else {
            Viewport(e, Modifier.weight(1f))
            if (!full) e.panel?.let { p -> Column(Modifier.fillMaxWidth().height((conf.screenHeightDp * if (e.tall) .56f else .28f).dp).background(Ui.panel)) { PanelContent(e, p, true) } }
            if (!full) ToolStrip(e, true)
        }
    }
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ leaving = false; App.save { App.closeEditor(false) } }) { Text("Guardar y salir") } }, dismissButton = { TextButton({ leaving = false; App.closeEditor(true) }) { Text("Salir sin guardar", color = Ui.danger) } }, title = { Text("Hay cambios sin guardar") }, text = { Text("Si salís sin guardar, se pierde lo que hiciste desde el último guardado.") })
    if (saveAs) NameDialog("Guardar como", "${e.project.name} 2", "Guardar copia", { saveAs = false }) { App.saveAs(it) }
    if (importing) ImportDialog(e) { importing = false }
    if (exporting) ExportDialog(e) { exporting = false }
}

@Composable private fun TopBar(e: EditorState, land: Boolean, back: () -> Unit, saveAs: () -> Unit, import: () -> Unit, export: () -> Unit) {
    var more by remember { mutableStateOf(false) }; var plat by remember { mutableStateOf(false) }; val p = e.project
    Row(Modifier.fillMaxWidth().background(Ui.panel).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolBtn(R.drawable.ic_back, "Volver al inicio", showLabel = false, onClick = back)
        Chip("2D", e.mode2d) { e.drop(); e.mode2d = true; if (e.panel?.in2d == false) e.panel = null }; Spacer(Modifier.width(3.dp)); Chip("3D", !e.mode2d) { e.mode2d = false; if (e.panel?.in3d == false) e.panel = null }
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) { OneLine(p.name + if (e.dirty) " *" else "", size = 12); OneLine("${p.triCount}/${p.settings.triBudget} tri", color = if (p.triCount > p.settings.triBudget) Ui.danger else Ui.muted, size = 10) }
        ToolBtn(R.drawable.ic_undo, "Deshacer", enabled = e.canUndo, showLabel = false) { e.undo() }; ToolBtn(R.drawable.ic_redo, "Rehacer", enabled = e.canRedo, showLabel = false) { e.redo() }; ToolBtn(R.drawable.ic_save, "Guardar", showLabel = false) { App.save() }
        if (land) { ToolBtn(R.drawable.ic_import, "Importar", showLabel = false, onClick = import); ToolBtn(R.drawable.ic_export, "Exportar", showLabel = false, onClick = export) }
        Box { ToolBtn(R.drawable.ic_more, "Más acciones", showLabel = false) { more = true }
            DropdownMenu(more, { more = false }) { DropdownMenuItem({ Text("Probar mapa", color = Ui.accent) }, { more = false; e.startPlay() }); DropdownMenuItem({ Text("Importar") }, { more = false; import() }); DropdownMenuItem({ Text("Exportar") }, { more = false; export() }); DropdownMenuItem({ Text("Guardar como") }, { more = false; saveAs() }); DropdownMenuItem({ Text("Plataforma: ${p.platform.short}") }, { more = false; plat = true }); DropdownMenuItem({ Text("Mi biblioteca") }, { more = false; App.screen = Screen.LIBRARY }); DropdownMenuItem({ Text(if (App.compact) "Botones grandes con nombre" else "Botones compactos") }, { more = false; App.chooseCompact(!App.compact) }); DropdownMenuItem({ Text("Ayuda") }, { more = false; App.screen = Screen.HELP }) }
            DropdownMenu(plat, { plat = false }) { for (x in Platform.entries) DropdownMenuItem({ Text(x.label, color = if (x == p.platform) Ui.accent else Ui.text) }, { plat = false; e.edit("Cambiar plataforma") { q -> val d = SceneSettings.forPlatform(x); q.copy(platform = x, settings = q.settings.copy(snapVertices = d.snapVertices, affineTextures = d.affineTextures, lowRes = d.lowRes, dither = d.dither, triBudget = d.triBudget)) } }) } }
    }
}

/** Paneles en columna, para pantalla horizontal. */
@Composable private fun Tabs(e: EditorState) = Column(Modifier.width(if (App.compact) 44.dp else 76.dp).fillMaxHeight().background(Ui.bg).verticalScroll(rememberScrollState())) {
    for (p in Panel.entries) if (if (e.mode2d) p.in2d else p.in3d) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ToolBtn(p.icon, p.label, e.panel == p) { e.panel = if (e.panel == p) null else p } }
}

/** Una sola fila: paneles, herramientas y, si hay algo elegido, lo que se puede hacer con eso. */
@Composable private fun ToolStrip(e: EditorState, menu: Boolean) = Row(Modifier.fillMaxWidth().background(Ui.panel).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    if (menu) { var open by remember { mutableStateOf(false) }; val quick = if (e.mode2d) Panel.TILES else Panel.BUILD
        Box { ToolBtn(R.drawable.ic_menu, "Paneles", e.panel != null && e.panel != quick) { open = true }
            DropdownMenu(open, { open = false }) { for (p in Panel.entries) if (if (e.mode2d) p.in2d else p.in3d) DropdownMenuItem({ Text(p.label, color = if (e.panel == p) Ui.accent else Ui.text) }, { open = false; e.panel = p }, leadingIcon = { Ico(p.icon, null, if (e.panel == p) Ui.accent else Ui.text) }) } }
        ToolBtn(quick.icon, quick.label, e.panel == quick) { e.panel = if (e.panel == quick) null else quick }; Sep() }
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        if (e.mode2d) {
            for ((t, i) in listOf(Tool2D.PAINT to R.drawable.ic_brush, Tool2D.ERASE to R.drawable.ic_eraser, Tool2D.RECT to R.drawable.ic_rect, Tool2D.FILL to R.drawable.ic_fill, Tool2D.PICK to R.drawable.ic_pick, Tool2D.SELECT to R.drawable.ic_marquee, Tool2D.PAN to R.drawable.ic_move)) ToolBtn(i, t.label, e.tool2 == t) { e.tool2 = t }
            if (e.region != null || e.clip != null) { Sep(); ToolBtn(R.drawable.ic_copy, "Copiar zona", enabled = e.region != null) { e.copyRegion(false) }; ToolBtn(R.drawable.ic_close, "Cortar zona", enabled = e.region != null) { e.copyRegion(true) }; ToolBtn(R.drawable.ic_paste, "Pegar", e.tool2 == Tool2D.PASTE, e.clip != null) { e.tool2 = Tool2D.PASTE }; ToolBtn(R.drawable.ic_layers, "Duplicar zona al lado", enabled = e.region != null) { e.duplicateRegion() } }
        } else {
            for ((t, i) in listOf(Tool3D.SELECT to R.drawable.ic_select, Tool3D.MOVE to R.drawable.ic_move, Tool3D.ROTATE to R.drawable.ic_rotate, Tool3D.SCALE to R.drawable.ic_scale)) ToolBtn(i, t.label, e.tool == t) { e.chooseTool(t) }
            if (e.selection.isNotEmpty()) { Sep(); ToolBtn(R.drawable.ic_copy, "Duplicar") { e.duplicate() }; ToolBtn(R.drawable.ic_trash, "Eliminar") { e.delete() }; ToolBtn(R.drawable.ic_props, "Propiedades", e.panel == Panel.PROPS) { e.panel = if (e.panel == Panel.PROPS) null else Panel.PROPS }
                Sep(); for (a in 0..2) AxisBtn("XYZ"[a].toString(), e.axis == a, Color(SceneRenderer.AXIS[a])) { e.axis = if (e.axis == a) -1 else a }
                ToolBtn(R.drawable.ic_minus, "Un paso menos", showLabel = false) { e.step(-1) }; ToolBtn(R.drawable.ic_plus, "Un paso más", showLabel = false) { e.step(1) } }
            Sep(); ToolBtn(R.drawable.ic_marquee, "Varios", e.multi) { e.multi = !e.multi }; ToolBtn(R.drawable.ic_magnet, "Ajustar", e.snap) { e.snap = !e.snap }
            Sep(); ToolBtn(R.drawable.ic_vertex, "Vértices", e.tool == Tool3D.VERTEX) { e.chooseTool(Tool3D.VERTEX) }; ToolBtn(R.drawable.ic_face, "Caras", e.tool == Tool3D.FACE) { e.chooseTool(Tool3D.FACE) }; ToolBtn(R.drawable.ic_sculpt, "Esculpir", e.tool == Tool3D.SCULPT) { e.chooseTool(Tool3D.SCULPT) }
        }
    }
}
@Composable private fun Sep() = Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(24.dp).background(Ui.line))
/** Eje con su letra en color, sin muestra aparte, para que ocupe poco. */
@Composable private fun AxisBtn(l: String, on: Boolean, c: Color, onClick: () -> Unit) { val s = if (App.compact) 36.dp else 46.dp
    Box(Modifier.size(s).clip(Ui.shape).background(if (on) Ui.accent else Color.Transparent).clickable(onClickLabel = "Fijar eje $l", onClick = onClick), contentAlignment = Alignment.Center) { Text(l, color = if (on) Ui.onAccent else c, fontSize = 16.sp, fontWeight = FontWeight.Bold) } }

/** Botón para dejar solo el mapa en pantalla, o volver. */
@Composable private fun FullBtn() = ToolBtn(if (App.mapOnly) R.drawable.ic_full_exit else R.drawable.ic_full, if (App.mapOnly) "Mostrar botones" else "Solo el mapa", showLabel = false) { App.showMapOnly(!App.mapOnly) }

@Composable private fun Viewport(e: EditorState, modifier: Modifier) = Box(modifier.fillMaxWidth()) {
    if (e.mode2d) {
        val p = e.project; val t = e.tool2; val l = e.layer2; val g = e.grid2; val c = e.showCol2 || e.panel == Panel.COLLISION; val r = e.region?.let { intArrayOf(it.x0, it.y0, it.x1, it.y1) }; val cl = e.clip?.let { it.w to it.h }; var view by remember { mutableStateOf<Map2DView?>(null) }
        AndroidView({ ctx -> Map2DView(ctx, e).also { view = it } }, Modifier.fillMaxSize(), update = { it.update(p, t, l, g, c, r, cl) })
        var menu by remember { mutableStateOf(false) }
        Column(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .7f))) {
            FullBtn()
        if (!App.mapOnly) {
            ToolBtn(R.drawable.ic_frame, "Ver todo el mapa", showLabel = false) { view?.fit() }
            Box { ToolBtn(R.drawable.ic_eye, "Vista", showLabel = false) { menu = true }
                DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Acercar") }, { view?.zoom(1.3f) }); DropdownMenuItem({ Text("Alejar") }, { view?.zoom(1 / 1.3f) }); DropdownMenuItem({ Text(if (e.grid2) "Ocultar cuadrícula" else "Mostrar cuadrícula") }, { menu = false; e.grid2 = !e.grid2 }); DropdownMenuItem({ Text(if (e.zoomButtons) "Ocultar botones de zoom" else "Mostrar botones de zoom") }, { menu = false; e.zoomButtons = !e.zoomButtons }) } }
            if (e.zoomButtons) { ToolBtn(R.drawable.ic_plus, "Acercar", showLabel = false) { view?.zoom(1.3f) }; ToolBtn(R.drawable.ic_minus, "Alejar", showLabel = false) { view?.zoom(1 / 1.3f) } } } }
    } else View3D(e, this)
}

@Composable private fun View3D(e: EditorState, box: BoxScope) = with(box) {
    val p = e.project; val sel = e.selection; val piv = e.pivot(); val tool = e.tool; val ax = e.axis; val sm = if (e.snap) e.snapStep else 0f; val sr = if (e.snap) 15f else 0f; val g = e.grid; val c = e.collisionsVisible; val m = e.showMarkers; val w = e.wire; val rt = e.retro; val f = e.faces; val pc = e.piece; val gd = e.guides; val pl = e.play
    var view by remember { mutableStateOf<Scene3DView?>(null) }; var views by remember { mutableStateOf(false) }; var preset by remember { mutableStateOf(ViewPreset.PERSPECTIVE) }
    AndroidView({ ctx -> Scene3DView(ctx, e).also { v -> val old = App.view3d; if (old != null) { v.camera.target = old.camera.target; v.camera.yaw = old.camera.yaw; v.camera.pitch = old.camera.pitch; v.camera.dist = old.camera.dist } else v.frame(e.session.project.sceneBounds()); view = v; App.view3d = v } }, Modifier.fillMaxSize(), update = { it.update(p, sel, piv, tool, ax, sm, sr, g, c, m, w, rt, f, pc != null, gd); it.setPlay(pl) })
    if (pl != null) PlayHud(e, box) else {
    Column(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .7f))) {
        FullBtn()
        if (!App.mapOnly) {
        ToolBtn(R.drawable.ic_frame, "Centrar en la selección", showLabel = false) { view?.frame(SceneOps.bounds(e.project, e.selection) ?: e.project.sceneBounds()) }
        Box { ToolBtn(R.drawable.ic_camera, "Vistas", showLabel = false) { views = true }
            DropdownMenu(views, { views = false }) { for (v in ViewPreset.entries) DropdownMenuItem({ Text("Vista ${v.label.lowercase()}", color = if (v == preset) Ui.accent else Ui.text) }, { views = false; preset = v; view?.setPreset(v) })
                DropdownMenuItem({ Text("Girar a la izquierda") }, { view?.change { orbit(-45f, 0f) } }); DropdownMenuItem({ Text("Girar a la derecha") }, { view?.change { orbit(45f, 0f) } })
                DropdownMenuItem({ Text(if (e.wire) "Ver superficies" else "Ver alambre") }, { views = false; e.wire = !e.wire }); DropdownMenuItem({ Text(if (e.retro) "Quitar efectos de época" else "Ver efectos de época") }, { views = false; e.retro = !e.retro })
                DropdownMenuItem({ Text(if (e.showCollisions) "Colisiones: solo al editarlas" else "Colisiones: ver siempre") }, { views = false; e.showCollisions = !e.showCollisions }); DropdownMenuItem({ Text(if (e.showMarkers) "Ocultar elementos de juego" else "Mostrar elementos de juego") }, { views = false; e.showMarkers = !e.showMarkers })
                DropdownMenuItem({ Text("Acercar") }, { view?.change { zoom(1.25f) } }); DropdownMenuItem({ Text("Alejar") }, { view?.change { zoom(.8f) } }); DropdownMenuItem({ Text(if (e.zoomButtons) "Ocultar botones de zoom" else "Mostrar botones de zoom") }, { views = false; e.zoomButtons = !e.zoomButtons })
                DropdownMenuItem({ Text(if (e.grid) "Ocultar cuadrícula" else "Mostrar cuadrícula") }, { views = false; e.grid = !e.grid }); DropdownMenuItem({ Text(if (e.flyPad) "Ocultar flechas de vuelo" else "Vuelo: mostrar flechas") }, { views = false; e.flyPad = !e.flyPad }) } }
        if (e.zoomButtons) { ToolBtn(R.drawable.ic_plus, "Acercar", showLabel = false) { view?.change { zoom(1.25f) } }; ToolBtn(R.drawable.ic_minus, "Alejar", showLabel = false) { view?.change { zoom(.8f) } } } } }
    if (e.flyPad) FlyPad(Modifier.align(Alignment.BottomStart).padding(8.dp)) { a, b, h -> view?.let { v -> val k = v.camera.dist * .012f; v.change { fly(a * k, b * k, h * k) } } }
    // Solo aparece mientras se colocan piezas.
    if (pc != null) Row(Modifier.align(Alignment.BottomCenter).padding(6.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .9f)).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.widthIn(max = 190.dp)) { OneLine(pc.label, color = Ui.accent, size = 13); Label(if (pc.stretches) "Tocá, o arrastrá para darle tamaño" else "Tocá el lugar", size = 10) }
        if (pc !is Piece.RoomBox) ToolBtn(R.drawable.ic_rotate, "Girar 90° la próxima", e.pieceRot != 0f, showLabel = false) { e.pieceRot = (e.pieceRot + 90f) % 360f }
        ToolBtn(R.drawable.ic_frame, "Colocar en el centro de la vista", showLabel = false) { e.placeAtCenter() }; ToolBtn(R.drawable.ic_check, "Listo", showLabel = false) { e.drop() } }
    if (sel.isNotEmpty()) { val o = e.selectedObjects; Label(if (o.size == 1) "${o[0].name}, ${p.meshOf(o[0])?.triCount ?: 0} tri" else if (o.size > 1) "${o.size} objetos" else p.collisions.firstOrNull { it.id in sel }?.name ?: p.markers.firstOrNull { it.id in sel }?.name ?: "", Ui.text, 12, Modifier.align(Alignment.TopStart).padding(6.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .85f)).padding(horizontal = 8.dp, vertical = 4.dp)) }
    e.menuAt?.let { (x, y) -> Box(Modifier.offset { IntOffset(x.toInt(), y.toInt()) }) { DropdownMenu(true, { e.menuAt = null }) { @Composable fun opt(t: String, danger: Boolean = false, f: () -> Unit) = DropdownMenuItem({ Text(t, color = if (danger) Ui.danger else Ui.text) }, { e.menuAt = null; f() })
        if (sel.isEmpty()) { opt("Seleccionar todo") { e.session.select(e.project.objects.filter { o -> !e.project.isLocked(o) && e.project.isVisible(o) }.map { o -> o.id }.toSet()) }; opt("Agregar pieza") { e.panel = Panel.BUILD } }
        else { opt("Propiedades") { e.panel = Panel.PROPS }; opt("Duplicar") { e.duplicate() }; opt("Apoyar sobre lo de abajo") { e.edit("Apoyar") { q -> SceneOps.drop(q, sel) } }; opt("Agrupar") { e.group() }; opt("Desagrupar") { e.ungroup() }; opt("Ocultar") { e.edit("Ocultar", emptySet()) { q -> ObjectOps.update(q, sel) { o -> o.copy(visible = false) } } }; opt("Bloquear") { e.edit("Bloquear", emptySet()) { q -> ObjectOps.update(q, sel) { o -> o.copy(locked = true) } } }; opt("Quitar selección") { e.session.select(emptySet()) }; opt("Eliminar", true) { e.delete() } } } } }
    }
}

/** Vida, avisos y salida. Los círculos solo señalan dónde tocar: el visor lee los dedos directamente. */
@Composable private fun PlayHud(e: EditorState, box: BoxScope) = with(box) { val d = LocalDensity.current.density; val stick = e.playStick; val line = Ui.text.copy(alpha = .45f)
    @Composable fun ring(cx: Float, cy: Float, r: Float, fill: Color) = Box(Modifier.offset { IntOffset((cx - r).toInt(), (cy - r).toInt()) }.size((r * 2 / d).dp).clip(ROUND).background(fill).border(1.dp, line, ROUND))
    if (stick != null) { val r = 52 * d; val dx = stick[2] - stick[0]; val dy = stick[3] - stick[1]; val l = kotlin.math.hypot(dx, dy); val k = if (l > r) r / l else 1f; ring(stick[0], stick[1], r, Color.Transparent); ring(stick[0] + dx * k, stick[1] + dy * k, 22 * d, line) }
    else Column(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 38.dp).size(80.dp).clip(ROUND).border(1.dp, line, ROUND), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Text("Caminar", color = Ui.text, fontSize = 12.sp) }
    Column(Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 44.dp).size(68.dp).clip(ROUND).border(1.dp, line, ROUND), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Text("Saltar", color = Ui.text, fontSize = 12.sp) }
    Row(Modifier.align(Alignment.TopStart).padding(6.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .7f)).padding(horizontal = 10.dp, vertical = 6.dp)) { Text("Vida ${e.playHp}", color = if (e.playHp < 35) Ui.danger else Ui.text, fontSize = 14.sp) }
    Column(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .7f))) { ToolBtn(R.drawable.ic_close, "Terminar la prueba", showLabel = false) { e.stopPlay() }; ToolBtn(R.drawable.ic_undo, "Volver al inicio", showLabel = false) { e.play?.respawn("Volviste al inicio") } }
    e.playMsg?.let { Text(it, Modifier.align(Alignment.TopCenter).padding(top = 48.dp, start = 60.dp, end = 60.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .85f)).padding(horizontal = 12.dp, vertical = 7.dp), color = Ui.text, fontSize = 13.sp) }
}
private val ROUND = RoundedCornerShape(100.dp)

@Composable private fun FlyPad(m: Modifier, go: (Float, Float, Float) -> Unit) = Column(m.clip(Ui.shape).background(Ui.panel.copy(alpha = .85f)).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Row { Hold(R.drawable.ic_down, "Bajar") { go(0f, 0f, -1f) }; Hold(R.drawable.ic_up, "Avanzar") { go(1f, 0f, 0f) }; Hold(R.drawable.ic_up, "Subir") { go(0f, 0f, 1f) } }
    Row { Hold(R.drawable.ic_left, "Izquierda") { go(0f, -1f, 0f) }; Hold(R.drawable.ic_down, "Retroceder") { go(-1f, 0f, 0f) }; Hold(R.drawable.ic_right, "Derecha") { go(0f, 1f, 0f) } }
}
/** Botón que repite la acción mientras se mantiene apretado. */
@Composable private fun Hold(icon: Int, label: String, act: () -> Unit) { var down by remember { mutableStateOf(false) }; val run by rememberUpdatedState(act)
    LaunchedEffect(down) { while (down) { withFrameNanos { }; run() } }
    Column(Modifier.size(56.dp, 44.dp).clip(Ui.shape).background(if (down) Ui.accent else Color.Transparent).pointerInput(Unit) { detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Ico(icon, label, if (down) Ui.onAccent else Ui.text); Text(label, color = if (down) Ui.onAccent else Ui.muted, fontSize = 10.sp) } }

// ---------------- Importar y exportar ----------------

@Composable private fun ImportDialog(e: EditorState, onClose: () -> Unit) {
    var gen by remember { mutableStateOf(if (e.project.platform == Platform.PS2) Gen.PS2 else Gen.PS1) }; var fit by remember { mutableStateOf(false) }; val at = remember { e.insertAt() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) { onClose(); importFiles(e, uris, gen, fit, at) } }
    AlertDialog(onClose, { TextButton({ pick.launch(arrayOf("*/*")) }) { Text("Elegir archivos") } }, dismissButton = { TextButton(onClose) { Text("Cancelar") } }, title = { Text("Importar") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
        Label("Modelos: OBJ con su MTL y texturas, glTF, GLB y TMD de PS1.\nImágenes: PNG, JPG, BMP y TIM de PS1.\nMapas completos: otro proyecto .mcproj, o un ZIP con los archivos.\nElegí todos los archivos relacionados a la vez.", Ui.text, 13)
        Section("Los recursos son de"); Chips(Gen.entries, gen, { if (it == Gen.PS1) "PS1" else "PS2 u otro" }, { if (it == Gen.PS1) Ui.ps1 else Ui.ps2 }) { gen = it }; Toggle("Ajustar modelos muy grandes o muy chicos", fit) { fit = it }
        Label("Los mapas de juegos comerciales usan formatos propios que esta aplicación no puede leer directamente. Extraelos antes a OBJ o GLB.") } })
}

private fun importFiles(e: EditorState, uris: List<android.net.Uri>, gen: Gen, fit: Boolean, at: Vec3) {
    val max = App.maxImport
    App.run("Importando", {
        val files = com.mapcreator.importers.Importers.expand(App.read(uris)); val I = com.mapcreator.importers.Importers; val warn = ArrayList<String>(); val scenes = ArrayList<Pair<Project, Boolean>>()
        for ((n, b) in files) if (I.ext(n) == ProjectFile.EXT) scenes.add(ProjectFile.read(b) to true)
        val model = files.keys.any { I.ext(it) in I.MODEL_EXT }
        if (model) { val r = I.models(files, gen, App.decoder); warn.addAll(r.warnings); scenes.add(r.scene to false) }
        val imgs = if (model) emptyList() else files.filterKeys { I.ext(it) in I.IMAGE_EXT }.map { (n, b) -> I.image(n, b, gen, App.decoder) }
        if (scenes.isEmpty() && imgs.isEmpty()) throw com.mapcreator.importers.ImportException("Ninguno de los archivos elegidos tiene un formato admitido")
        fun lim(t: TextureAsset): TextureAsset { val i = t.image; val k = maxOf(i.w, i.h); if (k <= max) return t; warn.add("«${t.name}» se redujo de ${i.w}×${i.h} para respetar el máximo de $max px"); return t.copy(image = com.mapcreator.textures.TexOps.smooth(i, maxOf(1, i.w * max / k), maxOf(1, i.h * max / k))) }
        val ready = scenes.map { (s, whole) -> var q = s.copy(textures = s.textures.map { lim(it) }); if (!whole) q.sceneBounds()?.let { b -> val big = maxOf(b.size.x, b.size.y, b.size.z); val k = if (fit && (big > 60f || big < .2f) && big > 0f) 4f / big else 1f; if (k != 1f) warn.add("El modelo medía ${fmt(big, 2)} m y se ajustó a 4 m"); q = q.copy(objects = q.objects.map { o -> o.copy(scale = Vec3(k, k, k), pos = Vec3(-b.center.x, -b.min.y, -b.center.z) * k) }) }; q to whole }
        Triple(ready, imgs.map { lim(it) }, warn)
    }) { (scenes, imgs, warn) ->
        val ids = LinkedHashSet<String>()
        e.edit("Importar") { p0 -> var p = p0; for ((s, whole) in scenes) { val multi = s.objects.size > 1 && !whole; val (q, n) = ObjectOps.merge(p, s, if (whole) Vec3.ZERO else at, if (whole) null else e.layer, s.name); p = if (multi) ObjectOps.group(q, n, s.name).first else q; ids.addAll(n) }; p.copy(textures = p.textures + imgs) }
        if (ids.isNotEmpty()) { e.mode2d = false; e.session.select(ids); App.view3d?.frame(SceneOps.bounds(e.session.project, ids)) } else if (imgs.isNotEmpty()) e.panel = Panel.TEXTURES
        val s = "Se agregaron ${ids.size} objetos y ${scenes.sumOf { it.first.textures.size } + imgs.size} texturas"; if (warn.isEmpty()) App.say(s) else App.report = "Importación" to listOf(s) + warn.distinct()
    }
}

@Composable private fun ExportDialog(e: EditorState, onClose: () -> Unit) {
    val p = e.project; var fmtImg by remember { mutableStateOf(ImageFormat.PNG) }; var hidden by remember { mutableStateOf(false) }; var ps1u by remember { mutableStateOf(Ps1Exporter.UNITS) }; var ps2u by remember { mutableStateOf(1f) }; var only by remember { mutableStateOf(false) }
    var bytes by remember { mutableStateOf<ByteArray?>(null) }; var warns by remember { mutableStateOf<List<String>>(emptyList()) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> val b = bytes; bytes = null; if (u != null && b != null) { onClose(); App.write(u, b); if (warns.isNotEmpty()) App.report = "Avisos de la exportación" to warns } }
    var level by remember { mutableStateOf<OptLevel?>(null) }; var opt by remember { mutableStateOf<OptResult?>(null) }
    fun choose(l: OptLevel?) { level = l; opt = null; if (l != null) App.run("Optimizando una copia", { Optimizer.run(p, l) }) { opt = it } }
    fun go(x: MapExporter) { val sel = e.selectedObjectIds; val lv = if (x.id == "map2d") null else level; val ready = opt; val base = ExportOptions(fmtImg, hidden, when (x.id) { "ps1" -> ps1u.coerceIn(1f, 4096f); "ps2" -> ps2u.coerceIn(.001f, 10000f); else -> null })
        App.run("Exportando ${x.title}", { val q = if (only && sel.isNotEmpty()) p.copy(objects = p.objects.filter { it.id in sel }, collisions = p.collisions.filter { it.objectId in sel }) else p; if (x.id != "map2d" && Bake.objects(q, base).isEmpty()) throw IllegalStateException("No hay objetos 3D para exportar. Si trabajaste en 2D, convertí el mapa a 3D desde el panel Mapa o usá la exportación Mapa 2D"); val o = if (lv == null) base else base.copy(source = q, tile = lv.tile); val z = if (lv == null) q else if (q === p && ready?.level == lv) ready.project else Optimizer.run(q, lv).project; val r = x.export(z, o)
            val single = r.files.size == 1; val b = if (single) r.files.values.first() else ByteArrayOutputStream().also { bo -> ZipOutputStream(bo).use { z -> for ((n, d) in r.files) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } } }.toByteArray(); Triple(b, "${fileName(p.name)} ${x.id}." + if (single) r.files.keys.first().substringAfterLast('.') else "zip", r.warnings) }) { (b, n, w) -> bytes = b; warns = w; save.launch(n) } }
    AlertDialog(onClose, { TextButton(onClose) { Text("Cerrar") } }, title = { Text("Exportar") }, text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
        Label("Optimizar"); Chips(listOf<OptLevel?>(null) + OptLevel.entries, level, { it?.label ?: "No" }) { choose(it) }
        Label(level?.hint ?: "Prepara una copia más liviana al exportar. Tu mapa no cambia."); opt?.let { r -> Gap(4); for (l in r.lines) Label(l); Gap(4); Btn("Recorrer optimizado") { onClose(); e.startPlay(r.project) } }; Gap()
        Label("Imágenes"); Chips(ImageFormat.entries, fmtImg, { it.name }) { fmtImg = it }; Toggle("Incluir objetos ocultos", hidden) { hidden = it }; if (e.selectedObjectIds.isNotEmpty()) Toggle("Solo la selección", only) { only = it }
        for (x in ExporterRegistry.forPlatform(p.platform)) { Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Ui.shape).background(Ui.raised).padding(10.dp)) { Text(x.title, color = Ui.text, fontSize = 15.sp); Label(x.description); if (x.id == "ps1") NumField("Unidades por metro", ps1u, step = 16f, dec = 0) { ps1u = it }; if (x.id == "ps2") NumField("Unidades por metro", ps2u) { ps2u = it }
            Gap(4); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Btn("Exportar", primary = true) { go(x) }; if (x is ConsoleExporter) Btn("Revisar") { App.report = "Revisión para ${x.gen.name}" to Validator.check(opt?.project ?: p, x.gen).map { i -> (when (i.severity) { Severity.ERROR -> "Error: "; Severity.WARNING -> "Aviso: "; else -> "" }) + i.text } } } } }
        Label("CONTRAATAQUE es el único que genera un mapa listo para un juego: el tuyo. El resto es para tu propio motor o para editores 3D, porque cada juego usa su propio formato.") } })
}
