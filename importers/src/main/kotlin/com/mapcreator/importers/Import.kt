package com.mapcreator.importers

import com.mapcreator.core.*

class ImportException(msg: String) : Exception(msg)

/** Lo importado es un proyecto pequeño con mallas, materiales, texturas y objetos, listo para combinar con el abierto. */
class ImportResult(val scene: Project, val warnings: List<String>)

/** Acumula recursos mientras se lee un archivo. */
class SceneBuilder(private val name: String, private val gen: Gen) {
    val meshes = ArrayList<MeshAsset>(); val textures = ArrayList<TextureAsset>(); val materials = ArrayList<Material>(); val objects = ArrayList<SceneObject>(); val warnings = LinkedHashSet<String>()
    fun texture(n: String, img: Image, bits: Int = 32): String { val t = TextureAsset(newId("tx"), n, img, gen, bits); textures.add(t); return t.id }
    fun material(m: Material): String { val x = m.copy(id = newId("mt"), gen = gen); materials.add(x); return x.id }
    fun obj(n: String, m: Mesh, mats: Map<String, String>, matrix: FloatArray? = null) {
        val clean = MeshOps.compact(m); if (clean.triCount == 0) return
        clean.validate()?.let { throw ImportException("La malla «$n» no es válida: $it") }
        val a = MeshAsset(newId("me"), n, if (matrix != null) MeshOps.transform(clean, matrix) else clean, gen); meshes.add(a)
        objects.add(SceneObject(newId("ob"), n, a.id, "Importados", materials = mats, gen = gen))
    }
    fun result(): ImportResult {
        if (objects.isEmpty() && textures.isEmpty()) throw ImportException("No se encontró geometría utilizable en el archivo")
        val plat = if (gen == Gen.PS1) Platform.PS1 else Platform.PS2
        return ImportResult(Project.create(name, plat, MapType.MAP_3D, 1, 1).copy(meshes = meshes, textures = textures, materials = materials, objects = objects), warnings.toList())
    }
}

/** Punto único de entrada: reconoce el formato por contenido y extensión. */
object Importers {
    const val MAX_TRIS = 400_000
    val MODEL_EXT = setOf("obj", "gltf", "glb", "tmd"); val IMAGE_EXT = setOf("png", "jpg", "jpeg", "bmp", "tim")

    fun ext(n: String) = n.substringAfterLast('.', "").lowercase()
    fun base(n: String) = n.replace('\\', '/').substringAfterLast('/')

    /** Expande los ZIP (excepto .mcproj, que se maneja aparte). */
    fun expand(files: Map<String, ByteArray>): Map<String, ByteArray> { val o = LinkedHashMap<String, ByteArray>(); for ((n, b) in files) if (ext(n) == "zip") o.putAll(ProjectFile.unzip(b.inputStream())) else o[n] = b; return o }

    fun models(input: Map<String, ByteArray>, gen: Gen, dec: ImageDecoder?): ImportResult {
        val files = expand(input); val main = files.keys.filter { ext(it) in MODEL_EXT }
        if (main.isEmpty()) throw ImportException("No hay ningún modelo OBJ, glTF, GLB o TMD entre los archivos elegidos")
        val l = main.map { n -> when (ext(n)) { "obj" -> ObjImporter.read(n, files, gen, dec); "tmd" -> TmdImporter.read(n, files, gen); else -> GltfImporter.read(n, files, gen, dec) } }
        val tris = l.sumOf { r -> r.scene.objects.sumOf { r.scene.meshOf(it)?.triCount ?: 0 } }
        if (tris > MAX_TRIS) throw ImportException("El modelo tiene $tris triángulos; el máximo es $MAX_TRIS. Reducilo antes de importarlo")
        if (l.size == 1) return l[0]
        val f = l[0].scene
        return ImportResult(f.copy(meshes = l.flatMap { it.scene.meshes }, textures = l.flatMap { it.scene.textures }, materials = l.flatMap { it.scene.materials }, objects = l.flatMap { it.scene.objects }), l.flatMap { it.warnings }.distinct())
    }

    fun image(name: String, b: ByteArray, gen: Gen, dec: ImageDecoder?): TextureAsset {
        val n = base(name).substringBeforeLast('.')
        if (Tim.isTim(b)) { val t = Tim.read(b); return TextureAsset(newId("tx"), n, t.image(0), Gen.PS1, when (t.bpp) { 24 -> 32; else -> t.bpp }) }
        val i = ImageCodec.decode(b, dec) ?: throw ImportException("No se pudo leer la imagen «$name»")
        return TextureAsset(newId("tx"), n, i, gen)
    }
}

internal fun find(files: Map<String, ByteArray>, ref: String): ByteArray? {
    val r = ref.replace('\\', '/').removePrefix("./"); files[r]?.let { return it }
    val b = Importers.base(r); return files.entries.firstOrNull { Importers.base(it.key).equals(b, true) }?.value
}
