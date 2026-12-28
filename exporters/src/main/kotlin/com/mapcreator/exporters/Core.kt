package com.mapcreator.exporters

import com.mapcreator.core.*
import com.mapcreator.textures.TexOps

enum class ImageFormat(val ext: String) { PNG("png"), BMP("bmp") }
data class ExportOptions(val image: ImageFormat = ImageFormat.PNG, val includeHidden: Boolean = false, /** Unidades del motor por metro. */ val unitsPerMeter: Float? = null,
    /** Proyecto sin optimizar. Los exportadores que deducen choques a partir de las piezas tienen que usar este. */ val source: Project? = null,
    /** Metros que cubre cada baldosa de textura en los exportadores que las cortan: más grande son menos triángulos y más deformación. */ val tile: Float = 2f)

/** Archivos generados (ruta relativa → contenido) y avisos para el usuario. */
class ExportResult(val files: LinkedHashMap<String, ByteArray>, val warnings: List<String>)

/**
 * Contrato de todos los exportadores. Para integrar un motor propio (por ejemplo DEADLOCK: HOSTILE VECTOR) alcanza con
 * implementar esta interfaz y llamar a ExporterRegistry.register(...) al iniciar la aplicación; la interfaz lo muestra solo.
 */
interface MapExporter {
    val id: String
    val title: String
    val description: String
    /** Plataformas para las que tiene sentido ofrecerlo. */
    val targets: Set<Platform> get() = Platform.entries.toSet()
    fun export(p: Project, o: ExportOptions): ExportResult
}

object ExporterRegistry {
    private val list = arrayListOf<MapExporter>(ObjExporter, GltfExporter(false), GltfExporter(true), SceneJsonExporter, Map2DExporter, Ps1Exporter, Ps2Exporter, ContraataqueExporter)
    fun register(e: MapExporter) { list.removeAll { it.id == e.id }; list.add(e) }
    fun all(): List<MapExporter> = list.toList()
    fun forPlatform(p: Platform) = list.filter { p in it.targets }
    fun get(id: String) = list.firstOrNull { it.id == id }
}

fun safe(s: String): String { val n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_'); return n.ifEmpty { "sin_nombre" } }

/** Nombres únicos y válidos para archivos e identificadores. */
class Names { private val used = HashSet<String>(); private val map = HashMap<String, String>()
    fun of(id: String, name: String) = map.getOrPut(id) { val b = safe(name); var n = b; var i = 2; while (!used.add(n.lowercase())) n = "${b}_${i++}"; n } }

object Bake {
    /** Parte de malla con el material ya aplicado a las UV. */
    class Part(val material: Material?, val mesh: Mesh)

    fun objects(p: Project, o: ExportOptions) = p.objects.filter { (o.includeHidden || p.isVisible(it)) && (p.meshOf(it)?.triCount ?: 0) > 0 }

    /** Separa por material y aplica repetición, desplazamiento y rotación a las coordenadas de textura. */
    fun parts(p: Project, o: SceneObject, mesh: Mesh = p.meshOf(o)!!): List<Part> = mesh.parts.groupBy { p.materialOf(o, it.slot)?.id }.map { (mid, ps) ->
        val m = mid?.let { p.materialMap[it] }; val remap = IntArray(mesh.vertexCount) { -1 }; val b = MeshBuilder()
        for (q in ps) { val x = IntArray(3); for (k in q.idx.indices step 3) { for (c in 0..2) { val i = q.idx[k + c]; if (remap[i] < 0) { val uv = m?.uv(mesh.uv[i * 2], mesh.uv[i * 2 + 1]) ?: floatArrayOf(mesh.uv[i * 2], mesh.uv[i * 2 + 1]); remap[i] = b.v(mesh.p(i), mesh.n(i), uv[0], uv[1], mesh.col?.get(i)) }; x[c] = remap[i] }; b.idx("m", x[0], x[1], x[2]) } }
        Part(m, b.build()) }

    fun usedMaterials(p: Project, l: List<SceneObject>) = l.flatMap { o -> p.meshOf(o)!!.parts.mapNotNull { p.materialOf(o, it.slot) } }.distinctBy { it.id }
    fun usedTextures(p: Project, l: List<SceneObject>) = usedMaterials(p, l).mapNotNull { it.textureId?.let { t -> p.textureMap[t] } }.distinctBy { it.id }
    fun image(i: Image, f: ImageFormat) = if (f == ImageFormat.PNG) Png.encode(i) else Bmp.encode(i)
}

enum class Severity { ERROR, WARNING, INFO }
data class Issue(val severity: Severity, val text: String, val objectId: String? = null)

/** Revisión previa a exportar. Los límites de memoria y textura son del hardware; los presupuestos son orientativos. */
object Validator {
    fun check(p: Project, target: Gen): List<Issue> {
        val out = ArrayList<Issue>(); val l = Bake.objects(p, ExportOptions())
        fun e(s: String, id: String? = null) { out.add(Issue(Severity.ERROR, s, id)) }
        fun w(s: String, id: String? = null) { out.add(Issue(Severity.WARNING, s, id)) }
        fun i(s: String) { out.add(Issue(Severity.INFO, s)) }
        if (l.isEmpty()) e("La escena no tiene objetos visibles")
        i("${p.triCount} triángulos en ${l.size} objetos; presupuesto configurado: ${p.settings.triBudget}")
        if (p.triCount > p.settings.triBudget) w("La escena supera el presupuesto de triángulos (${p.triCount} de ${p.settings.triBudget})")
        if (p.markers.none { it.type == MarkerType.PLAYER_SPAWN }) w("Falta un punto de aparición del jugador")
        if (p.collisions.isEmpty()) w("No hay colisiones definidas")
        val tx = Bake.usedTextures(p, l); var bytes = 0L
        for (t in tx) { val im = t.image
            if (target == Gen.PS1) { if (im.w > 256 || im.h > 256) e("«${t.name}» mide ${im.w}×${im.h}; una página de textura de PS1 admite hasta 256×256")
                if (t.bits > 16) w("«${t.name}» no tiene paleta: se exportará reducida a 16 bits. Convertila a 4 u 8 bits para ahorrar memoria de video") ; bytes += im.w.toLong() * im.h * minOf(t.bits, 16) / 8 + (if (t.bits == 4) 32 else if (t.bits == 8) 512 else 0) }
            else { if (im.w > 1024 || im.h > 1024) e("«${t.name}» mide ${im.w}×${im.h}; el GS de PS2 admite hasta 1024×1024"); bytes += im.w.toLong() * im.h * t.bits / 8 }
            if (!TexOps.isPow2(im.w) || !TexOps.isPow2(im.h)) w("«${t.name}» mide ${im.w}×${im.h}: conviene usar potencias de 2") }
        val vram = if (target == Gen.PS1) 1024 * 1024L else 4 * 1024 * 1024L
        i("Texturas: ${bytes / 1024} KB. Memoria de video total de ${target.name}: ${vram / 1024} KB, compartida con la imagen en pantalla")
        if (bytes > vram * 6 / 10) w("Las texturas ocupan más del 60 % de la memoria de video: habrá que cargarlas por partes o reducirlas")
        if (target == Gen.PS1) for (o in l) if (o.gen == Gen.PS2 && (p.meshOf(o)?.triCount ?: 0) > 300) w("«${o.name}» es un modelo de PS2 con ${p.meshOf(o)!!.triCount} triángulos: convertilo a PS1", o.id)
        for (o in l) { if (p.meshOf(o)!!.parts.any { p.materialOf(o, it.slot) == null }) w("«${o.name}» tiene partes sin material", o.id); if (o.scale.x * o.scale.y * o.scale.z < 0) i("«${o.name}» está espejado: el exportador invierte sus caras") }
        return out.sortedBy { it.severity }
    }
}
