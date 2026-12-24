package com.mapcreator.core

/**
 * JSON mínimo sin dependencias (el núcleo no usa clases de Android para poder probarse en cualquier JVM).
 * Objetos = LinkedHashMap, listas = ArrayList, números = Double, además de String, Boolean y null.
 */
object Json {
    class ParseException(msg: String) : Exception(msg)

    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value(0)
        p.ws()
        if (p.i != text.length) throw ParseException("Datos sobrantes en la posición ${p.i}")
        return v
    }

    @Suppress("UNCHECKED_CAST")
    fun parseObject(text: String): Map<String, Any?> =
        parse(text) as? Map<String, Any?> ?: throw ParseException("Se esperaba un objeto JSON")

    fun write(v: Any?, pretty: Boolean = false): String = StringBuilder().also { put(it, v, if (pretty) 0 else -1) }.toString()

    private fun nl(sb: StringBuilder, ind: Int) { if (ind >= 0) { sb.append('\n'); for (k in 0 until ind) sb.append("  ") } }

    private fun put(sb: StringBuilder, v: Any?, ind: Int) {
        val next = if (ind >= 0) ind + 1 else -1
        when (v) {
            null -> sb.append("null")
            is String -> str(sb, v)
            is Boolean -> sb.append(v)
            is Float -> num(sb, v.toDouble(), v.toString())
            is Double -> num(sb, v, v.toString())
            is Number -> sb.append(v.toString())
            is Map<*, *> -> {
                sb.append('{'); var first = true
                for ((k, x) in v) { if (!first) sb.append(','); first = false; nl(sb, next); str(sb, k.toString()); sb.append(if (ind >= 0) ": " else ":"); put(sb, x, next) }
                if (!first) nl(sb, ind)
                sb.append('}')
            }
            is Iterable<*> -> list(sb, v.toList(), ind, next)
            is FloatArray -> list(sb, v.toList(), ind, next)
            is IntArray -> list(sb, v.toList(), ind, next)
            else -> str(sb, v.toString())
        }
    }

    private fun list(sb: StringBuilder, l: List<*>, ind: Int, next: Int) {
        val inline = l.all { it is Number }
        sb.append('[')
        l.forEachIndexed { i, x -> if (i > 0) sb.append(','); if (!inline) nl(sb, next); put(sb, x, next) }
        if (!inline && l.isNotEmpty()) nl(sb, ind)
        sb.append(']')
    }

    private fun num(sb: StringBuilder, d: Double, s: String) {
        if (d.isNaN() || d.isInfinite()) sb.append("0")
        else if (d == Math.rint(d) && Math.abs(d) < 1e9) sb.append(d.toLong())
        else sb.append(s)
    }

    private fun str(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> sb.append(c)
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t' || s[i] == '\uFEFF')) i++ }
        fun fail(m: String): Nothing = throw ParseException("JSON inválido en la posición $i: $m")
        fun value(depth: Int): Any? {
            if (depth > 200) fail("demasiados niveles")
            ws()
            if (i >= s.length) fail("fin inesperado")
            return when (val c = s[i]) {
                '{' -> {
                    i++; val m = LinkedHashMap<String, Any?>(); ws()
                    if (i < s.length && s[i] == '}') { i++; return m }
                    while (true) {
                        ws(); if (i >= s.length || s[i] != '"') fail("se esperaba una clave")
                        val k = string(); ws()
                        if (i >= s.length || s[i] != ':') fail("se esperaba ':'")
                        i++; m[k] = value(depth + 1); ws()
                        if (i >= s.length) fail("fin inesperado")
                        when (s[i++]) { ',' -> {} '}' -> return m; else -> fail("se esperaba ',' o '}'") }
                    }
                    @Suppress("UNREACHABLE_CODE") m
                }
                '[' -> {
                    i++; val l = ArrayList<Any?>(); ws()
                    if (i < s.length && s[i] == ']') { i++; return l }
                    while (true) {
                        l.add(value(depth + 1)); ws()
                        if (i >= s.length) fail("fin inesperado")
                        when (s[i++]) { ',' -> {} ']' -> return l; else -> fail("se esperaba ',' o ']'") }
                    }
                    @Suppress("UNREACHABLE_CODE") l
                }
                '"' -> string()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') number() else fail("carácter '$c'")
            }
        }
        fun lit(t: String, v: Any?): Any? { if (!s.startsWith(t, i)) fail("literal"); i += t.length; return v }
        fun number(): Double {
            val st = i
            while (i < s.length && (s[i] in '0'..'9' || s[i] == '-' || s[i] == '+' || s[i] == '.' || s[i] == 'e' || s[i] == 'E')) i++
            return s.substring(st, i).toDoubleOrNull() ?: fail("número")
        }
        fun string(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) fail("texto sin cerrar")
                val c = s[i++]
                if (c == '"') return sb.toString()
                if (c != '\\') { sb.append(c); continue }
                if (i >= s.length) fail("escape")
                when (val e = s[i++]) {
                    'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                    'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                    'u' -> { if (i + 4 > s.length) fail("escape"); sb.append((s.substring(i, i + 4).toIntOrNull(16) ?: fail("escape")).toChar()); i += 4 }
                    else -> sb.append(e)
                }
            }
        }
    }
}

/** Accesos tolerantes para leer mapas JSON: si falta un campo se usa el valor por defecto. */
fun Any?.obj(): Map<String, Any?> { @Suppress("UNCHECKED_CAST") return (this as? Map<String, Any?>) ?: emptyMap() }
fun Any?.arr(): List<Any?> = (this as? List<*>) ?: emptyList<Any?>()
fun Map<String, Any?>.s(k: String, d: String = "") = this[k] as? String ?: d
fun Map<String, Any?>.sn(k: String) = this[k] as? String
fun Map<String, Any?>.f(k: String, d: Float = 0f) = (this[k] as? Number)?.toFloat() ?: d
fun Map<String, Any?>.i(k: String, d: Int = 0) = (this[k] as? Number)?.toInt() ?: d
fun Map<String, Any?>.b(k: String, d: Boolean = false) = this[k] as? Boolean ?: d
fun Map<String, Any?>.v3(k: String, d: Vec3 = Vec3.ZERO): Vec3 {
    val a = this[k].arr(); if (a.size < 3) return d
    return Vec3((a[0] as? Number)?.toFloat() ?: d.x, (a[1] as? Number)?.toFloat() ?: d.y, (a[2] as? Number)?.toFloat() ?: d.z)
}
fun Vec3.json() = listOf(x, y, z)
