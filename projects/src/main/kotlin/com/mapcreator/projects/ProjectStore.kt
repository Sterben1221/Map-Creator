package com.mapcreator.projects

import com.mapcreator.core.*
import com.mapcreator.objects.ObjectOps
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Datos mínimos para listar proyectos sin abrirlos. */
data class ProjectInfo(val id: String, val name: String, val platform: Platform, val mapType: MapType, val modified: Long, val triangles: Int, val objects: Int, val recovery: Boolean, val size: Long, val thumb: File?)

class StoreException(msg: String) : Exception(msg)

/**
 * Almacenamiento local. Cada proyecto tiene su carpeta con project.mcproj, una copia anterior (.bak) y autosave.mcproj.
 * El guardado escribe a un archivo temporal, lo sincroniza, lo vuelve a leer y recién entonces reemplaza al anterior.
 */
class ProjectStore(root: File) {
    private val dir = File(root, "projects").apply { mkdirs() }
    private fun d(id: String): File { require(id.matches(Regex("[A-Za-z0-9_-]+"))) { "Identificador inválido" }; return File(dir, id) }
    private fun main(id: String) = File(d(id), "project.mcproj")
    private fun bak(id: String) = File(d(id), "project.bak")
    private fun auto(id: String) = File(d(id), "autosave.mcproj")
    private fun info(id: String) = File(d(id), "info.json")
    private fun thumb(id: String) = File(d(id), "thumb.png")

    fun list(): List<ProjectInfo> = (dir.listFiles { f -> f.isDirectory } ?: emptyArray()).mapNotNull { f ->
        val id = f.name; if (!main(id).exists() && !bak(id).exists()) return@mapNotNull null
        val j = try { Json.parseObject(info(id).readText()) } catch (e: Exception) { emptyMap() }
        ProjectInfo(id, j.s("name", id), Platform.entries.firstOrNull { it.name == j.s("platform") } ?: Platform.PS2, MapType.entries.firstOrNull { it.name == j.s("mapType") } ?: MapType.BOTH, (j["modified"] as? Number)?.toLong() ?: main(id).lastModified(), j.i("triangles"), j.i("objects"), hasRecovery(id), main(id).length(), thumb(id).takeIf { it.exists() })
    }.sortedByDescending { it.modified }

    /** Hay trabajo sin guardar de una sesión anterior que se cerró de golpe. */
    fun hasRecovery(id: String) = auto(id).exists()

    @Synchronized fun save(p: Project): Project {
        val q = p.copy(modified = System.currentTimeMillis()); d(q.id).mkdirs()
        atomic(main(q.id), bak(q.id), ProjectFile.bytes(q)); writeInfo(q); auto(q.id).delete(); return q
    }
    @Synchronized fun autosave(p: Project) { d(p.id).mkdirs(); atomic(auto(p.id), null, ProjectFile.bytes(p)) }
    fun discardRecovery(id: String) { auto(id).delete() }

    private fun atomic(target: File, backup: File?, data: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        try { FileOutputStream(tmp).use { it.write(data); it.flush(); it.fd.sync() } } catch (e: IOException) { tmp.delete(); throw StoreException("No se pudo guardar: ${e.message ?: "sin espacio"}. El archivo anterior no se modificó") }
        if (tmp.length() != data.size.toLong()) { tmp.delete(); throw StoreException("El guardado quedó incompleto. El archivo anterior no se modificó") }
        if (backup != null && target.exists()) { backup.delete(); if (!target.renameTo(backup)) throw StoreException("No se pudo crear la copia de seguridad") }
        if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) { if (backup != null && !target.exists()) backup.renameTo(target); throw StoreException("No se pudo reemplazar el archivo del proyecto") } }
    }

    private fun writeInfo(p: Project) {
        try { info(p.id).writeText(Json.write(linkedMapOf("name" to p.name, "platform" to p.platform.name, "mapType" to p.mapType.name, "modified" to p.modified, "triangles" to p.triCount, "objects" to p.objects.size)))
            if (p.triCount in 1..60000) thumb(p.id).writeBytes(Png.encode(SoftRenderer.render(p, 192, 128))) else if (p.map2d.layers.any { l -> l.cells.any { it != 0 } }) thumb(p.id).writeBytes(Png.encode(com.mapcreator.map.TileOps.render(p, 6)))
        } catch (e: Exception) { /* La miniatura y el índice son prescindibles: el proyecto ya está a salvo. */ }
    }

    class Opened(val project: Project, val note: String?)
    /** Abre el proyecto; si el archivo principal está dañado usa la copia anterior. */
    fun open(id: String, recovery: Boolean = false): Opened {
        if (recovery) try { return Opened(auto(id).inputStream().use { ProjectFile.read(it) }, "Se recuperaron los cambios sin guardar") } catch (e: Exception) { auto(id).delete() }
        val err = try { return Opened(main(id).inputStream().use { ProjectFile.read(it) }, null) } catch (e: Exception) { e }
        try { return Opened(bak(id).inputStream().use { ProjectFile.read(it) }, "El archivo principal estaba dañado: se abrió la copia anterior") } catch (e: Exception) { throw StoreException("No se pudo abrir el proyecto: ${err.message}") }
    }

    fun saveAs(p: Project, name: String): Project = save(p.copy(id = newId("p"), name = name, created = System.currentTimeMillis()))
    fun duplicate(id: String): Project { val p = open(id).project; return saveAs(p, "${p.name} copia") }
    fun rename(id: String, name: String): Project = save(open(id).project.copy(name = name))
    fun delete(id: String) { d(id).deleteRecursively() }
    fun export(id: String): ByteArray = ProjectFile.bytes(open(id).project)
    /** Importa un .mcproj con identificador nuevo para no pisar otro proyecto. */
    fun import(b: ByteArray): Project = ProjectFile.read(b).let { save(it.copy(id = newId("p"))) }
}

data class LibraryItem(val id: String, val name: String, val category: String, val gen: Gen, val triangles: Int, val thumb: File?)

/** Biblioteca personal: cada recurso es un .mcproj pequeño con sus mallas, texturas y colisiones. */
class LibraryStore(root: File) {
    private val dir = File(root, "library").apply { mkdirs() }
    private fun f(id: String, e: String) = File(dir, "$id.$e")
    fun list(): List<LibraryItem> = (dir.listFiles { x -> x.extension == "json" } ?: emptyArray()).mapNotNull { x -> try { val j = Json.parseObject(x.readText()); val id = x.nameWithoutExtension
        LibraryItem(id, j.s("name"), j.s("category"), if (j.s("gen") == "PS1") Gen.PS1 else Gen.PS2, j.i("triangles"), f(id, "png").takeIf { it.exists() }) } catch (e: Exception) { null } }.sortedBy { it.name.lowercase() }
    fun add(p: Project, ids: Set<String>, name: String, category: String): String {
        val s = ObjectOps.subset(p, ids, name); if (s.objects.isEmpty()) throw StoreException("Elegí al menos un objeto"); val id = newId("lib")
        f(id, "mcproj").writeBytes(ProjectFile.bytes(s)); f(id, "png").writeBytes(Png.encode(SoftRenderer.render(s, 128, 112)))
        f(id, "json").writeText(Json.write(linkedMapOf("name" to name, "category" to category, "gen" to (if (s.objects.all { it.gen == Gen.PS1 }) "PS1" else "PS2"), "triangles" to s.triCount))); return id
    }
    fun load(id: String): Project = f(id, "mcproj").inputStream().use { ProjectFile.read(it) }
    fun delete(id: String) { for (e in listOf("mcproj", "png", "json")) f(id, e).delete() }
}
