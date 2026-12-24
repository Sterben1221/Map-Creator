package com.mapcreator.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mapcreator.core.*
import com.mapcreator.exporters.*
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
    BackHandler { back() }
    val conf = LocalConfiguration.current; val land = conf.screenWidthDp > conf.screenHeightDp; val wide = conf.screenWidthDp >= 1000
    Column(Modifier.fillMaxSize()) {
        TopBar(e, land, { back() }, { saveAs = true }, { importing = true }) { exporting = true }
        if (land) Row(Modifier.weight(1f)) {
            Tabs(e, true)
            // En tabletas la lista de objetos queda siempre a la vista además del panel activo.
            if (wide && !e.mode2d && e.panel != Panel.OBJECTS) Column(Modifier.width(250.dp).fillMaxHeight().background(Ui.panel)) { ObjectsPanel(e) }
            Column(Modifier.weight(1f)) { Viewport(e, Modifier.weight(1f)); ToolStrip(e) }
            e.panel?.let { p -> Column(Modifier.width(320.dp).fillMaxHeight().background(Ui.panel)) { PanelContent(e, p) } }
        } else {
            Viewport(e, Modifier.weight(1f)); ToolStrip(e)
            e.panel?.let { p -> Column(Modifier.fillMaxWidth().height((conf.screenHeightDp * .38f).dp).background(Ui.panel)) { PanelContent(e, p) } }
            Tabs(e, false)
        }
    }
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ leaving = false; App.save { App.closeEditor(false) } }) { Text("Guardar y salir") } }, dismissButton = { TextButton({ leaving = false; App.closeEditor(true) }) { Text("Salir sin guardar", color = Ui.danger) } }, title = { Text("Hay cambios sin guardar") }, text = { Text("Si salís sin guardar, se pierde lo que hiciste desde el último guardado.") })
    if (saveAs) NameDialog("Guardar como", "${e.project.name} 2", "Guardar copia", { saveAs = false }) { App.saveAs(it) }
    if (importing) ImportDialog(e) { importing = false }
    if (exporting) ExportDialog(e) { exporting = false }
}

@Composable private fun TopBar(e: EditorState, land: Boolean, back: () -> Unit, saveAs: () -> Unit, import: () -> Unit, export: () -> Unit) {
    var more by remember { mutableStateOf(false) }; val p = e.project
    Column(Modifier.fillMaxWidth().background(Ui.panel)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolBtn(R.drawable.ic_back, "Volver al inicio", showLabel = false, onClick = back)
            if (land) ModeChips(e)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) { OneLine(p.name + if (e.dirty) " *" else "", size = 14); Label("${p.triCount} de ${p.settings.triBudget} triángulos", if (p.triCount > p.settings.triBudget) Ui.danger else Ui.muted, 11) }
            ToolBtn(R.drawable.ic_undo, "Deshacer", enabled = e.canUndo, showLabel = false) { e.undo() }; ToolBtn(R.drawable.ic_redo, "Rehacer", enabled = e.canRedo, showLabel = false) { e.redo() }; ToolBtn(R.drawable.ic_save, "Guardar", showLabel = false) { App.save() }
            if (land) { ToolBtn(R.drawable.ic_import, "Importar", showLabel = false, onClick = import); ToolBtn(R.drawable.ic_export, "Exportar", showLabel = false, onClick = export) }
            Box { ToolBtn(R.drawable.ic_more, "Más acciones", showLabel = false) { more = true }
                DropdownMenu(more, { more = false }) { DropdownMenuItem({ Text("Importar") }, { more = false; import() }); DropdownMenuItem({ Text("Exportar") }, { more = false; export() }); DropdownMenuItem({ Text("Guardar como") }, { more = false; saveAs() }); DropdownMenuItem({ Text("Mi biblioteca") }, { more = false; App.screen = Screen.LIBRARY }); DropdownMenuItem({ Text("Ayuda") }, { more = false; App.screen = Screen.HELP }) } }
        }
        if (!land) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { ModeChips(e); Chip("Importar", false, onClick = import); Spacer(Modifier.width(6.dp)); Chip("Exportar", false, onClick = export) }
    }
}

/** Selector 2D / 3D y plataforma de destino. */
@Composable private fun ModeChips(e: EditorState) { var plat by remember { mutableStateOf(false) }; val p = e.project
    Chip("2D", e.mode2d) { e.mode2d = true; if (e.panel?.in2d != true) e.panel = Panel.TILES }; Spacer(Modifier.width(4.dp)); Chip("3D", !e.mode2d) { e.mode2d = false; if (e.panel?.in3d != true) e.panel = Panel.BUILD }; Spacer(Modifier.width(6.dp))
    Box { Chip(p.platform.short, false, when (p.platform) { Platform.PS1 -> Ui.ps1; Platform.PS2 -> Ui.ps2; else -> Ui.accent }) { plat = true }
        DropdownMenu(plat, { plat = false }) { for (x in Platform.entries) DropdownMenuItem({ Text(x.label, color = if (x == p.platform) Ui.accent else Ui.text) }, { plat = false; e.edit("Cambiar plataforma") { q -> val d = SceneSettings.forPlatform(x); q.copy(platform = x, settings = q.settings.copy(snapVertices = d.snapVertices, affineTextures = d.affineTextures, lowRes = d.lowRes, dither = d.dither, triBudget = d.triBudget)) } }) } }
    Spacer(Modifier.width(6.dp)) }

@Composable private fun Tabs(e: EditorState, vertical: Boolean) {
    val l = Panel.entries.filter { if (e.mode2d) it.in2d else it.in3d }
    if (vertical) Column(Modifier.width(76.dp).fillMaxHeight().background(Ui.bg).verticalScroll(rememberScrollState())) { for (p in l) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ToolBtn(p.icon, p.label, e.panel == p) { e.panel = if (e.panel == p) null else p } } }
    else Row(Modifier.fillMaxWidth().background(Ui.bg).horizontalScroll(rememberScrollState()).padding(2.dp)) { for (p in l) ToolBtn(p.icon, p.label, e.panel == p) { e.panel = if (e.panel == p) null else p } }
}

@Composable private fun ToolStrip(e: EditorState) = Row(Modifier.fillMaxWidth().background(Ui.panel).horizontalScroll(rememberScrollState()).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    if (e.mode2d) {
        for ((t, i) in listOf(Tool2D.PAINT to R.drawable.ic_brush, Tool2D.ERASE to R.drawable.ic_eraser, Tool2D.RECT to R.drawable.ic_rect, Tool2D.FILL to R.drawable.ic_fill, Tool2D.PICK to R.drawable.ic_pick, Tool2D.SELECT to R.drawable.ic_marquee, Tool2D.PAN to R.drawable.ic_move)) ToolBtn(i, t.label, e.tool2 == t) { e.tool2 = t }
        Sep(); ToolBtn(R.drawable.ic_copy, "Copiar", enabled = e.region != null) { e.copyRegion(false) }; ToolBtn(R.drawable.ic_close, "Cortar", enabled = e.region != null) { e.copyRegion(true) }; ToolBtn(R.drawable.ic_paste, "Pegar", e.tool2 == Tool2D.PASTE, e.clip != null) { e.tool2 = Tool2D.PASTE }; ToolBtn(R.drawable.ic_copy, "Duplicar", enabled = e.region != null) { e.duplicateRegion() }
    } else {
        for ((t, i) in listOf(Tool3D.SELECT to R.drawable.ic_select, Tool3D.MOVE to R.drawable.ic_move, Tool3D.ROTATE to R.drawable.ic_rotate, Tool3D.SCALE to R.drawable.ic_scale)) ToolBtn(i, t.label, e.tool == t) { e.chooseTool(t) }
        Sep(); for (a in 0..2) AxisBtn("XYZ"[a].toString(), e.axis == a, Color(SceneRenderer.AXIS[a])) { e.axis = if (e.axis == a) -1 else a }
        ToolBtn(R.drawable.ic_minus, "Paso −", enabled = e.selection.isNotEmpty(), showLabel = false) { e.step(-1) }; ToolBtn(R.drawable.ic_plus, "Paso +", enabled = e.selection.isNotEmpty(), showLabel = false) { e.step(1) }
        Sep(); ToolBtn(R.drawable.ic_marquee, "Varios", e.multi) { e.multi = !e.multi }; ToolBtn(R.drawable.ic_copy, "Duplicar", enabled = e.selection.isNotEmpty()) { e.duplicate() }; ToolBtn(R.drawable.ic_trash, "Eliminar", enabled = e.selection.isNotEmpty()) { e.delete() }; ToolBtn(R.drawable.ic_magnet, "Ajustar", e.snap) { e.snap = !e.snap }
        Sep(); ToolBtn(R.drawable.ic_vertex, "Vértices", e.tool == Tool3D.VERTEX) { e.chooseTool(Tool3D.VERTEX) }; ToolBtn(R.drawable.ic_face, "Caras", e.tool == Tool3D.FACE) { e.chooseTool(Tool3D.FACE) }; ToolBtn(R.drawable.ic_sculpt, "Esculpir", e.tool == Tool3D.SCULPT) { e.chooseTool(Tool3D.SCULPT) }
    }
}
@Composable private fun Sep() = Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(30.dp).background(Ui.line))
@Composable private fun AxisBtn(l: String, on: Boolean, c: Color, onClick: () -> Unit) = Box(Modifier.padding(2.dp)) { Chip(l, on, c, onClick) }

@Composable private fun Viewport(e: EditorState, modifier: Modifier) = Box(modifier.fillMaxWidth()) {
    if (e.mode2d) {
        val p = e.project; val t = e.tool2; val l = e.layer2; val g = e.grid2; val c = e.showCol2 || e.panel == Panel.COLLISION; val r = e.region?.let { intArrayOf(it.x0, it.y0, it.x1, it.y1) }; val cl = e.clip?.let { it.w to it.h }; var view by remember { mutableStateOf<Map2DView?>(null) }
        AndroidView({ ctx -> Map2DView(ctx, e).also { view = it } }, Modifier.fillMaxSize(), update = { it.update(p, t, l, g, c, r, cl) })
        Column(Modifier.align(Alignment.CenterEnd).padding(4.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .85f))) { ToolBtn(R.drawable.ic_plus, "Acercar", showLabel = false) { view?.zoom(1.3f) }; ToolBtn(R.drawable.ic_minus, "Alejar", showLabel = false) { view?.zoom(1 / 1.3f) }; ToolBtn(R.drawable.ic_frame, "Ver todo", showLabel = false) { view?.fit() }; ToolBtn(R.drawable.ic_grid, "Cuadrícula", e.grid2, showLabel = false) { e.grid2 = !e.grid2 } }
    } else View3D(e, this)
}

@Composable private fun View3D(e: EditorState, box: BoxScope) = with(box) {
    val p = e.project; val sel = e.selection; val piv = e.pivot(); val tool = e.tool; val ax = e.axis; val sm = if (e.snap) e.snapStep else 0f; val sr = if (e.snap) 15f else 0f; val g = e.grid; val c = e.showCollisions; val m = e.showMarkers; val w = e.wire; val rt = e.retro; val f = e.faces
    var view by remember { mutableStateOf<Scene3DView?>(null) }; var views by remember { mutableStateOf(false) }; var preset by remember { mutableStateOf(ViewPreset.PERSPECTIVE) }
    AndroidView({ ctx -> Scene3DView(ctx, e).also { v -> val old = App.view3d; if (old != null) { v.camera.target = old.camera.target; v.camera.yaw = old.camera.yaw; v.camera.pitch = old.camera.pitch; v.camera.dist = old.camera.dist } else e.session.project.sceneBounds()?.let { b -> v.camera.frame(b) }; view = v; App.view3d = v } }, Modifier.fillMaxSize(), update = { it.update(p, sel, piv, tool, ax, sm, sr, g, c, m, w, rt, f) })
    Column(Modifier.align(Alignment.CenterEnd).padding(4.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .85f))) {
        Box { ToolBtn(R.drawable.ic_camera, "Vistas", showLabel = false) { views = true }
            DropdownMenu(views, { views = false }) { for (v in ViewPreset.entries) DropdownMenuItem({ Text("Vista ${v.label.lowercase()}", color = if (v == preset) Ui.accent else Ui.text) }, { views = false; preset = v; view?.setPreset(v) })
                DropdownMenuItem({ Text("Girar a la izquierda") }, { view?.change { orbit(-45f, 0f) } }); DropdownMenuItem({ Text("Girar a la derecha") }, { view?.change { orbit(45f, 0f) } })
                DropdownMenuItem({ Text(if (e.wire) "Ver superficies" else "Ver alambre") }, { views = false; e.wire = !e.wire }); DropdownMenuItem({ Text(if (e.retro) "Quitar efectos de época" else "Ver efectos de época") }, { views = false; e.retro = !e.retro })
                DropdownMenuItem({ Text(if (e.showCollisions) "Ocultar colisiones" else "Mostrar colisiones") }, { views = false; e.showCollisions = !e.showCollisions }); DropdownMenuItem({ Text(if (e.showMarkers) "Ocultar elementos de juego" else "Mostrar elementos de juego") }, { views = false; e.showMarkers = !e.showMarkers }) } }
        ToolBtn(R.drawable.ic_plus, "Acercar", showLabel = false) { view?.change { zoom(1.25f) } }; ToolBtn(R.drawable.ic_minus, "Alejar", showLabel = false) { view?.change { zoom(.8f) } }
        ToolBtn(R.drawable.ic_frame, "Centrar en la selección", showLabel = false) { view?.frame(SceneOps.bounds(e.project, e.selection) ?: e.project.sceneBounds()) }; ToolBtn(R.drawable.ic_grid, "Cuadrícula", e.grid, showLabel = false) { e.grid = !e.grid }; ToolBtn(R.drawable.ic_joystick, "Vuelo", e.flyPad, showLabel = false) { e.flyPad = !e.flyPad } }
    if (e.flyPad) FlyPad(Modifier.align(Alignment.BottomStart).padding(8.dp)) { a, b, h -> view?.let { v -> val k = v.camera.dist * .012f; v.change { fly(a * k, b * k, h * k) } } }
    if (sel.isNotEmpty()) { val o = e.selectedObjects; Label(if (o.size == 1) "${o[0].name}, ${p.meshOf(o[0])?.triCount ?: 0} tri" else if (o.size > 1) "${o.size} objetos" else p.collisions.firstOrNull { it.id in sel }?.name ?: p.markers.firstOrNull { it.id in sel }?.name ?: "", Ui.text, 12, Modifier.align(Alignment.TopStart).padding(6.dp).clip(Ui.shape).background(Ui.panel.copy(alpha = .85f)).padding(horizontal = 8.dp, vertical = 4.dp)) }
    e.menuAt?.let { (x, y) -> Box(Modifier.offset { IntOffset(x.toInt(), y.toInt()) }) { DropdownMenu(true, { e.menuAt = null }) { @Composable fun opt(t: String, danger: Boolean = false, f: () -> Unit) = DropdownMenuItem({ Text(t, color = if (danger) Ui.danger else Ui.text) }, { e.menuAt = null; f() })
        if (sel.isEmpty()) { opt("Seleccionar todo") { e.session.select(e.project.objects.filter { o -> !e.project.isLocked(o) && e.project.isVisible(o) }.map { o -> o.id }.toSet()) }; opt("Agregar pieza") { e.panel = Panel.BUILD } }
        else { opt("Propiedades") { e.panel = Panel.PROPS }; opt("Duplicar") { e.duplicate() }; opt("Apoyar sobre lo de abajo") { e.edit("Apoyar") { q -> SceneOps.drop(q, sel) } }; opt("Agrupar") { e.group() }; opt("Desagrupar") { e.ungroup() }; opt("Ocultar") { e.edit("Ocultar", emptySet()) { q -> ObjectOps.update(q, sel) { o -> o.copy(visible = false) } } }; opt("Bloquear") { e.edit("Bloquear", emptySet()) { q -> ObjectOps.update(q, sel) { o -> o.copy(locked = true) } } }; opt("Quitar selección") { e.session.select(emptySet()) }; opt("Eliminar", true) { e.delete() } } } } }
}

@Composable private fun FlyPad(m: Modifier, go: (Float, Float, Float) -> Unit) = Column(m.clip(Ui.shape).background(Ui.panel.copy(alpha = .85f)).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Row { Hold(R.drawable.ic_down, "Bajar") { go(0f, 0f, -1f) }; Hold(R.drawable.ic_up, "Avanzar") { go(1f, 0f, 0f) }; Hold(R.drawable.ic_up, "Subir") { go(0f, 0f, 1f) } }
    Row { Hold(R.drawable.ic_left, "Izquierda") { go(0f, -1f, 0f) }; Hold(R.drawable.ic_down, "Retroceder") { go(-1f, 0f, 0f) }; Hold(R.drawable.ic_right, "Derecha") { go(0f, 1f, 0f) } }
}
/** Botón que repite la acción mientras se mantiene apretado. */
@Composable private fun Hold(icon: Int, label: String, act: () -> Unit) { var down by remember { mutableStateOf(false) }; val run by rememberUpdatedState(act)
    LaunchedEffect(down) { while (down) { withFrameNanos { }; run() } }
    Column(Modifier.size(64.dp, 52.dp).clip(Ui.shape).background(if (down) Ui.accent else Color.Transparent).pointerInput(Unit) { detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Ico(icon, label, if (down) Ui.onAccent else Ui.text); Text(label, color = if (down) Ui.onAccent else Ui.muted, fontSize = 10.sp) } }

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
    fun go(x: MapExporter) { val sel = e.selectedObjectIds; val o = ExportOptions(fmtImg, hidden, when (x.id) { "ps1" -> ps1u.coerceIn(1f, 4096f); "ps2" -> ps2u.coerceIn(.001f, 10000f); else -> null })
        App.run("Exportando ${x.title}", { val q = if (only && sel.isNotEmpty()) p.copy(objects = p.objects.filter { it.id in sel }, collisions = p.collisions.filter { it.objectId in sel }) else p; if (x.id != "map2d" && Bake.objects(q, o).isEmpty()) throw IllegalStateException("No hay objetos 3D para exportar. Si trabajaste en 2D, convertí el mapa a 3D desde el panel Mapa o usá la exportación Mapa 2D"); val r = x.export(q, o)
            val single = r.files.size == 1; val b = if (single) r.files.values.first() else ByteArrayOutputStream().also { bo -> ZipOutputStream(bo).use { z -> for ((n, d) in r.files) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } } }.toByteArray(); Triple(b, "${fileName(p.name)} ${x.id}." + if (single) r.files.keys.first().substringAfterLast('.') else "zip", r.warnings) }) { (b, n, w) -> bytes = b; warns = w; save.launch(n) } }
    AlertDialog(onClose, { TextButton(onClose) { Text("Cerrar") } }, title = { Text("Exportar") }, text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
        Label("Imágenes"); Chips(ImageFormat.entries, fmtImg, { it.name }) { fmtImg = it }; Toggle("Incluir objetos ocultos", hidden) { hidden = it }; if (e.selectedObjectIds.isNotEmpty()) Toggle("Solo la selección", only) { only = it }
        for (x in ExporterRegistry.forPlatform(p.platform)) { Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Ui.shape).background(Ui.raised).padding(10.dp)) { Text(x.title, color = Ui.text, fontSize = 15.sp); Label(x.description); if (x.id == "ps1") NumField("Unidades por metro", ps1u, step = 16f, dec = 0) { ps1u = it }; if (x.id == "ps2") NumField("Unidades por metro", ps2u) { ps2u = it }
            Gap(4); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Btn("Exportar", primary = true) { go(x) }; if (x is ConsoleExporter) Btn("Revisar") { App.report = "Revisión para ${x.gen.name}" to Validator.check(p, x.gen).map { i -> (when (i.severity) { Severity.ERROR -> "Error: "; Severity.WARNING -> "Aviso: "; else -> "" }) + i.text } } } } }
        Label("Estos archivos son para tu propio motor o para editores 3D. No son mapas listos para juegos existentes: cada juego usa su propio formato.") } })
}
