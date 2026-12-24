package com.mapcreator.objects

import com.mapcreator.core.*
import com.mapcreator.textures.Pattern
import com.mapcreator.textures.TexOps
import com.mapcreator.textures.TextureGen

/** Material base: se crea una sola vez por proyecto y se comparte entre objetos. */
enum class Stock(val label: String, val pattern: Pattern, val color: Int = pattern.base, val alpha: AlphaMode = AlphaMode.OPAQUE, val shading: Shading = Shading.GOURAUD, val repeat: Float = 1f, val double: Boolean = false) {
    CRATE("Cajón", Pattern.CRATE), WOOD("Madera", Pattern.WOOD), METAL("Metal", Pattern.METAL), STEEL("Acero oscuro", Pattern.METAL, rgb(74, 80, 86)), RED("Chapa roja", Pattern.CONTAINER), BLUE("Chapa azul", Pattern.CONTAINER, rgb(52, 92, 138)),
    BARK("Corteza", Pattern.WOOD, rgb(96, 70, 48)), LEAVES("Follaje", Pattern.LEAVES, alpha = AlphaMode.CUTOUT, double = true), PINE("Follaje oscuro", Pattern.LEAVES, rgb(46, 88, 52), AlphaMode.CUTOUT, double = true), ROCK("Roca", Pattern.ROCK),
    GLASS("Vidrio", Pattern.GLASS), CONCRETE("Hormigón", Pattern.CONCRETE, repeat = .5f), BRICK("Ladrillo", Pattern.BRICK, repeat = .5f), PLASTER("Revoque", Pattern.PLASTER, repeat = .5f), ROOF("Azotea", Pattern.ASPHALT, repeat = .5f),
    TILES("Baldosas", Pattern.TILES, repeat = .5f), GRASS("Césped", Pattern.GRASS, repeat = .25f), ASPHALT("Asfalto", Pattern.ASPHALT), CURB("Cordón", Pattern.CONCRETE, rgb(168, 166, 160)), RUBBER("Goma", Pattern.NOISE, rgb(34, 34, 36)),
    CAR("Pintura vehículo", Pattern.SOLID, rgb(156, 40, 36)), CAMO("Camuflaje", Pattern.CAMO), SANDBAG("Arpillera", Pattern.SAND, rgb(158, 140, 100)), HAZARD("Peligro", Pattern.HAZARD), FABRIC("Tela", Pattern.NOISE, rgb(72, 88, 112)),
    DOOR("Puerta de madera", Pattern.WOOD, rgb(110, 70, 42)), WATER("Agua", Pattern.WATER, repeat = .25f, shading = Shading.UNLIT)
}

class Prefab(val id: String, val name: String, val category: String, val role: Role, val slots: Map<String, Stock>, val build: (Gen) -> Mesh)

object Prefabs {
    private fun make(f: MeshBuilder.() -> Unit): Mesh = MeshOps.compact(MeshBuilder().apply(f).build())
    private fun seg(g: Gen, a: Int, b: Int) = if (g == Gen.PS1) a else b
    private fun MeshBuilder.bx(s: String, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, fit: Boolean = false) = box(s, Vec3(x0, y0, z0), Vec3(x1, y1, z1), fit)
    /** Cilindro acostado sobre el eje X. */
    private fun MeshBuilder.wheel(s: String, x: Float, y: Float, z: Float, r: Float, w: Float, n: Int) { m = Mat4.trs(Vec3(x + w / 2, y, z), Vec3(0f, 0f, 90f), Vec3.ONE); cylinder(s, 0f, 0f, 0f, r, r, w, n); m = null }

    const val BOXES = "Cajas"; const val BARRELS = "Barriles"; const val TREES = "Árboles"; const val ROCKS = "Rocas"; const val DOORS = "Puertas"; const val WINDOWS = "Ventanas"
    const val WALLS = "Paredes"; const val STAIRS = "Escaleras"; const val VEHICLES = "Vehículos"; const val CONTAINERS = "Contenedores"; const val FURNITURE = "Muebles"; const val MILITARY = "Militar"

    val all: List<Prefab> = listOf(
        Prefab("crate", "Cajón de madera", BOXES, Role.OBSTACLE, mapOf("a" to Stock.CRATE)) { make { bx("a", -.5f, 0f, -.5f, .5f, 1f, .5f, true) } },
        Prefab("crates", "Pila de cajones", BOXES, Role.OBSTACLE, mapOf("a" to Stock.CRATE)) { make { bx("a", -1f, 0f, -.5f, 0f, 1f, .5f, true); bx("a", .04f, 0f, -.45f, 1f, .96f, .5f, true)
            m = Mat4.trs(Vec3(-.05f, 1f, 0f), Vec3(0f, 18f, 0f), Vec3.ONE); bx("a", -.45f, 0f, -.45f, .45f, .9f, .45f, true); m = null } },
        Prefab("metalbox", "Caja metálica", BOXES, Role.OBSTACLE, mapOf("a" to Stock.METAL, "b" to Stock.STEEL)) { make { bx("a", -.6f, 0f, -.35f, .6f, .55f, .35f, true); bx("b", -.63f, .55f, -.38f, .63f, .65f, .38f, true) } },
        Prefab("barrel", "Barril", BARRELS, Role.OBSTACLE, mapOf("a" to Stock.BLUE, "b" to Stock.STEEL)) { g -> make { val n = seg(g, 6, 14); cylinder("a", 0f, 0f, 0f, .3f, .3f, .9f, n, "b", uRep = 1f); if (g == Gen.PS2) for (y in floatArrayOf(.28f, .58f)) cylinder("b", 0f, y, 0f, .32f, .32f, .04f, n) } },
        Prefab("barrelred", "Barril explosivo", BARRELS, Role.OBSTACLE, mapOf("a" to Stock.RED, "b" to Stock.HAZARD)) { g -> make { val n = seg(g, 6, 14); cylinder("a", 0f, 0f, 0f, .3f, .3f, .9f, n); cylinder("b", 0f, .35f, 0f, .31f, .31f, .22f, n, null, uRep = 2f) } },
        Prefab("tree", "Árbol", TREES, Role.DECOR, mapOf("t" to Stock.BARK, "h" to Stock.LEAVES)) { g -> make { val n = seg(g, 4, 8); cylinder("t", 0f, 0f, 0f, .2f, .12f, 2.2f, n, null)
            if (g == Gen.PS1) for (a in floatArrayOf(0f, 90f)) { m = Mat4.trs(Vec3(0f, 1.5f, 0f), Vec3(0f, a, 0f), Vec3.ONE); quad("h", Vec3(-1.4f, 0f, 0f), Vec3(1.4f, 0f, 0f), Vec3(1.4f, 2.6f, 0f), Vec3(-1.4f, 2.6f, 0f)); m = null }
            else { cylinder("h", 0f, 1.5f, 0f, .7f, 1.5f, .8f, 10, uRep = 3f); cylinder("h", 0f, 2.3f, 0f, 1.5f, 1.2f, .9f, 10, null, uRep = 3f); cylinder("h", 0f, 3.2f, 0f, 1.2f, .3f, .8f, 10, uRep = 3f) } } },
        Prefab("pine", "Pino", TREES, Role.DECOR, mapOf("t" to Stock.BARK, "h" to Stock.PINE)) { g -> make { val n = seg(g, 5, 9); cylinder("t", 0f, 0f, 0f, .16f, .1f, 1f, 4, null)
            val k = seg(g, 2, 4); for (i in 0 until k) cylinder("h", 0f, .8f + i * 3.4f / k, 0f, 1.35f * (1 - i * .6f / k), if (i == k - 1) 0f else .3f, 3.4f / k + .5f, n, null, uRep = 2f) } },
        Prefab("rock", "Roca", ROCKS, Role.OBSTACLE, mapOf("a" to Stock.ROCK)) { g -> rock(seg(g, 0, 1), 3, 1f, .75f, .85f) },
        Prefab("rockbig", "Roca grande", ROCKS, Role.OBSTACLE, mapOf("a" to Stock.ROCK)) { g -> rock(seg(g, 0, 2), 11, 2.2f, 1.7f, 1.8f) },
        Prefab("door", "Puerta con marco", DOORS, Role.DECOR, mapOf("d" to Stock.DOOR, "m" to Stock.STEEL)) { g -> make { bx("m", -.6f, 0f, -.12f, -.5f, 2.2f, .12f); bx("m", .5f, 0f, -.12f, .6f, 2.2f, .12f); bx("m", -.6f, 2.1f, -.12f, .6f, 2.2f, .12f); bx("d", -.5f, 0f, -.04f, .5f, 2.1f, .04f, true); if (g == Gen.PS2) for (z in floatArrayOf(-.09f, .05f)) bx("m", .36f, 1f, z, .44f, 1.05f, z + .04f) } },
        Prefab("doormetal", "Puerta blindada", DOORS, Role.DECOR, mapOf("d" to Stock.METAL, "m" to Stock.HAZARD)) { make { bx("m", -.9f, 0f, -.15f, -.75f, 2.4f, .15f); bx("m", .75f, 0f, -.15f, .9f, 2.4f, .15f); bx("m", -.9f, 2.25f, -.15f, .9f, 2.4f, .15f); bx("d", -.75f, 0f, -.06f, 0f, 2.25f, .06f, true); bx("d", 0f, 0f, -.06f, .75f, 2.25f, .06f, true) } },
        Prefab("window", "Ventana", WINDOWS, Role.DECOR, mapOf("v" to Stock.GLASS, "m" to Stock.WOOD)) { g -> make { bx("m", -.7f, 0f, -.08f, -.6f, 1.2f, .08f); bx("m", .6f, 0f, -.08f, .7f, 1.2f, .08f); bx("m", -.6f, 0f, -.08f, .6f, .1f, .08f); bx("m", -.6f, 1.1f, -.08f, .6f, 1.2f, .08f); bx("v", -.6f, .1f, -.02f, .6f, 1.1f, .02f, true); if (g == Gen.PS2) { bx("m", -.03f, .1f, -.05f, .03f, 1.1f, .05f); bx("m", -.6f, .57f, -.05f, .6f, .63f, .05f) } } },
        Prefab("wallwin", "Pared con ventana", WALLS, Role.WALL, mapOf("w" to Stock.BRICK, "v" to Stock.GLASS)) { make { bx("w", -2f, 0f, -.1f, 2f, 1f, .1f); bx("w", -2f, 2.2f, -.1f, 2f, 3f, .1f); bx("w", -2f, 1f, -.1f, -.8f, 2.2f, .1f); bx("w", .8f, 1f, -.1f, 2f, 2.2f, .1f); bx("v", -.8f, 1f, -.02f, .8f, 2.2f, .02f, true) } },
        Prefab("walldoor", "Pared con abertura", WALLS, Role.WALL, mapOf("w" to Stock.BRICK)) { make { bx("w", -2f, 0f, -.1f, -.8f, 3f, .1f); bx("w", .8f, 0f, -.1f, 2f, 3f, .1f); bx("w", -.8f, 2.2f, -.1f, .8f, 3f, .1f) } },
        Prefab("fence", "Alambrado", WALLS, Role.WALL, mapOf("m" to Stock.STEEL)) { g -> make { for (x in floatArrayOf(-2f, 0f, 1.92f)) bx("m", x, 0f, -.04f, x + .08f, 2.2f, .04f); val k = seg(g, 3, 6); for (i in 0..k) { val y = .1f + 2f * i / k; bx("m", -2f, y, -.015f, 2f, y + .04f, .015f) } } },
        Prefab("stairsmetal", "Escalera metálica", STAIRS, Role.NONE, mapOf("m" to Stock.METAL, "r" to Stock.STEEL)) { g -> make { val n = seg(g, 6, 10); for (i in 0 until n) { val y = 2.5f * (i + 1) / n; val z = 1.6f - 3.2f * i / n; bx("m", -.7f, y - .08f, z - 3.2f / n, .7f, y, z) }
            for (x in floatArrayOf(-.76f, .7f)) { quadBox("r", x, x + .06f, 1.6f, 0f, -1.6f, 2.5f, .22f); quadBox("r", x, x + .06f, 1.6f, 1.05f, -1.6f, 3.55f, .06f); for (t in floatArrayOf(.05f, .95f)) { val y = 2.5f * t; val z = 1.6f - 3.2f * t; bx("r", x, y, z - .03f, x + .06f, y + 1.05f, z + .03f) } } } },
        Prefab("ladder", "Escalera de mano", STAIRS, Role.NONE, mapOf("m" to Stock.STEEL)) { make { bx("m", -.3f, 0f, -.03f, -.24f, 3f, .03f); bx("m", .24f, 0f, -.03f, .3f, 3f, .03f); for (i in 0..8) { val y = .25f + i * .32f; bx("m", -.24f, y, -.02f, .24f, y + .04f, .02f) } } },
        Prefab("car", "Auto", VEHICLES, Role.OBSTACLE, mapOf("c" to Stock.CAR, "v" to Stock.GLASS, "r" to Stock.RUBBER)) { g -> make { bx("c", -.85f, .32f, -2.05f, .85f, .85f, 2.05f); taper("v", .78f, .85f, -1.1f, 1.45f, .6f, 1.38f, -.6f, .95f); bx("c", -.6f, 1.38f, -.6f, .6f, 1.42f, .95f)
            bx("r", -.87f, .3f, 2.02f, .87f, .48f, 2.12f); bx("r", -.87f, .3f, -2.12f, .87f, .48f, -2.02f); for (x in floatArrayOf(-.92f, .7f)) for (z in floatArrayOf(-1.3f, 1.3f)) wheel("r", x, .33f, z, .33f, .22f, seg(g, 6, 12)) } },
        Prefab("truck", "Camión", VEHICLES, Role.OBSTACLE, mapOf("c" to Stock.CAMO, "v" to Stock.GLASS, "r" to Stock.RUBBER, "b" to Stock.STEEL)) { g -> make { bx("b", -1f, .55f, -3.3f, 1f, .8f, 3.1f); bx("c", -1.1f, .8f, -3.3f, 1.1f, 2.7f, .9f); bx("c", -1.05f, .8f, 1.1f, 1.05f, 1.6f, 3.1f); taper("v", 1f, 1.6f, 1.1f, 2.6f, .95f, 2.35f, 1.15f, 2.2f); bx("c", -.96f, 2.35f, 1.14f, .96f, 2.42f, 2.22f)
            for (x in floatArrayOf(-1.12f, .82f)) for (z in floatArrayOf(-2.5f, -1.5f, 2.2f)) wheel("r", x, .48f, z, .48f, .3f, seg(g, 6, 12)) } },
        Prefab("container", "Contenedor", CONTAINERS, Role.OBSTACLE, mapOf("a" to Stock.RED, "b" to Stock.STEEL)) { g -> container(g, false) },
        Prefab("containeropen", "Contenedor abierto", CONTAINERS, Role.OBSTACLE, mapOf("a" to Stock.BLUE, "b" to Stock.STEEL)) { g -> container(g, true) },
        Prefab("dumpster", "Volquete", CONTAINERS, Role.OBSTACLE, mapOf("a" to Stock.METAL, "b" to Stock.STEEL)) { make { bx("a", -1f, .12f, -.6f, 1f, 1.2f, .6f, true); bx("b", -1.05f, 1.2f, -.65f, 1.05f, 1.3f, .65f); for (x in floatArrayOf(-.9f, .75f)) for (z in floatArrayOf(-.5f, .35f)) bx("b", x, 0f, z, x + .15f, .12f, z + .15f) } },
        Prefab("table", "Mesa", FURNITURE, Role.OBSTACLE, mapOf("a" to Stock.WOOD)) { make { bx("a", -.8f, .7f, -.45f, .8f, .76f, .45f); for (x in floatArrayOf(-.76f, .68f)) for (z in floatArrayOf(-.41f, .33f)) bx("a", x, 0f, z, x + .08f, .7f, z + .08f) } },
        Prefab("chair", "Silla", FURNITURE, Role.OBSTACLE, mapOf("a" to Stock.WOOD)) { make { bx("a", -.22f, .42f, -.22f, .22f, .47f, .22f); for (x in floatArrayOf(-.22f, .17f)) { bx("a", x, 0f, .17f, x + .05f, .42f, .22f); bx("a", x, 0f, -.22f, x + .05f, .95f, -.17f) }; bx("a", -.17f, .65f, -.215f, .17f, .92f, -.18f) } },
        Prefab("bed", "Cama", FURNITURE, Role.OBSTACLE, mapOf("a" to Stock.STEEL, "t" to Stock.FABRIC, "p" to Stock.PLASTER)) { make { bx("a", -.5f, .2f, -1f, .5f, .32f, 1f); bx("t", -.48f, .32f, -.98f, .48f, .5f, .98f); bx("p", -.35f, .5f, -.92f, .35f, .6f, -.58f); for (z in floatArrayOf(-1.04f, .98f)) bx("a", -.5f, 0f, z, .5f, .85f, z + .06f) } },
        Prefab("shelf", "Estantería", FURNITURE, Role.OBSTACLE, mapOf("a" to Stock.METAL)) { g -> make { for (x in floatArrayOf(-.75f, .7f)) bx("a", x, 0f, -.25f, x + .05f, 2f, .25f); val n = seg(g, 3, 4); for (i in 0..n) { val y = .05f + 1.88f * i / n; bx("a", -.7f, y, -.25f, .7f, y + .05f, .25f) } } },
        Prefab("sofa", "Sofá", FURNITURE, Role.OBSTACLE, mapOf("t" to Stock.FABRIC)) { make { bx("t", -.9f, .08f, -.4f, .9f, .42f, .42f); bx("t", -.9f, .42f, -.42f, .9f, .88f, -.18f); for (x in floatArrayOf(-1.08f, .9f)) bx("t", x, .08f, -.42f, x + .18f, .62f, .42f) } },
        Prefab("sandbags", "Bolsas de arena", MILITARY, Role.OBSTACLE, mapOf("s" to Stock.SANDBAG)) { g -> make { val rows = 4; for (r in 0 until rows) { val n = if (r % 2 == 0) 4 else 3; val y = r * .24f
            if (g == Gen.PS1) taperAt("s", -.55f * n / 2, .55f * n / 2, y, y + .24f, .22f, .04f) else for (i in 0 until n) { val x = -.55f * n / 2 + i * .55f; taperAt("s", x + .01f, x + .54f, y, y + .24f, .23f, .05f) } } } },
        Prefab("jersey", "Barrera de hormigón", MILITARY, Role.OBSTACLE, mapOf("a" to Stock.CONCRETE)) { make { taper("a", 1.5f, 0f, -.35f, .35f, 1.5f, .3f, -.18f, .18f); taper("a", 1.5f, .3f, -.18f, .18f, 1.5f, .95f, -.1f, .1f) } },
        Prefab("ammo", "Caja de munición", MILITARY, Role.OBSTACLE, mapOf("a" to Stock.CAMO, "b" to Stock.STEEL)) { make { bx("a", -.45f, 0f, -.22f, .45f, .32f, .22f); bx("a", -.47f, .32f, -.24f, .47f, .4f, .24f); for (x in floatArrayOf(-.3f, .22f)) bx("b", x, .24f, .22f, x + .08f, .38f, .26f) } },
        Prefab("tower", "Torre de vigilancia", MILITARY, Role.OBSTACLE, mapOf("w" to Stock.WOOD, "s" to Stock.STEEL, "r" to Stock.ROOF)) { make { for (x in floatArrayOf(-1.2f, 1.05f)) for (z in floatArrayOf(-1.2f, 1.05f)) bx("s", x, 0f, z, x + .15f, 6.2f, z + .15f); bx("w", -1.4f, 3.8f, -1.4f, 1.4f, 3.95f, 1.4f)
            bx("w", -1.4f, 3.95f, -1.4f, 1.4f, 4.9f, -1.32f); bx("w", -1.4f, 3.95f, 1.32f, 1.4f, 4.9f, 1.4f); bx("w", -1.4f, 3.95f, -1.32f, -1.32f, 4.9f, 1.32f); bx("w", 1.32f, 3.95f, -1.32f, 1.4f, 4.9f, .3f); bx("r", -1.6f, 6.2f, -1.6f, 1.6f, 6.35f, 1.6f)
            for (i in 0..10) { val y = .25f + i * .34f; bx("s", 1.25f, y, .45f, 1.3f, y + .04f, .95f) } } },
        Prefab("bunker", "Búnker", MILITARY, Role.OBSTACLE, mapOf("a" to Stock.CONCRETE)) { make { bx("a", -2.5f, 0f, 1.6f, 2.5f, 1.2f, 2f); bx("a", -2.5f, 1.6f, 1.6f, 2.5f, 2.2f, 2f); bx("a", -2.5f, 1.2f, 1.6f, -2f, 1.6f, 2f); bx("a", 2f, 1.2f, 1.6f, 2.5f, 1.6f, 2f)
            bx("a", -2.5f, 0f, -2f, -2.1f, 2.2f, 1.6f); bx("a", 2.1f, 0f, -2f, 2.5f, 2.2f, 1.6f); bx("a", -2.1f, 0f, -2f, .4f, 2.2f, -1.6f); bx("a", 1.6f, 0f, -2f, 2.1f, 2.2f, -1.6f); bx("a", -2.7f, 2.2f, -2.2f, 2.7f, 2.5f, 2.2f) } },
        Prefab("hedgehog", "Erizo antitanque", MILITARY, Role.OBSTACLE, mapOf("a" to Stock.STEEL)) { make { for (r in listOf(Vec3(45f, 0f, 35f), Vec3(-45f, 60f, 35f), Vec3(0f, 30f, -55f))) { m = Mat4.trs(Vec3(0f, .62f, 0f), r, Vec3.ONE); bx("a", -.07f, -.85f, -.07f, .07f, .85f, .07f) }; m = null } }
    )
    val categories = all.map { it.category }.distinct()

    private fun MeshBuilder.taper(s: String, x0: Float, y0: Float, za: Float, zb: Float, x1: Float, y1: Float, zc: Float, zd: Float) = hex(s,
        Vec3(-x0, y0, zb), Vec3(x0, y0, zb), Vec3(x0, y0, za), Vec3(-x0, y0, za), Vec3(-x1, y1, zd), Vec3(x1, y1, zd), Vec3(x1, y1, zc), Vec3(-x1, y1, zc))
    private fun MeshBuilder.taperAt(s: String, xa: Float, xb: Float, y0: Float, y1: Float, z: Float, e: Float) = hex(s,
        Vec3(xa, y0, z), Vec3(xb, y0, z), Vec3(xb, y0, -z), Vec3(xa, y0, -z), Vec3(xa + e, y1, z - e), Vec3(xb - e, y1, z - e), Vec3(xb - e, y1, -z + e), Vec3(xa + e, y1, -z + e))
    /** Prisma de 8 vértices: base (4) y tapa (4), en el mismo orden. */
    private fun MeshBuilder.hex(s: String, a: Vec3, b: Vec3, c: Vec3, d: Vec3, e: Vec3, f: Vec3, g: Vec3, h: Vec3) { quad(s, a, b, f, e); quad(s, b, c, g, f); quad(s, c, d, h, g); quad(s, d, a, e, h); quad(s, e, f, g, h); quad(s, d, c, b, a) }
    /** Viga inclinada en el plano YZ. */
    private fun MeshBuilder.quadBox(s: String, xa: Float, xb: Float, z0: Float, y0: Float, z1: Float, y1: Float, t: Float) = hex(s,
        Vec3(xa, y0, z0), Vec3(xb, y0, z0), Vec3(xb, y1, z1), Vec3(xa, y1, z1), Vec3(xa, y0 + t, z0), Vec3(xb, y0 + t, z0), Vec3(xb, y1 + t, z1), Vec3(xa, y1 + t, z1))

    private fun container(g: Gen, open: Boolean) = make {
        val x = 1.2f; val z = 3f; val h = 2.5f; val t = .08f
        if (!open) bx("a", -x, .1f, -z, x, h, z) else { bx("a", -x, .1f, -z, -x + t, h, z); bx("a", x - t, .1f, -z, x, h, z); bx("a", -x + t, h - t, -z, x - t, h, z); bx("a", -x + t, .1f, -z, x - t, .1f + t, z); bx("a", -x + t, .1f + t, -z, x - t, h - t, -z + t) }
        if (g == Gen.PS2 || open) for (sx in floatArrayOf(-x - .04f, x - .06f)) for (sz in floatArrayOf(-z - .04f, z - .06f)) bx("b", sx, 0f, sz, sx + .1f, h + .06f, sz + .1f)
        if (!open && g == Gen.PS2) for (k in floatArrayOf(-.7f, -.2f, .15f, .65f)) bx("b", k, .2f, z, k + .05f, h - .1f, z + .05f)
    }

    private fun rock(level: Int, seed: Int, sx: Float, sy: Float, sz: Float): Mesh {
        // Octaedro subdividido y deformado con ruido determinista.
        val b = MeshBuilder(); val p = listOf(Vec3(0f, 1f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f), Vec3(-1f, 0f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, -1f, 0f))
        for (i in 0..3) { val a = p[1 + i]; val c = p[1 + (i + 1) % 4]; b.tri("a", p[0], c, a); b.tri("a", p[5], a, c) }
        var m = b.build(); repeat(level + 1) { m = MeshOps.subdivide(m, 0f) }
        val pos = m.pos.copyOf()
        for (i in 0 until m.vertexCount) {
            val n = m.p(i).normalized(); val h = java.lang.Float.floatToIntBits(Math.round(n.x * 50) * 7.13f + Math.round(n.y * 50) * 3.71f + Math.round(n.z * 50) * 11.9f + seed) * 1103515245
            val k = .84f + ((h ushr 16) and 255) / 255f * .3f
            pos[i * 3] = n.x * k * sx * .5f; pos[i * 3 + 1] = maxOf(-.25f, n.y * k) * sy * .7f + .25f * sy * .7f; pos[i * 3 + 2] = n.z * k * sz * .5f }
        return MeshOps.boxUv(MeshOps.recomputeNormals(m.with(pos = pos), if (level == 0) 0f else 50f), .5f)
    }

    /** Devuelve el proyecto con el material de stock disponible y su id. */
    fun material(p: Project, s: Stock, gen: Gen): Pair<Project, String> {
        val name = "${s.label} ${gen.name}"
        p.materials.firstOrNull { it.name == name }?.let { return p to it.id }
        val solid = s.pattern == Pattern.SOLID
        var q = p; var tid: String? = null
        if (!solid) {
            val img = TextureGen.make(s.pattern, if (gen == Gen.PS1) 64 else 128, s.color)
            val t = TextureAsset(newId("tx"), name, if (gen == Gen.PS1) TexOps.toBits(img, 4, true, false) else img, gen, if (gen == Gen.PS1) 4 else 32)
            q = q.copy(textures = q.textures + t); tid = t.id
        }
        val m = Material(newId("mt"), name, tid, if (solid) s.color else -1, s.repeat, s.repeat, shading = if (gen == Gen.PS1 && s.shading == Shading.GOURAUD) Shading.FLAT else s.shading, alpha = s.alpha, doubleSided = s.double, gen = gen)
        return q.copy(materials = q.materials + m) to m.id
    }
}
