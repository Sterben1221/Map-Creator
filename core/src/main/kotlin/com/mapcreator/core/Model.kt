package com.mapcreator.core

import java.util.UUID

/** Plataforma de destino del proyecto. */
enum class Platform(val label: String, val short: String) {
    PS1("PlayStation 1", "PS1"), PS2("PlayStation 2", "PS2"), COMBINED("Combinado PS1 + PS2", "PS1+PS2")
}

/** Generación de origen de un recurso (independiente de la plataforma de destino). */
enum class Gen { PS1, PS2 }

enum class MapType(val label: String) { MAP_2D("Mapa 2D"), MAP_3D("Mapa 3D"), BOTH("2D y 3D") }

data class MeshAsset(val id: String, val name: String, val mesh: Mesh, val gen: Gen)

/** bits: 4/8 = con paleta, 16 = 15 bits por color, 32 = color completo. */
data class TextureAsset(val id: String, val name: String, val image: Image, val gen: Gen, val bits: Int = 32)

enum class Shading(val label: String) { FLAT("Plano"), GOURAUD("Suave (Gouraud)"), UNLIT("Sin luz") }
enum class AlphaMode(val label: String) { OPAQUE("Opaco"), CUTOUT("Recorte"), BLEND("Transparente") }

data class Material(
    val id: String, val name: String, val textureId: String? = null, val color: Int = -1,
    val repeatU: Float = 1f, val repeatV: Float = 1f, val offsetU: Float = 0f, val offsetV: Float = 0f, val rotation: Float = 0f,
    val shading: Shading = Shading.GOURAUD, val alpha: AlphaMode = AlphaMode.OPAQUE, val doubleSided: Boolean = false, val gen: Gen = Gen.PS2) {
    /** Transformación de UV: repetir, rotar alrededor del centro y desplazar. */
    fun uv(u: Float, v: Float): FloatArray {
        val a = rotation * Math.PI.toFloat() / 180f
        val c = kotlin.math.cos(a); val s = kotlin.math.sin(a)
        val x = u - .5f; val y = v - .5f
        return floatArrayOf((c * x - s * y + .5f) * repeatU + offsetU, (s * x + c * y + .5f) * repeatV + offsetV)
    }
}

/** Receta de una primitiva: permite cambiar medidas después de crearla. */
data class PrimSpec(val kind: PrimKind, val w: Float, val h: Float, val d: Float, val seg: Int, val extra: Float = 0f)

enum class PrimKind(val label: String, val w: Float, val h: Float, val d: Float, val seg: Int, val extra: Float, val extraLabel: String?) {
    PLANE("Plano", 4f, 0f, 4f, 1, 0f, null),
    CUBE("Cubo", 1f, 1f, 1f, 1, 0f, null),
    WALL("Pared", 4f, 3f, .2f, 1, 0f, null),
    FLOOR("Suelo", 8f, .1f, 8f, 1, 0f, null),
    CEILING("Techo", 8f, .1f, 8f, 1, 0f, null),
    STAIRS("Escalera", 2f, 2f, 3f, 8, 0f, null),
    PLATFORM("Plataforma", 3f, .5f, 3f, 1, .15f, "Borde"),
    RAMP("Rampa", 2f, 1f, 3f, 1, 0f, null),
    COLUMN("Columna", .8f, 3f, .8f, 8, .15f, "Base y capitel"),
    BUILDING("Edificio", 8f, 9f, 8f, 3, 0f, null),
    TERRAIN("Terreno", 32f, 3f, 32f, 16, 1f, "Semilla"),
    ROAD("Camino", 4f, .05f, 12f, 6, 0f, "Curva (grados)")
}

data class LodLevel(val meshId: String, val distance: Float)

enum class Role(val label: String) { NONE("General"), FLOOR("Suelo"), WALL("Pared"), CEILING("Techo"), OBSTACLE("Obstáculo"), DECOR("Decoración"), TERRAIN("Terreno") }
enum class Space(val label: String) { ANY("Sin definir"), INTERIOR("Interior"), EXTERIOR("Exterior") }

data class SceneObject(
    val id: String, val name: String, val meshId: String, val category: String = "Construcción",
    val pos: Vec3 = Vec3.ZERO, val rot: Vec3 = Vec3.ZERO, val scale: Vec3 = Vec3.ONE,
    val layerId: String = Layer.DEFAULT, val groupId: String? = null, val materials: Map<String, String> = emptyMap(),
    val visible: Boolean = true, val locked: Boolean = false, val gen: Gen = Gen.PS2, val role: Role = Role.NONE,
    val space: Space = Space.ANY, val prim: PrimSpec? = null, val lods: List<LodLevel> = emptyList()) {
    val matrix: FloatArray by lazy { Mat4.trs(pos, rot, scale) }
}

data class Layer(val id: String, val name: String, val visible: Boolean = true, val locked: Boolean = false) {
    companion object { const val DEFAULT = "capa0" }
}

enum class CollisionShape(val label: String) { BOX("Caja"), CYLINDER("Cilindro"), MESH("Geometría simplificada") }

enum class CollisionKind(val label: String, val color: Int) {
    WALKABLE("Transitable", 0xFF4CD37A.toInt()), BLOCKED("Bloqueada", 0xFFFF5A4D.toInt()), DAMAGE("Daño", 0xFFFF9F2E.toInt()),
    WATER("Agua", 0xFF3FA9FF.toInt()), TRIGGER("Activación", 0xFFC77DFF.toInt())
}

/** Volumen físico. pos = centro; size = ancho, alto, profundidad totales (cilindro: diámetro en X y Z). */
data class Collision(
    val id: String, val name: String, val shape: CollisionShape, val kind: CollisionKind, val pos: Vec3, val size: Vec3, val rotY: Float = 0f,
    val meshId: String? = null, val objectId: String? = null, val value: Float = 0f, val event: String = "")

enum class MarkerType(val label: String, val color: Int, val zone: Boolean) {
    PLAYER_SPAWN("Aparición del jugador", 0xFF4CD37A.toInt(), false), ENEMY_SPAWN("Aparición de enemigo", 0xFFFF5A4D.toInt(), false),
    ITEM_SPAWN("Aparición de objeto", 0xFFFFD23F.toInt(), false), CHECKPOINT("Punto de control", 0xFF36D6E7.toInt(), true),
    OBJECTIVE("Objetivo", 0xFFFF7BD5.toInt(), false), DOOR("Puerta", 0xFFC58B4A.toInt(), true), LADDER("Escalera", 0xFFE0E0E0.toInt(), true),
    INTERACT("Zona de interacción", 0xFFC77DFF.toInt(), true), COMBAT("Zona de combate", 0xFFFF7A2E.toInt(), true),
    SAFE("Zona segura", 0xFF7BE495.toInt(), true), ROUTE("Ruta de navegación", 0xFF5AA9FF.toInt(), false), LIGHT("Luz puntual", 0xFFFFF1A8.toInt(), false)
}

/** Elemento de juego. En ROUTE, points son los puntos del recorrido en coordenadas del mundo. */
data class Marker(
    val id: String, val name: String, val type: MarkerType, val pos: Vec3, val rotY: Float = 0f, val size: Vec3 = Vec3(2f, 2f, 2f),
    val tag: String = "", val value: Float = 0f, val color: Int = type.color, val points: List<Vec3> = emptyList(), val loop: Boolean = false)

enum class Side(val dx: Int, val dz: Int) { NORTH(0, -1), SOUTH(0, 1), EAST(1, 0), WEST(-1, 0);
    val opposite get() = when (this) { NORTH -> SOUTH; SOUTH -> NORTH; EAST -> WEST; WEST -> EAST }
}

/** Abertura en una pared: offset desde el centro de la pared, a lo largo de X (norte/sur) o Z (este/oeste). */
data class Doorway(val side: Side, val offset: Float, val width: Float = 1.6f, val height: Float = 2.2f)

/** Habitación paramétrica: pos = centro del suelo; w/h/d = medidas interiores. Sus piezas son objetos con groupId = id. */
data class Room(val id: String, val name: String, val pos: Vec3, val w: Float, val h: Float, val d: Float,
    val doors: List<Doorway> = emptyList(), val ceiling: Boolean = true, val corridor: Boolean = false)

data class RoomLink(val a: String, val b: String)

// ---------- Mapa 2D ----------

/** Bloque del juego de tiles. height > 0 = bloque sólido al generar el 3D; 0 = suelo. */
data class Tile(val id: Int, val name: String, val color: Int, val textureId: String? = null, val height: Float = 0f)

/** cells: id de tile por celda (0 = vacía), por filas. */
data class TileLayer(val id: String, val name: String, val cells: IntArray, val visible: Boolean = true, val locked: Boolean = false, val opacity: Float = 1f)

data class TileMap(
    val w: Int, val h: Int, val cell: Float = 1f, val tiles: List<Tile> = emptyList(), val layers: List<TileLayer> = emptyList(),
    /** 0 = sin colisión; n = CollisionKind.ordinal + 1 */
    val collision: ByteArray = ByteArray(w * h), val gridColor: Int = 0x55FFFFFF, val refTextureId: String? = null, val refOpacity: Float = .5f) {
    fun tile(id: Int) = tileMap[id]
    private val tileMap by lazy { tiles.associateBy { it.id } }
    companion object { const val MAX = 256 }
}

// ---------- Escena ----------

data class SceneSettings(
    val ambient: Int = rgb(110, 115, 130), val sunColor: Int = rgb(255, 244, 220), val sunYaw: Float = 40f, val sunPitch: Float = 55f,
    val sky: Int = rgb(38, 44, 56), val fog: Boolean = false, val fogColor: Int = rgb(38, 44, 56), val fogNear: Float = 15f, val fogFar: Float = 60f,
    /** Efectos visuales de época (solo vista previa, no alteran la geometría guardada). */
    val snapVertices: Boolean = false, val affineTextures: Boolean = false, val lowRes: Boolean = false, val dither: Boolean = false,
    val snapStrength: Int = 160, val gridSize: Float = 1f,
    /** Presupuesto orientativo de triángulos de toda la escena; no es un límite oficial de la consola. */
    val triBudget: Int = 20000) {
    fun sunDir(): Vec3 { val y = Math.toRadians(sunYaw.toDouble()); val p = Math.toRadians(sunPitch.toDouble())
        return Vec3((Math.sin(y) * Math.cos(p)).toFloat(), Math.sin(p).toFloat(), (Math.cos(y) * Math.cos(p)).toFloat()) }
    companion object {
        fun forPlatform(p: Platform) = when (p) {
            Platform.PS1 -> SceneSettings(snapVertices = true, affineTextures = true, lowRes = true, dither = true, triBudget = 3000, fog = true)
            Platform.PS2 -> SceneSettings(triBudget = 30000)
            Platform.COMBINED -> SceneSettings(triBudget = 30000)
        }
    }
}

/** Proyecto completo e inmutable: deshacer/rehacer consiste en guardar referencias a versiones anteriores. */
data class Project(
    val id: String, val name: String, val platform: Platform, val mapType: MapType, val created: Long, val modified: Long,
    val meshes: List<MeshAsset> = emptyList(), val textures: List<TextureAsset> = emptyList(), val materials: List<Material> = emptyList(),
    val objects: List<SceneObject> = emptyList(), val layers: List<Layer> = listOf(Layer(Layer.DEFAULT, "Principal")),
    val collisions: List<Collision> = emptyList(), val markers: List<Marker> = emptyList(), val rooms: List<Room> = emptyList(),
    val links: List<RoomLink> = emptyList(), val groups: Map<String, String> = emptyMap(), val map2d: TileMap, val settings: SceneSettings = SceneSettings.forPlatform(platform)) {
    val meshMap by lazy { meshes.associateBy { it.id } }
    val textureMap by lazy { textures.associateBy { it.id } }
    val materialMap by lazy { materials.associateBy { it.id } }
    val objectMap by lazy { objects.associateBy { it.id } }
    val layerMap by lazy { layers.associateBy { it.id } }

    fun meshOf(o: SceneObject) = meshMap[o.meshId]?.mesh
    fun isVisible(o: SceneObject) = o.visible && layerMap[o.layerId]?.visible != false
    fun isLocked(o: SceneObject) = o.locked || layerMap[o.layerId]?.locked == true
    fun materialOf(o: SceneObject, slot: String): Material? = (o.materials[slot] ?: o.materials["*"])?.let { materialMap[it] }

    fun bounds(o: SceneObject): Aabb? {
        val b = meshOf(o)?.takeIf { it.vertexCount > 0 }?.bounds ?: return null
        val c = ArrayList<Vec3>(8)
        for (i in 0..7) c.add(Mat4.point(o.matrix, Vec3(if (i and 1 == 0) b.min.x else b.max.x, if (i and 2 == 0) b.min.y else b.max.y, if (i and 4 == 0) b.min.z else b.max.z)))
        return Aabb.of(c)
    }
    fun sceneBounds(): Aabb? = objects.mapNotNull { bounds(it) }.reduceOrNull { a, b -> a.union(b) }
    val triCount: Int by lazy { objects.sumOf { if (isVisible(it)) meshOf(it)?.triCount ?: 0 else 0 } }

    companion object {
        fun create(name: String, platform: Platform, type: MapType, w: Int = 24, h: Int = 24, now: Long = System.currentTimeMillis()): Project {
            val tiles = listOf(
                Tile(1, "Suelo", rgb(120, 116, 104)), Tile(2, "Pared", rgb(150, 82, 62), height = 3f), Tile(3, "Césped", rgb(84, 130, 62)),
                Tile(4, "Agua", rgb(52, 110, 170)), Tile(5, "Cobertura", rgb(168, 134, 72), height = 1f), Tile(6, "Camino", rgb(84, 88, 96)))
            return Project(newId("p"), name, platform, type, now, now,
                map2d = TileMap(w, h, 1f, tiles, listOf(TileLayer("t0", "Base", IntArray(w * h)), TileLayer("t1", "Detalle", IntArray(w * h)))))
        }
    }
}

fun newId(prefix: String): String = prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
