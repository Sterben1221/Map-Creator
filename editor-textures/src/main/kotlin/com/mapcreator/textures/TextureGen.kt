package com.mapcreator.textures

import com.mapcreator.core.*
import kotlin.math.abs
import kotlin.math.sin

/** Texturas originales generadas por código; se repiten sin costura. */
enum class Pattern(val label: String, val base: Int) {
    SOLID("Color liso", rgb(150, 150, 150)), CHECKER("Damero", rgb(170, 170, 170)), NOISE("Ruido", rgb(130, 130, 130)), BRICK("Ladrillo", rgb(150, 78, 58)),
    CONCRETE("Hormigón", rgb(138, 136, 130)), METAL("Metal", rgb(118, 126, 134)), WOOD("Madera", rgb(140, 98, 58)), CRATE("Caja de madera", rgb(156, 112, 66)),
    TILES("Baldosas", rgb(160, 156, 146)), GRASS("Césped", rgb(82, 122, 56)), DIRT("Tierra", rgb(118, 90, 62)), SAND("Arena", rgb(196, 172, 120)), ROCK("Roca", rgb(116, 112, 106)),
    ASPHALT("Asfalto", rgb(70, 72, 76)), WATER("Agua", rgb(48, 104, 148)), CAMO("Camuflaje", rgb(92, 98, 64)), LEAVES("Follaje (recorte)", rgb(70, 116, 50)), GLASS("Vidrio", rgb(120, 170, 190)),
    CONTAINER("Chapa acanalada", rgb(170, 72, 48)), ROOF("Tejas", rgb(142, 70, 52)), PLASTER("Revoque", rgb(186, 176, 152)), HAZARD("Franjas de peligro", rgb(220, 180, 40))
}

object TextureGen {
    private fun hash(x: Int, y: Int, s: Int): Float { var h = x * 374761393 + y * 668265263 + s * 1274126177; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xFFFF) / 65535f }
    /** Ruido de valor periódico: p = celdas por lado. */
    private fun noise(u: Float, v: Float, p: Int, s: Int): Float {
        val x = u * p; val y = v * p; val xi = Math.floor(x.toDouble()).toInt(); val yi = Math.floor(y.toDouble()).toInt(); val fx = x - xi; val fy = y - yi
        fun g(a: Int, b: Int) = hash(Math.floorMod(a, p), Math.floorMod(b, p), s)
        val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
        return (g(xi, yi) * (1 - sx) + g(xi + 1, yi) * sx) * (1 - sy) + (g(xi, yi + 1) * (1 - sx) + g(xi + 1, yi + 1) * sx) * sy
    }
    private fun fbm(u: Float, v: Float, p: Int, s: Int) = noise(u, v, p, s) * .55f + noise(u, v, p * 2, s + 1) * .3f + noise(u, v, p * 4, s + 2) * .15f
    private fun shade(c: Int, k: Float) = rgb((c.cr * k).toInt(), (c.cg * k).toInt(), (c.cb * k).toInt())
    private fun lerp(a: Int, b: Int, t: Float) = rgb((a.cr + (b.cr - a.cr) * t).toInt(), (a.cg + (b.cg - a.cg) * t).toInt(), (a.cb + (b.cb - a.cb) * t).toInt())

    fun make(p: Pattern, size: Int, base: Int = p.base, seed: Int = 7): Image = Image(size, size, IntArray(size * size) { i ->
        val x = i % size; val y = i / size; val u = x.toFloat() / size; val v = y.toFloat() / size
        val grain = hash(x, y, seed); val g = .92f + grain * .16f
        when (p) {
            Pattern.SOLID -> base or (255 shl 24)
            Pattern.CHECKER -> if ((x * 4 / size + y * 4 / size) % 2 == 0) shade(base, 1f) else shade(base, .6f)
            Pattern.NOISE -> shade(base, .7f + fbm(u, v, 4, seed) * .6f)
            Pattern.BRICK -> { val r = (v * 8).toInt(); val uu = (u * 4 + if (r % 2 == 0) 0f else .5f); val fu = uu - uu.toInt(); val fv = v * 8 - r
                if (fv < .14f || fu < .07f) shade(rgb(158, 150, 138), .8f * g) else shade(base, (.78f + hash(uu.toInt() % 4, r, seed) * .4f) * g * if (fv < .28f) 1.12f else 1f) }
            Pattern.CONCRETE -> shade(base, (.8f + fbm(u, v, 4, seed) * .4f) * g * if (x == 0 || y == 0) .8f else 1f)
            Pattern.PLASTER -> shade(base, (.88f + fbm(u, v, 3, seed) * .22f) * (.96f + grain * .08f))
            Pattern.METAL -> { val fx = (u * 2) % 1f; val fy = (v * 2) % 1f; val rivet = abs(abs(fx - .5f) - .4f) < .035f && abs(abs(fy - .5f) - .4f) < .035f
                shade(base, if (fx < .03f || fy < .03f) .5f else if (rivet) 1.45f else (.88f + noise(u, v * .5f, 8, seed) * .24f) * g) }
            Pattern.WOOD, Pattern.CRATE -> { val k = (v * 4).toInt(); val fv = v * 4 - k; val gr = sin((fv * 9 + noise(u, v, 4, seed + k) * 5)) * .09f
                var c = shade(base, (if (fv < .07f) .5f else .88f + hash(k, 3, seed) * .2f + gr) * g)
                if (p == Pattern.CRATE) { val e = minOf(minOf(u, 1 - u), minOf(v, 1 - v)); if (e < .13f) c = shade(base, (if (e < .02f || e > .11f) .55f else 1.12f) * g) else if (abs(u - v) < .07f) c = shade(base, (if (abs(u - v) > .055f) .6f else 1.05f) * g) }
                c }
            Pattern.TILES -> { val fx = (u * 4) % 1f; val fy = (v * 4) % 1f; if (fx < .06f || fy < .06f) shade(base, .55f) else shade(base, (.86f + hash((u * 4).toInt(), (v * 4).toInt(), seed) * .22f) * (.97f + grain * .06f)) }
            Pattern.GRASS -> shade(base, (.62f + fbm(u, v, 6, seed) * .5f + grain * .28f))
            Pattern.DIRT -> shade(base, (.68f + fbm(u, v, 5, seed) * .5f + grain * .16f))
            Pattern.SAND -> shade(base, (.84f + fbm(u, v, 4, seed) * .18f + sin((v + noise(u, v, 3, seed) * .15f) * 6.2832f * 6) * .04f) * (.96f + grain * .08f))
            Pattern.ROCK -> shade(base, .5f + fbm(u, v, 4, seed) * .85f - (if (abs(fbm(u, v, 3, seed + 9) - .5f) < .025f) .25f else 0f) + grain * .1f)
            Pattern.ASPHALT -> shade(base, .78f + fbm(u, v, 4, seed) * .2f + grain * .3f)
            Pattern.WATER -> { val k = sin((u + noise(u, v, 4, seed) * .4f) * 6.2832f * 2) * sin((v + noise(u, v, 4, seed + 5) * .4f) * 6.2832f * 2); lerp(shade(base, .8f), shade(base, 1.35f), (k * .5f + .5f)) }
            Pattern.CAMO -> { val a = fbm(u, v, 3, seed); val b = fbm(u, v, 4, seed + 20); if (a > .56f) shade(base, .55f) else if (b > .56f) lerp(base, rgb(140, 120, 80), .7f) else if (b < .38f) lerp(base, rgb(50, 54, 44), .8f) else base or (255 shl 24) }
            Pattern.LEAVES -> if (fbm(u, v, 6, seed) * .7f + grain * .3f < .4f) 0 else shade(base, .55f + noise(u, v, 8, seed) * .7f + grain * .2f)
            Pattern.GLASS -> shade(base, if (abs(((u + v) % .5f) - .12f) < .05f) 1.35f else .85f + v * .2f)
            Pattern.CONTAINER -> { val f = (u * 8) % 1f; shade(base, (if (f < .15f) .62f else if (f < .3f) 1.18f else if (f > .85f) .8f else 1f) * (.93f + noise(u, v, 5, seed) * .14f)) }
            Pattern.ROOF -> { val r = (v * 6).toInt(); val fv = v * 6 - r; val fu = (u * 6 + if (r % 2 == 0) 0f else .5f) % 1f; shade(base, (.6f + fv * .55f) * (if (fu < .08f) .6f else 1f) * g) }
            Pattern.HAZARD -> if (((u + v) * 4 % 1f) < .5f) shade(base, g) else shade(rgb(34, 34, 34), g)
        }
    })
}
