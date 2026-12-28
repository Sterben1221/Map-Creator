package com.mapcreator.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapcreator.core.*
import com.mapcreator.objects.ObjectOps
import com.mapcreator.map.Piece
import com.mapcreator.projects.*
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable fun Root() = AppTheme {
    Surface(Modifier.fillMaxSize(), color = Ui.bg) { Box(Modifier.fillMaxSize()) {
        when (App.screen) { Screen.HOME -> HomeScreen(); Screen.EDITOR -> App.editor?.let { key(it) { EditorScreen(it) } } ?: HomeScreen(); Screen.TEXTURE -> App.editor?.let { key(it) { TextureScreen(it) } } ?: HomeScreen(); Screen.LIBRARY -> LibraryScreen(); Screen.SETTINGS -> SettingsScreen(); Screen.HELP -> HelpScreen() }
        App.message?.let { Text(it, Modifier.align(Alignment.TopCenter).padding(top = 64.dp, start = 24.dp, end = 24.dp).clip(Ui.shape).background(Ui.raised).border(1.dp, Ui.line, Ui.shape).padding(horizontal = 14.dp, vertical = 9.dp), color = Ui.text, fontSize = 13.sp) }
        App.busy?.let { Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xB3000000)).clickable { }, contentAlignment = Alignment.Center) { Column(Modifier.clip(Ui.shape).background(Ui.panel).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(color = Ui.accent); Gap(12); Text(it, color = Ui.text) } } }
        App.report?.let { (t, l) -> AlertDialog({ App.report = null }, { TextButton({ App.report = null }) { Text("Cerrar") } }, title = { Text(t) }, text = { Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) { for (x in l) Text(x, Modifier.padding(vertical = 3.dp), fontSize = 13.sp) } }) }
    } }
}

@Composable fun Header(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().background(Ui.panel).heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { ToolBtn(R.drawable.ic_back, "Volver", showLabel = false, onClick = onBack); OneLine(title, Modifier.weight(1f).padding(start = 4.dp), size = 17); actions() }

@Composable fun FileImage(f: File?, modifier: Modifier) { val b = remember(f?.path, f?.lastModified()) { f?.let { BitmapFactory.decodeFile(it.path) } }; if (b != null) Image(b.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop) else Box(modifier.background(Ui.raised), contentAlignment = Alignment.Center) { Ico(R.drawable.ic_frame, null, Ui.muted) } }

private fun platformColor(p: Platform) = when (p) { Platform.PS1 -> Ui.ps1; Platform.PS2 -> Ui.ps2; Platform.COMBINED -> Ui.accent }

@Composable fun HomeScreen() {
    var creating by remember { mutableStateOf(false) }; var action by remember { mutableStateOf<ProjectInfo?>(null) }; var rename by remember { mutableStateOf<ProjectInfo?>(null) }; var remove by remember { mutableStateOf<ProjectInfo?>(null) }; var recover by remember { mutableStateOf<ProjectInfo?>(null) }
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l -> if (l.isNotEmpty()) App.run("Importando proyecto", { App.read(l).values.map { App.store.import(it) } }) { r -> App.refresh(); if (r.size == 1) App.show(r[0]) } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> val b = bytes; if (u != null && b != null) App.write(u, b); bytes = null }
    fun openInfo(i: ProjectInfo) { if (i.recovery) recover = i else App.openProject(i.id, false) }
    val wide = LocalConfiguration.current.screenWidthDp >= 700
    val menu: @Composable (Modifier) -> Unit = { m -> Column(m.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("PS1 & PS2", color = Ui.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold); Text("MAP CREATOR", color = Ui.text, fontSize = 27.sp, fontWeight = FontWeight.Bold); Gap(4)
        Btn("Crear proyecto", Modifier.fillMaxWidth(), primary = true, icon = R.drawable.ic_add) { creating = true }
        Btn("Abrir o importar .mcproj", Modifier.fillMaxWidth(), icon = R.drawable.ic_folder) { open.launch(arrayOf("*/*")) }
        ButtonGrid(listOf(Triple("Biblioteca", R.drawable.ic_library, Screen.LIBRARY), Triple("Ajustes", R.drawable.ic_gear, Screen.SETTINGS), Triple("Ayuda", R.drawable.ic_help, Screen.HELP)), if (wide) 1 else 3) { (t, i, s), mm -> Btn(t, mm, icon = if (wide) i else null) { App.screen = s } } } }
    @Composable fun list(m: Modifier) = LazyColumn(m, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!wide) item { menu(Modifier) }
        item { Section("Proyectos recientes"); if (App.projects.isEmpty()) Label("Todavía no hay proyectos. Creá uno o importá un archivo .mcproj.") }
        items(App.projects, key = { it.id }) { i -> Row(Modifier.fillMaxWidth().clip(Ui.shape).background(Ui.panel).clickable { openInfo(i) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FileImage(i.thumb, Modifier.size(84.dp, 60.dp).clip(Ui.shape)); Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { OneLine(i.name, size = 16); Row(verticalAlignment = Alignment.CenterVertically) { Label(i.platform.short, platformColor(i.platform)); Label("  ${i.mapType.label}, ${i.triangles} triángulos") }; Label(if (i.recovery) "Tiene cambios sin guardar" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(i.modified)), if (i.recovery) Ui.accent else Ui.muted) }
            Box { ToolBtn(R.drawable.ic_more, "Opciones de ${i.name}", showLabel = false) { action = i }
                DropdownMenu(action?.id == i.id, { action = null }) {
                    DropdownMenuItem({ Text("Abrir") }, { action = null; openInfo(i) }); DropdownMenuItem({ Text("Renombrar") }, { action = null; rename = i }); DropdownMenuItem({ Text("Duplicar") }, { action = null; App.run("Duplicando", { App.store.duplicate(i.id) }) { App.refresh() } })
                    DropdownMenuItem({ Text("Exportar .mcproj") }, { action = null; App.run("Preparando archivo", { App.store.export(i.id) }) { b -> bytes = b; save.launch("${fileName(i.name)}.mcproj") } }); DropdownMenuItem({ Text("Eliminar", color = Ui.danger) }, { action = null; remove = i }) } } } }
    }
    if (wide) Row(Modifier.fillMaxSize()) { menu(Modifier.width(300.dp).fillMaxHeight().background(Ui.panel).verticalScroll(rememberScrollState())); list(Modifier.weight(1f)) } else list(Modifier.fillMaxSize())
    if (creating) NewProjectDialog { creating = false }
    rename?.let { i -> NameDialog("Renombrar proyecto", i.name, "Guardar", { rename = null }) { n -> App.run("Renombrando", { App.store.rename(i.id, n) }) { App.refresh() } } }
    remove?.let { i -> ConfirmDialog("Eliminar «${i.name}»", "Se borra del teléfono con todos sus recursos. No se puede deshacer.", "Eliminar", { remove = null }) { App.run("Eliminando", { App.store.delete(i.id) }) { App.refresh() } } }
    recover?.let { i -> AlertDialog({ recover = null }, { TextButton({ recover = null; App.openProject(i.id, true) }) { Text("Recuperar cambios") } }, dismissButton = { TextButton({ recover = null; App.run("Abriendo", { App.store.discardRecovery(i.id) }) { App.openProject(i.id, false) } }) { Text("Abrir lo guardado") } }, title = { Text("Hay cambios sin guardar") }, text = { Text("«${i.name}» se cerró antes de guardar. Podés recuperar la copia automática o abrir la última versión guardada; en ese caso la copia se descarta.") }) }
}

fun fileName(s: String) = s.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "proyecto" }

@Composable fun NewProjectDialog(onClose: () -> Unit) {
    var name by remember { mutableStateOf("Mi mapa") }; var pl by remember { mutableStateOf(Platform.PS2) }; var type by remember { mutableStateOf(MapType.MAP_3D) }; var w by remember { mutableStateOf(24f) }; var h by remember { mutableStateOf(24f) }
    AlertDialog(onClose, { TextButton({ onClose(); App.create(name.trim(), pl, type, w.toInt().coerceIn(1, TileMap.MAX), h.toInt().coerceIn(1, TileMap.MAX)) }, enabled = name.isNotBlank()) { Text("Crear proyecto") } }, dismissButton = { TextButton(onClose) { Text("Cancelar") } }, title = { Text("Proyecto nuevo") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { TextBox("Nombre", name) { name = it }; Section("Plataforma de destino"); Chips(Platform.entries, pl, { it.short }, { platformColor(it) }) { pl = it }
            Label(when (pl) { Platform.PS1 -> "Pocos polígonos, texturas con paleta y vista previa con efectos de época."; Platform.PS2 -> "Más polígonos, texturas grandes, luces y niveles de detalle."; else -> "Proyecto para PS2 que también admite y convierte recursos de PS1." })
            Section("Empezar en"); Chips(MapType.entries, type, { it.label }) { type = it }; Section("Cuadrícula 2D (celdas)"); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NumField("Ancho", w, Modifier.weight(1f), 4f, 0) { w = it }; NumField("Alto", h, Modifier.weight(1f), 4f, 0) { h = it } } } })
}

@Composable fun LibraryScreen() {
    BackHandler { App.screen = if (App.editor != null) Screen.EDITOR else Screen.HOME }; var remove by remember { mutableStateOf<LibraryItem?>(null) }
    LaunchedEffect(Unit) { App.refresh() }
    Column(Modifier.fillMaxSize()) { Header("Biblioteca de recursos", { App.screen = if (App.editor != null) Screen.EDITOR else Screen.HOME })
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Label("Acá están los recursos que guardás desde Propiedades en el editor. Los objetos incluidos en la aplicación se agregan desde el panel Construir.") }
            if (App.items.isEmpty()) item { Label("Tu biblioteca está vacía. Abrí un proyecto, elegí un objeto y tocá «Guardar en mi biblioteca».", Ui.text, 14, Modifier.padding(top = 12.dp)) }
            items(App.items, key = { it.id }) { i -> Row(Modifier.fillMaxWidth().clip(Ui.shape).background(Ui.panel).padding(8.dp), verticalAlignment = Alignment.CenterVertically) { FileImage(i.thumb, Modifier.size(72.dp, 60.dp).clip(Ui.shape)); Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { OneLine(i.name, size = 16); Row { GenTag(i.gen); Label("  ${i.category}, ${i.triangles} triángulos") } }
                if (App.editor != null) ToolBtn(R.drawable.ic_add, "Agregar") { App.editor?.let { e -> insertLibrary(e, i.id); App.screen = Screen.EDITOR } }; ToolBtn(R.drawable.ic_trash, "Eliminar") { remove = i } } } } }
    remove?.let { i -> ConfirmDialog("Eliminar «${i.name}»", "Se quita de tu biblioteca. Los proyectos que ya lo usan no cambian.", "Eliminar", { remove = null }) { App.run("Eliminando", { App.library.delete(i.id) }) { App.refresh() } } }
}
fun insertLibrary(e: EditorState, id: String) { App.run("Agregando recurso", { App.library.load(id) }) { s -> e.arm(Piece.Library(s)) } }

@Composable fun SettingsScreen() {
    BackHandler { App.screen = Screen.HOME }
    Column(Modifier.fillMaxSize()) { Header("Ajustes", { App.screen = Screen.HOME })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Section("Tamaño de los botones"); Label("Los compactos dejan más lugar para el mapa. Mantené apretado un icono para ver su nombre."); Chips(listOf(true, false), App.compact, { if (it) "Compactos" else "Grandes con nombre" }) { App.chooseCompact(it) }
            Section("Copia de recuperación automática"); Label("Guarda aparte lo que estás haciendo, sin tocar tu proyecto, por si la aplicación se cierra."); Chips(listOf(0, 15, 30, 60, 180), App.autosaveSeconds, { if (it == 0) "No usar" else if (it < 60) "$it s" else "${it / 60} min" }) { App.setPrefs(it, App.maxImport) }
            Section("Tamaño máximo de textura al importar"); Label("Las imágenes más grandes se reducen. Valores altos usan más memoria."); Chips(listOf(128, 256, 512, 1024), App.maxImport, { "$it px" }) { App.setPrefs(App.autosaveSeconds, it) }
            Section("Ejemplos"); Label("Agrega otra vez los tres proyectos de ejemplo."); Gap(); Btn("Restaurar ejemplos") { App.installExamples() }
            Section("Acerca de"); Label("PS1 & PS2 MAP CREATOR ${App.version()}. Funciona sin conexión y guarda todo en el teléfono. PlayStation es una marca de Sony; esta aplicación no está asociada a Sony.") } }
}

private val HELP = listOf(
    "Moverse en 3D" to listOf("Un dedo sobre el vacío gira la cámara; en vistas superior, frontal y lateral la desplaza.", "Dos dedos acercan, alejan, desplazan y giran la vista.", "El botón de la cámara tiene las mismas acciones sin gestos. «Vuelo» muestra flechas para recorrer el escenario."),
    "Más lugar para el mapa" to listOf("El botón de las cuatro esquinas deja solo el mapa. Tocalo otra vez, o usá Atrás, para volver.", "El primer botón de abajo abre los paneles. Arrastrá el borde de arriba de un panel para agrandarlo, achicarlo o cerrarlo.", "En Ajustes podés volver a los botones grandes con nombre."),
    "Construir" to listOf("Abrí Construir, elegí una pieza y tocá el lugar del mapa. Arrastrando le das el tamaño a paredes, suelos, caminos, escaleras y habitaciones. Con el tilde terminás.", "Mientras colocás, la cámara se maneja con dos dedos.", "El imán pega las piezas por los bordes y muestra una línea celeste. Las puertas encajan en las aberturas, y en la pared de una habitación abren su propio hueco.", "Con Mover, Rotar o Escalar activo, arrastrá el objeto o uno de sus ejes de color. Los botones − y + hacen pasos exactos.", "Mantené apretado un objeto para ver el menú con duplicar, apoyar, agrupar y eliminar.", "Para unir habitaciones, activá «Varios», elegí dos y tocá Conectar."),
    "Geometría propia" to listOf("Vértices: tocá un punto y arrastralo. Con radio mayor que cero arrastra también lo cercano.", "Caras: tocá caras para extruirlas, borrarlas o darles otro material.", "Esculpir: arrastrá el dedo sobre un terreno para levantarlo o hundirlo."),
    "Mapa 2D" to listOf("Elegí 2D arriba. Pintá con un dedo y movete con dos.", "Seleccionar marca una zona para copiar, cortar, duplicar o pegar.", "En Mapa podés convertir la cuadrícula en geometría y colisiones 3D."),
    "Recursos de PS1" to listOf("Importar acepta OBJ, MTL, glTF, GLB, TIM y TMD. Elegí juntos el modelo y sus texturas, o un ZIP.", "Marcá «PS1» como origen al importar. En «PS1 a PS2» se convierten las texturas, la geometría y los materiales.", "Los mapas de juegos comerciales usan formatos propios de cada juego: primero hay que extraerlos a OBJ o GLB."),
    "Probar mapa" to listOf("Está en el menú de tres puntos y en el panel Juego. Recorrés el mapa en primera persona desde la aparición del jugador.", "Pulgar izquierdo: caminar. Derecho: mirar. El círculo de la derecha salta. Atrás o la cruz terminan la prueba.", "Las puertas aparecen abiertas. Se prueban choques, escaleras, agua, daño, objetos, zonas y puntos de control; no hay enemigos."),
    "Optimizar" to listOf("Está dentro de Exportar. Trabaja sobre una copia: tu mapa y los choques no cambian.", "Sin pérdida: quita caras que no se ven y une las planas. Media y Fuerte además simplifican curvas y relieve, y achican texturas.", "Vas a ver el antes y después. «Recorrer optimizado» te deja caminarlo antes de exportar.", "En CONTRAATAQUE, Media y Fuerte también usan baldosas de textura más grandes: menos triángulos, con ladrillos más borrosos y deformados de cerca."),
    "Contraataque" to listOf("Colocá una «Aparición del jugador» (GIGN) y una «Aparición de enemigo» (GUERRILLA). Para cambiar el equipo escribí GIGN o GUERRILLA en su etiqueta.", "Exportar, CONTRAATAQUE: descargás un ZIP con map.c y map.h. Reemplazá esos dos archivos en el repositorio del juego.", "El mapa puede medir hasta 88 metros por lado. Usa hasta 15 texturas; con más de 5000 triángulos puede ir lento."),
    "Exportar" to listOf("El botón Exportar ofrece OBJ, glTF, GLB, JSON, mapa 2D y paquetes para PS1 y PS2.", "Los paquetes incluyen un informe con límites y avisos. Salvo CONTRAATAQUE, ningún paquete es un mapa listo para un juego existente: tu motor tiene que leer mapa.h o nivel.json."),
    "Guardar" to listOf("Guardar reemplaza el proyecto. Guardar como crea otro.", "Si la aplicación se cierra de golpe, al abrir el proyecto te ofrece recuperar los cambios."))
@Composable fun HelpScreen() { BackHandler { App.screen = if (App.editor != null) Screen.EDITOR else Screen.HOME }
    Column(Modifier.fillMaxSize()) { Header("Ayuda", { App.screen = if (App.editor != null) Screen.EDITOR else Screen.HOME }); Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { for ((t, l) in HELP) { Section(t); for (x in l) Label(x, Ui.text, 14, Modifier.padding(vertical = 4.dp)) } } } }
