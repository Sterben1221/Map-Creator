package com.mapcreator.ui

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mapcreator.core.*
import com.mapcreator.projects.*
import com.mapcreator.render2d.AndroidImageDecoder
import com.mapcreator.render3d.Scene3DView
import java.util.concurrent.Executors

enum class Screen { HOME, EDITOR, TEXTURE, LIBRARY, SETTINGS, HELP }

/** Estado global de la aplicación: pantallas, almacenamiento, trabajos en segundo plano y guardado automático. */
object App {
    private lateinit var ctx: Context
    private lateinit var prefs: SharedPreferences
    lateinit var store: ProjectStore; private set
    lateinit var library: LibraryStore; private set
    private val worker = Executors.newSingleThreadExecutor()
    private val saver = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var ready = false

    var screen by mutableStateOf(Screen.HOME)
    var projects by mutableStateOf<List<ProjectInfo>>(emptyList())
    var items by mutableStateOf<List<LibraryItem>>(emptyList())
    var editor by mutableStateOf<EditorState?>(null)
    var textureId by mutableStateOf<String?>(null)
    var busy by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    var report by mutableStateOf<Pair<String, List<String>>?>(null)
    var autosaveSeconds by mutableStateOf(30)
    var maxImport by mutableStateOf(512)
    /** Botones chicos y sin nombre, para dejarle más lugar al mapa. */
    var compact by mutableStateOf(true); private set
    /** Solo el mapa en pantalla: sin barras de la aplicación ni del sistema. */
    var mapOnly by mutableStateOf(false); private set
    var onFullscreen: ((Boolean) -> Unit)? = null
    /** Visor 3D activo; la actividad lo pausa cuando la aplicación pasa a segundo plano. */
    var view3d: Scene3DView? = null
    private var autosaved = 0L
    private var msgToken = 0

    val decoder: ImageDecoder get() = AndroidImageDecoder(1024)

    fun init(c: Context) {
        if (ready) return
        ready = true; ctx = c.applicationContext; prefs = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
        autosaveSeconds = prefs.getInt("autosave", 30); maxImport = prefs.getInt("maxImport", 512); compact = prefs.getBoolean("compact", true)
        store = ProjectStore(ctx.filesDir); library = LibraryStore(ctx.filesDir)
        if (!prefs.getBoolean("ejemplos", false)) installExamples() else refresh()
        tick()
    }
    fun setPrefs(autosave: Int, importSide: Int) { autosaveSeconds = autosave; maxImport = importSide; prefs.edit().putInt("autosave", autosave).putInt("maxImport", importSide).apply() }

    fun chooseCompact(on: Boolean) { compact = on; prefs.edit().putBoolean("compact", on).apply() }
    fun showMapOnly(on: Boolean) { mapOnly = on; onFullscreen?.invoke(on) }

    fun installExamples() = run("Preparando los ejemplos", {
        for (n in ctx.assets.list("ejemplos") ?: emptyArray()) store.import(ctx.assets.open("ejemplos/$n").use { it.readBytes() }); store.list()
    }) { prefs.edit().putBoolean("ejemplos", true).apply(); projects = it }

    fun refresh() { worker.execute { val l = store.list(); val i = library.list(); main.post { projects = l; items = i } } }

    /** Ejecuta un trabajo pesado fuera del hilo de interfaz, con aviso en pantalla y control de errores. */
    fun <T> run(label: String, work: () -> T, done: (T) -> Unit) {
        if (busy != null) { say("Esperá a que termine: $busy"); return }
        busy = label
        worker.execute {
            var err: String? = null; var r: T? = null
            try { r = work() } catch (e: OutOfMemoryError) { err = "No alcanza la memoria del dispositivo para esta operación. Probá con recursos más chicos" } catch (e: Exception) { err = e.message ?: "Error inesperado (${e.javaClass.simpleName})" }
            main.post { busy = null; if (err != null) report = "No se pudo completar" to listOf(err) else { @Suppress("UNCHECKED_CAST") try { done(r as T) } catch (e: Exception) { report = "No se pudo completar" to listOf(e.message ?: "Error inesperado") } } }
        }
    }

    fun say(m: String) { message = m; val t = ++msgToken; main.postDelayed({ if (msgToken == t) message = null }, 3200) }

    private fun tick() { main.postDelayed({ if (autosaveSeconds > 0) autosaveNow(); tick() }, (if (autosaveSeconds > 0) autosaveSeconds else 30) * 1000L) }
    /** Copia de recuperación; no reemplaza al archivo guardado por el usuario. */
    fun autosaveNow() { val e = editor ?: return; val s = e.session; if (s.inGesture || s.revision == autosaved || !e.dirty) return; val rev = s.revision; val p = s.project; autosaved = rev
        saver.execute { try { store.autosave(p); if (!e.dirty) store.discardRecovery(p.id) } catch (x: Exception) { main.post { say("No se pudo crear la copia de recuperación: ${x.message}") } } catch (x: OutOfMemoryError) { main.post { say("Memoria insuficiente para la copia de recuperación") } } } }
    fun onLowMemory() { editor?.session?.trimHistory(8) }

    // ---- Proyectos ----
    fun openProject(id: String, recovery: Boolean) = run("Abriendo proyecto", { store.open(id, recovery) }) { o -> show(o.project, recovery); o.note?.let { say(it) } }
    fun show(p: Project, unsaved: Boolean = false) { editor = EditorState(p).also { if (unsaved) it.markDirty() }; autosaved = 0; screen = Screen.EDITOR }
    fun create(name: String, pl: Platform, t: MapType, w: Int, h: Int) = run("Creando proyecto", { store.save(Project.create(name, pl, t, w, h)) }) { show(it) }
    fun save(then: () -> Unit = {}) { val e = editor ?: return; e.session.endGesture(); val rev = e.session.revision; val p = e.session.project; run("Guardando", { store.save(p) }) { e.saved(rev); say("Proyecto guardado"); then() } }
    fun saveAs(name: String) { val e = editor ?: return; val p = e.session.project; run("Guardando copia", { store.saveAs(p, name) }) { store.discardRecovery(p.id); show(it); say("Ahora estás editando «$name»") } }
    fun closeEditor(discard: Boolean) { val e = editor; if (discard && e != null) { val id = e.project.id; saver.execute { store.discardRecovery(id); val l = store.list(); main.post { projects = l } } }; editor = null; view3d = null; screen = Screen.HOME; refresh() }

    // ---- Archivos ----
    fun read(uris: List<Uri>): Map<String, ByteArray> { val out = LinkedHashMap<String, ByteArray>(); var total = 0L
        for (u in uris) { var name = "archivo"; ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) name = c.getString(0) ?: name }
            val b = ctx.contentResolver.openInputStream(u)?.use { it.readBytes() } ?: throw StoreException("No se pudo leer «$name»"); total += b.size; if (total > 200L * 1024 * 1024) throw StoreException("Los archivos elegidos superan los 200 MB"); out[name] = b }
        return out }
    fun write(u: Uri, b: ByteArray) = run("Escribiendo archivo", { (ctx.contentResolver.openOutputStream(u, "w") ?: throw StoreException("No se pudo abrir el destino")).use { it.write(b) } }) { say("Archivo guardado") }
    fun version(): String = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
}
