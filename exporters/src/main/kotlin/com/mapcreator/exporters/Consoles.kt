package com.mapcreator.exporters

import com.mapcreator.core.*
import com.mapcreator.textures.TexOps
import java.io.ByteArrayOutputStream
import java.util.Locale

/** Escritor del formato estándar TIM (4, 8 o 16 bits). */
object TimWriter {
    /** Color de 15 bits. El negro opaco se guarda con el bit STP para no confundirse con transparente (0x0000). */
    fun c16(c: Int): Int { if (c.ca < 128) return 0; val v = (c.cr shr 3) or ((c.cg shr 3) shl 5) or ((c.cb shr 3) shl 10); return if (v == 0) 0x8000 else v }
    fun encode(i: Image, bits: Int, x: Int, y: Int, cx: Int, cy: Int): ByteArray {
        require(bits in intArrayOf(4, 8, 16)); require(i.w * bits % 16 == 0) { "El ancho no completa palabras de 16 bits" }
        val o = ByteArrayOutputStream()
        fun u16(v: Int) { o.write(v and 255); o.write((v shr 8) and 255) }
        fun u32(v: Int) { u16(v and 0xFFFF); u16(v ushr 16) }
        u32(0x10); u32(when (bits) { 4 -> 8; 8 -> 9; else -> 2 })
        val w16 = i.w * bits / 16
        if (bits < 16) { val n = 1 shl bits; val q = TexOps.indexed(i, n); u32(12 + n * 2); u16(cx); u16(cy); u16(n); u16(1); for (c in q.palette) u16(c16(c))
            u32(12 + w16 * 2 * i.h); u16(x); u16(y); u16(w16); u16(i.h)
            if (bits == 8) o.write(q.idx) else for (k in q.idx.indices step 2) o.write((q.idx[k].toInt() and 15) or ((q.idx[k + 1].toInt() and 15) shl 4))
        } else { u32(12 + w16 * 2 * i.h); u16(x); u16(y); u16(w16); u16(i.h); for (c in i.px) u16(c16(c)) }
        return o.toByteArray()
    }
}

/**
 * Reparte texturas en la memoria de video de PS1 (1024×512 de 16 bits). Usa las páginas desde x=640 y deja
 * libre 0..639 para la imagen; las paletas van en las filas 480..511 de esa zona, libres con doble búfer de 240 líneas.
 */
class VramPacker {
    class Place(val x: Int, val y: Int, val cx: Int, val cy: Int)
    private class Shelf(val page: Int, val y: Int, val h: Int, var x: Int)
    private val shelves = ArrayList<Shelf>(); private val top = IntArray(12); private var c16 = 0; private var c256 = 0
    fun place(w16: Int, h: Int, bits: Int): Place? {
        if (w16 > 64 || h > 256) return if (bits == 16 && w16 <= 256 && h <= 256) wide(w16, h) else null
        val s = shelves.filter { it.h >= h && it.x + w16 <= 64 }.minByOrNull { it.h } ?: (0 until 12).firstOrNull { top[it] + h <= 256 }?.let { p -> Shelf(p, top[p], h, 0).also { top[p] += h; shelves.add(it) } } ?: return null
        val x = 640 + (s.page % 6) * 64 + s.x; val y = (s.page / 6) * 256 + s.y; s.x += w16
        // Paletas de 256 en filas 480..495 (x=0); de 16 en filas 496..511.
        val (cx, cy) = when (bits) { 8 -> { if (c256 >= 32) return null; val k = c256++; (k % 2 * 256) to 480 + k / 2 }; 4 -> { if (c16 >= 512) return null; val k = c16++; (k % 32 * 16) to 496 + k / 32 }; else -> 0 to 0 }
        return Place(x, y, cx, cy)
    }
    private fun wide(w16: Int, h: Int): Place? { val n = (w16 + 63) / 64; for (row in 0..1) for (c in 0..6 - n) if ((0 until n).all { top[row * 6 + c + it] == 0 }) { for (k in 0 until n) top[row * 6 + c + k] = 256; return Place(640 + c * 64, row * 256, 0, 0) }; return null }
}

internal class CWriter(private val guard: String) { val sb = StringBuilder()
    init { sb.append("/* Generado por PS1 & PS2 MAP CREATOR. Estructura documentada en docs/EXPORTACION.md */\n#ifndef $guard\n#define $guard\n\n#include \"mc_types.h\"\n\n") }
    fun arr(decl: String, items: List<String>, per: Int) { sb.append("static const $decl[${maxOf(1, items.size)}] = {\n"); if (items.isEmpty()) sb.append("  {0}\n") else items.chunked(per).forEach { c -> sb.append("  ").append(c.joinToString(",")).append(",\n") }; sb.append("};\n") }
    fun end() = sb.append("\n#endif\n").toString().toByteArray()
}
private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").map { if (it.code in 32..126) it else '_' }.joinToString("") + "\""
private fun fl(v: Float) = String.format(Locale.US, "%.5ff", v)

/** Parte común de los paquetes de consola: modelos de intercambio, datos del nivel e informe. */
abstract class ConsoleExporter(val gen: Gen) : MapExporter {
    override val targets get() = if (gen == Gen.PS1) setOf(Platform.PS1, Platform.COMBINED) else setOf(Platform.PS2, Platform.COMBINED)
    protected abstract fun console(p: Project, o: ExportOptions, files: LinkedHashMap<String, ByteArray>, warn: MutableList<String>)
    abstract val notes: String

    override fun export(p: Project, o: ExportOptions): ExportResult {
        val f = LinkedHashMap<String, ByteArray>(); val w = ArrayList<String>(); val x = o.copy(unitsPerMeter = null)
        val obj = ObjExporter.write(p, x, "escena", "../texturas/"); for ((k, b) in obj.files) f[if (k.startsWith("../")) k.substring(3) else "modelos/$k"] = b; w.addAll(obj.warnings)
        val tn = Names(); f["nivel.json"] = Json.write(SceneJsonExporter.build(p, x, tn, "texturas/"), true).toByteArray(Charsets.UTF_8)
        collisionObj(p)?.let { f["modelos/colisiones.obj"] = it }
        console(p, o, f, w)
        f["informe.txt"] = buildString { append("${p.name} — paquete para ${gen.name}\n\n"); for (i in Validator.check(p, gen)) append(when (i.severity) { Severity.ERROR -> "[ERROR] "; Severity.WARNING -> "[AVISO] "; else -> "[INFO]  " }).append(i.text).append('\n'); for (s in w) append("[AVISO] $s\n"); append("\n$notes\n") }.toByteArray(Charsets.UTF_8)
        return ExportResult(f, w)
    }

    private fun collisionObj(p: Project): ByteArray? { if (p.collisions.isEmpty()) return null; val sb = StringBuilder("# Colisiones en metros. Nombre: TIPO__nombre\n"); var b0 = 1; val nm = Names()
        for (c in p.collisions) { val m = collisionMesh(p, c) ?: continue; sb.append("o ${c.kind.name}__${nm.of(c.id, c.name)}\n"); for (i in 0 until m.vertexCount) sb.append(String.format(Locale.US, "v %.5f %.5f %.5f\n", m.pos[i * 3], m.pos[i * 3 + 1], m.pos[i * 3 + 2])); val f = MeshOps.flat(m); for (t in f.indices step 3) sb.append("f ${f[t] + b0} ${f[t + 1] + b0} ${f[t + 2] + b0}\n"); b0 += m.vertexCount }
        return sb.toString().toByteArray() }

    companion object {
        /** Malla en coordenadas de mundo equivalente a un volumen de colisión. */
        fun collisionMesh(p: Project, c: Collision): Mesh? = when (c.shape) {
            CollisionShape.MESH -> p.meshMap[c.meshId]?.mesh?.let { MeshOps.transform(it, Mat4.trs(c.pos, Vec3(0f, c.rotY, 0f), c.size)) }
            CollisionShape.BOX -> MeshOps.transform(MeshBuilder().apply { box("c", Vec3(-.5f, -.5f, -.5f), Vec3(.5f, .5f, .5f)) }.build(), Mat4.trs(c.pos, Vec3(0f, c.rotY, 0f), c.size))
            CollisionShape.CYLINDER -> MeshOps.transform(MeshBuilder().apply { cylinder("c", 0f, -.5f, 0f, .5f, .5f, 1f, 12) }.build(), Mat4.trs(c.pos, Vec3(0f, c.rotY, 0f), c.size)) }
        val DISCLAIMER = "IMPORTANTE: este paquete no es un mapa de ningún juego comercial. Cada juego usa estructuras propias; para cargarlo en un motor hay que leer mapa.h o nivel.json desde ese motor, o escribir un exportador específico."
    }
}

object Ps1Exporter : ConsoleExporter(Gen.PS1) {
    override val id = "ps1"; override val title = "Paquete PS1"; override val description = "TIM con ubicación en VRAM, cabecera C con enteros de 16 bits, OBJ, texturas y nivel.json"
    const val UNITS = 256f
    override val notes = "mapa.h: 1 metro = 256 unidades (configurable). Ejes de PS1: X derecha, Y hacia abajo, Z hacia adelante. Caras en sentido horario.\nNormales en punto fijo 4.12. UV en píxeles relativos a cada textura; las que se repiten necesitan ventana de textura (texture window).\nTexturas en la VRAM a partir de x=640; paletas en las filas 480-511.\n" + DISCLAIMER

    override fun console(p: Project, o: ExportOptions, files: LinkedHashMap<String, ByteArray>, warn: MutableList<String>) {
        val l = Bake.objects(p, o); val k = o.unitsPerMeter ?: UNITS; val c = CWriter("MAPA_PS1_H"); val pack = VramPacker(); val tn = Names(); val texIdx = HashMap<String, Int>(); val texRows = ArrayList<String>(); val sizes = HashMap<String, Pair<Int, Int>>()
        for (t in Bake.usedTextures(p, l).sortedByDescending { it.image.h }) {
            var im = t.image; val bits = if (t.bits == 32) 16 else t.bits
            // Un TIM necesita páginas de 256 como máximo y anchos que completen palabras.
            val w = TexOps.pow2Floor(im.w.coerceIn(8, 256)); val h = im.h.coerceIn(1, 256).let { if (TexOps.isPow2(it)) it else TexOps.pow2Floor(it) }
            if (w != im.w || h != im.h) { warn.add("«${t.name}» se redujo de ${im.w}×${im.h} a ${w}×$h para PS1"); im = TexOps.smooth(im, w, h) }
            val pl = pack.place(w * bits / 16, h, bits); if (pl == null) warn.add("«${t.name}» no entra en la VRAM junto con las demás: su TIM quedó ubicado en (640,0) y hay que cargarlo por separado")
            val q = pl ?: VramPacker.Place(640, 0, 0, 480); val name = tn.of(t.id, t.name); files["tim/$name.tim"] = TimWriter.encode(im, bits, q.x, q.y, q.cx, q.cy)
            texIdx[t.id] = texRows.size; sizes[t.id] = w to h; texRows.add("{${q("$name.tim")},$w,$h,$bits,${q.x},${q.y},${q.cx},${q.cy},${if (pl == null) 0 else 1}}")
        }
        files["mc_types.h"] = types.toByteArray()
        val nm = Names(); val objRows = ArrayList<String>(); var clamped = 0; var split = 0
        for (ob in l) {
            val id = nm.of(ob.id, "o_" + ob.name); val vs = ArrayList<String>(); val fs = ArrayList<String>(); val vi = HashMap<String, Int>()
            for (part in Bake.parts(p, ob)) {
                val m0 = part.material; val (tw, th) = m0?.textureId?.let { sizes[it] } ?: (0 to 0); var me = part.mesh
                if (tw > 0) { val n = me.triCount; me = MeshOps.splitUv(me, 255f / tw, 255f / th); split += me.triCount - n }
                val rot = MeshOps.transform(me, Mat4.trs(Vec3.ZERO, ob.rot, ob.scale)); val f = MeshOps.flat(rot); val base = m0?.color ?: rgb(200, 200, 200)
                fun s16(v: Float): Int { val r = Math.round(v); if (r < -32768 || r > 32767) clamped++; return r.coerceIn(-32768, 32767) }
                fun vert(i: Int): Int { val s = "{${s16(rot.pos[i * 3] * k)},${s16(-rot.pos[i * 3 + 1] * k)},${s16(-rot.pos[i * 3 + 2] * k)},0}"; return vi.getOrPut(s) { vs.add(s); vs.size - 1 } }
                for (t in f.indices step 3) {
                    val a = f[t]; val b = f[t + 2]; val d = f[t + 1]  // orden horario
                    val nn = (rot.p(d) - rot.p(a)).cross(rot.p(b) - rot.p(a)).normalized(); fun nx(v: Float) = Math.round(v * 4096)
                    val uv = intArrayOf(a, b, d).map { i -> rot.uv[i * 2] * tw to rot.uv[i * 2 + 1] * th }
                    // Lleva las UV al primer período de la textura para que entren en 8 bits.
                    val ou = if (tw > 0) Math.floor(uv.minOf { it.first } / tw + 1e-4).toFloat() * tw else 0f; val ov = if (th > 0) Math.floor(uv.minOf { it.second } / th + 1e-4).toFloat() * th else 0f
                    fun u8(v: Float) = Math.round(v).coerceIn(0, 255)
                    // Con textura, 128 = brillo normal en el GPU de PS1.
                    val cs = intArrayOf(a, b, d).map { i -> val x = SoftRenderer.mul(base, rot.col?.get(i) ?: -1); fun s(v: Int) = if (tw > 0) (v + 1) / 2 else v
                    "{${s(x.cr)},${s(x.cg)},${s(x.cb)},0}" }
                    val fl = (if (m0?.alpha == AlphaMode.BLEND) 1 else 0) or (if (m0?.doubleSided == true) 2 else 0) or (if (m0?.shading == Shading.UNLIT) 4 else 0) or (if (m0?.shading == Shading.GOURAUD) 8 else 0)
                    fs.add("{{${vert(a)},${vert(b)},${vert(d)}},${m0?.textureId?.let { texIdx[it] } ?: -1},{${nx(nn.x)},${nx(-nn.y)},${nx(-nn.z)}},$fl,{${uv.joinToString(",") { (u, v) -> "{${u8(u - ou)},${u8(v - ov)}}" }}},{${cs.joinToString(",")}}}")
                }
            }
            if (vs.size > 65535) warn.add("«${ob.name}» supera 65535 vértices")
            c.arr("MC_Vert ${id}_v", vs, 6); c.arr("MC_Face ${id}_f", fs, 1)
            val q = ob.pos * k; objRows.add("{${q(ob.name)},${vs.size},${fs.size},${id}_v,${id}_f,{${Math.round(q.x)},${Math.round(-q.y)},${Math.round(-q.z)}}}")
        }
        if (clamped > 0) warn.add("$clamped coordenadas superan los 16 bits y se recortaron: bajá las unidades por metro o dividí los objetos grandes")
        if (split > 0) warn.add("Se agregaron $split triángulos en mapa.h para que las repeticiones de textura entren en UV de 8 bits")
        c.arr("MC_Texture mc_textures", texRows, 1); c.arr("MC_Object mc_objects", objRows, 1)
        fun pos(v: Vec3) = "{${Math.round(v.x * k)},${Math.round(-v.y * k)},${Math.round(-v.z * k)}}"
        c.arr("MC_Collision mc_collisions", p.collisions.map { "{${q(it.name)},${it.kind.ordinal},${it.shape.ordinal},${pos(it.pos)},{${Math.round(it.size.x * k)},${Math.round(it.size.y * k)},${Math.round(it.size.z * k)}},${Math.round(-it.rotY * 4096 / 360).let { a -> Math.floorMod(a, 4096) }},${Math.round(it.value)},${q(it.event)}}" }, 1)
        c.arr("MC_Marker mc_markers", p.markers.map { "{${q(it.name)},${it.type.ordinal},${pos(it.pos)},${Math.floorMod(Math.round(-it.rotY * 4096 / 360), 4096)},{${Math.round(it.size.x * k)},${Math.round(it.size.y * k)},${Math.round(it.size.z * k)}},${q(it.tag)},${Math.round(it.value)}}" }, 1)
        val pts = ArrayList<String>(); p.markers.forEachIndexed { i, m -> m.points.forEach { pts.add("{$i,${pos(it)}}") } }; c.arr("MC_RoutePoint mc_route_points", pts, 4)
        c.sb.append("#define MC_TEXTURE_COUNT ${texRows.size}\n#define MC_OBJECT_COUNT ${objRows.size}\n#define MC_COLLISION_COUNT ${p.collisions.size}\n#define MC_MARKER_COUNT ${p.markers.size}\n#define MC_ROUTE_POINT_COUNT ${pts.size}\n#define MC_UNITS_PER_METER ${Math.round(k)}\n")
        files["mapa.h"] = c.end()
    }

    private val types = """/* Tipos de mapa.h para PS1. Enteros, sin dependencias del SDK. */
#ifndef MC_TYPES_H
#define MC_TYPES_H
typedef struct { short x, y, z, pad; } MC_Vert;
typedef struct { int x, y, z; } MC_Pos;
typedef struct { unsigned char u, v; } MC_Uv;
typedef struct { unsigned char r, g, b, pad; } MC_Color;
/* flags: 1 semitransparente, 2 doble cara, 4 sin luz, 8 sombreado Gouraud */
typedef struct { unsigned short v[3]; short tex; short n[3]; unsigned short flags; MC_Uv uv[3]; MC_Color col[3]; } MC_Face;
typedef struct { const char *file; short w, h, bits, vram_x, vram_y, clut_x, clut_y, placed; } MC_Texture;
typedef struct { const char *name; int vert_count, face_count; const MC_Vert *verts; const MC_Face *faces; MC_Pos pos; } MC_Object;
/* kind: ${CollisionKind.entries.joinToString { "${it.ordinal} ${it.name}" }}. shape: 0 BOX, 1 CYLINDER, 2 MESH (ver colisiones.obj). rot_y: 4096 = 360 grados */
typedef struct { const char *name; int kind, shape; MC_Pos pos; MC_Pos size; int rot_y; int value; const char *event; } MC_Collision;
/* type: ${MarkerType.entries.joinToString { "${it.ordinal} ${it.name}" }} */
typedef struct { const char *name; int type; MC_Pos pos; int rot_y; MC_Pos size; const char *tag; int value; } MC_Marker;
typedef struct { int marker; MC_Pos pos; } MC_RoutePoint;
#endif
"""
}

object Ps2Exporter : ConsoleExporter(Gen.PS2) {
    override val id = "ps2"; override val title = "Paquete PS2"; override val description = "Texturas RGBA para el GS, cabecera C con floats por material, OBJ, texturas y nivel.json"
    override val notes = "mapa.h: coordenadas en metros (escala configurable), Y hacia arriba, caras antihorarias, posiciones de 4 floats alineadas a 16 bytes.\nTexturas *.rgba: sin cabecera, 4 bytes por píxel R,G,B,A con alfa de 0 a 128 (0x80 = opaco), equivalente a PSMCT32.\nLos colores de vértice usan 0x80 como brillo normal cuando hay textura.\n" + DISCLAIMER

    override fun console(p: Project, o: ExportOptions, files: LinkedHashMap<String, ByteArray>, warn: MutableList<String>) {
        val l = Bake.objects(p, o); val k = o.unitsPerMeter ?: 1f; val c = CWriter("MAPA_PS2_H"); val tn = Names(); val texIdx = HashMap<String, Int>(); val rows = ArrayList<String>()
        for (t in Bake.usedTextures(p, l)) {
            var im = t.image; val w = TexOps.pow2Ceil(im.w).coerceAtMost(1024); val h = TexOps.pow2Ceil(im.h).coerceAtMost(1024)
            if (w != im.w || h != im.h) { warn.add("«${t.name}» se ajustó de ${im.w}×${im.h} a ${w}×$h (potencias de 2)"); im = TexOps.smooth(im, w, h) }
            val b = ByteArray(w * h * 4); for (i in im.px.indices) { val x = im.px[i]; b[i * 4] = x.cr.toByte(); b[i * 4 + 1] = x.cg.toByte(); b[i * 4 + 2] = x.cb.toByte(); b[i * 4 + 3] = ((x.ca * 128 + 127) / 255).toByte() }
            val name = tn.of(t.id, t.name); files["gs/$name.rgba"] = b; texIdx[t.id] = rows.size; rows.add("{${q("$name.rgba")},$w,$h}")
        }
        files["mc_types.h"] = types.toByteArray()
        val nm = Names(); val cache = HashMap<String, Pair<String, Int>>(); val objs = ArrayList<String>()
        fun batches(name: String, ob: SceneObject, mesh: Mesh): Pair<String, Int> = cache.getOrPut(ob.materials.toString() + System.identityHashCode(mesh)) {
            val rowsB = ArrayList<String>()
            Bake.parts(p, ob, mesh).forEachIndexed { i, part -> val m = part.mesh; val f = MeshOps.flat(m); val tex = part.material?.textureId?.let { texIdx[it] } ?: -1; val base = part.material?.color ?: rgb(200, 200, 200)
                c.arr("MC_Vertex ${name}_b$i", f.map { v -> val x = SoftRenderer.mul(base, m.col?.get(v) ?: -1); fun s(q: Int) = if (tex >= 0) (q + 1) / 2 else q
                    "{{${fl(m.pos[v * 3] * k)},${fl(m.pos[v * 3 + 1] * k)},${fl(m.pos[v * 3 + 2] * k)},1.0f},{${fl(m.nrm[v * 3])},${fl(m.nrm[v * 3 + 1])},${fl(m.nrm[v * 3 + 2])},0.0f},{${fl(m.uv[v * 2])},${fl(m.uv[v * 2 + 1])}},{${s(x.cr)},${s(x.cg)},${s(x.cb)},${(x.ca * 128 + 127) / 255}}}" }, 1)
                val fg = (when (part.material?.alpha) { AlphaMode.BLEND -> 1; AlphaMode.CUTOUT -> 16; else -> 0 }) or (if (part.material?.doubleSided == true) 2 else 0) or (if (part.material?.shading == Shading.UNLIT) 4 else 0) or (if (part.material?.shading == Shading.GOURAUD) 8 else 0)
                rowsB.add("{$tex,$fg,${f.size},${name}_b$i}") }
            c.arr("MC_Batch ${name}_batches", rowsB, 1); name to rowsB.size }
        for (ob in l) { val id = nm.of(ob.id, "o_" + ob.name); val (b, n) = batches(id, ob, p.meshOf(ob)!!); val lods = ob.lods.take(2).mapIndexedNotNull { i, x -> p.meshMap[x.meshId]?.let { a -> val (bb, nn) = batches("${id}_lod${i + 1}", ob, a.mesh); "{${fl(x.distance * k)},$nn,${bb}_batches}" } }
            val mt = ob.matrix.copyOf(); for (i in 12..14) mt[i] *= k
            objs.add("{${q(ob.name)},{${mt.joinToString(",") { fl(it) }}},$n,${b}_batches,${lods.size},{${(lods + List(2 - lods.size) { "{0.0f,0,0}" }).joinToString(",")}}}") }
        c.arr("MC_Texture mc_textures", rows, 1); c.arr("MC_Object mc_objects", objs, 1)
        fun v4(v: Vec3) = "{${fl(v.x * k)},${fl(v.y * k)},${fl(v.z * k)},1.0f}"
        c.arr("MC_Collision mc_collisions", p.collisions.map { "{${v4(it.pos)},${v4(it.size)},${fl(it.rotY)},${it.kind.ordinal},${it.shape.ordinal},${fl(it.value)},${q(it.name)},${q(it.event)}}" }, 1)
        // Triángulos de colisión de formas MESH, listos para recorrer.
        val tris = ArrayList<String>(); p.collisions.forEachIndexed { i, x -> if (x.shape == CollisionShape.MESH) collisionMesh(p, x)?.let { m -> val f = MeshOps.flat(m); for (t in f.indices step 3) tris.add("{{${(0..2).joinToString(",") { v4(m.p(f[t + it])) }}},$i,{0,0,0}}") } }
        c.arr("MC_ColTri mc_collision_tris", tris, 1)
        c.arr("MC_Marker mc_markers", p.markers.map { "{${v4(it.pos)},${v4(it.size)},${fl(it.rotY)},${it.type.ordinal},${fl(if (it.type == MarkerType.LIGHT) it.value * k else it.value)},{${it.color.cr},${it.color.cg},${it.color.cb},128},${q(it.name)},${q(it.tag)}}" }, 1)
        val pts = ArrayList<String>(); p.markers.forEachIndexed { i, m -> m.points.forEach { pts.add("{${v4(it)},$i,{0,0,0}}") } }; c.arr("MC_RoutePoint mc_route_points", pts, 2)
        val s = p.settings; val d = s.sunDir()
        c.sb.append("static const MC_Environment mc_environment = {{${fl(d.x)},${fl(d.y)},${fl(d.z)},0.0f},{${s.ambient.cr},${s.ambient.cg},${s.ambient.cb},128},{${s.sunColor.cr},${s.sunColor.cg},${s.sunColor.cb},128},{${s.sky.cr},${s.sky.cg},${s.sky.cb},128},{${s.fogColor.cr},${s.fogColor.cg},${s.fogColor.cb},128},${if (s.fog) 1 else 0},${fl(s.fogNear * k)},${fl(s.fogFar * k)}};\n")
        c.sb.append("#define MC_TEXTURE_COUNT ${rows.size}\n#define MC_OBJECT_COUNT ${objs.size}\n#define MC_COLLISION_COUNT ${p.collisions.size}\n#define MC_COLLISION_TRI_COUNT ${tris.size}\n#define MC_MARKER_COUNT ${p.markers.size}\n#define MC_ROUTE_POINT_COUNT ${pts.size}\n")
        files["mapa.h"] = c.end()
        if (files["mapa.h"]!!.size > 8 * 1024 * 1024) warn.add("mapa.h pesa ${files["mapa.h"]!!.size / 1048576} MB: conviene exportar el nivel por partes")
    }

    private val types = """/* Tipos de mapa.h para PS2 (ps2sdk / gsKit). */
#ifndef MC_TYPES_H
#define MC_TYPES_H
#define MC_ALIGN16 __attribute__((aligned(16)))
typedef struct { float pos[4]; float normal[4]; float st[2]; unsigned char rgba[4]; } MC_ALIGN16 MC_Vertex;
/* flags: 1 transparente, 2 doble cara, 4 sin luz, 8 Gouraud, 16 recorte por alfa. vertex_count siempre es multiplo de 3 */
typedef struct { int tex; int flags; int vertex_count; const MC_Vertex *verts; } MC_Batch;
typedef struct { const char *file; int w, h; } MC_Texture;
typedef struct { float distance; int batch_count; const MC_Batch *batches; } MC_Lod;
/* matrix: 4x4 por columnas (OpenGL): v' = M * v */
typedef struct { const char *name; float matrix[16]; int batch_count; const MC_Batch *batches; int lod_count; MC_Lod lods[2]; } MC_Object;
/* kind: ${CollisionKind.entries.joinToString { "${it.ordinal} ${it.name}" }}. shape: 0 BOX, 1 CYLINDER, 2 MESH. size = medidas totales; rot_y en grados */
typedef struct { float pos[4]; float size[4]; float rot_y; int kind, shape; float value; const char *name; const char *event; } MC_Collision;
typedef struct { float v[3][4]; int collision; int pad[3]; } MC_ColTri;
/* type: ${MarkerType.entries.joinToString { "${it.ordinal} ${it.name}" }} */
typedef struct { float pos[4]; float size[4]; float rot_y; int type; float value; unsigned char rgba[4]; const char *name; const char *tag; } MC_Marker;
typedef struct { float pos[4]; int marker; int pad[3]; } MC_RoutePoint;
typedef struct { float sun_dir[4]; unsigned char ambient[4], sun[4], sky[4], fog[4]; int fog_on; float fog_near, fog_far; } MC_Environment;
#endif
"""
}
