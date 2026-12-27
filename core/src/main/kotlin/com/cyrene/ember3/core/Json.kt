package com.cyrene.ember3.core

/** 极简 JSON 读写（零依赖，纯 Kotlin，跨平台可复用）。 */
object Json {
    fun parse(src: String): Any? {
        val p = Parser(src)
        val v = p.value()
        return v
    }

    private class Parser(val s: String) {
        var i = 0
        fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            skipWs()
            if (i >= s.length) return null
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> num()
            }
        }
        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; skipWs()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                skipWs(); val k = str(); skipWs()
                if (i < s.length && s[i] == ':') i++
                m[k] = value(); skipWs()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') i++
                return m
            }
        }
        fun arr(): List<Any?> {
            val a = ArrayList<Any?>()
            i++; skipWs()
            if (i < s.length && s[i] == ']') { i++; return a }
            while (true) {
                a.add(value()); skipWs()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') i++
                return a
            }
        }
        fun str(): String {
            val sb = StringBuilder()
            i++
            while (i < s.length) {
                val c = s[i++]
                if (c == '"') break
                if (c == '\\' && i < s.length) {
                    when (val e = s[i++]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'u' -> {
                            if (i + 4 <= s.length) {
                                sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4
                            }
                        }
                        else -> sb.append(e)
                    }
                } else sb.append(c)
            }
            return sb.toString()
        }
        fun num(): Any {
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '-' || s[i] == '+' || s[i] == '.' || s[i] == 'e' || s[i] == 'E')) i++
            val t = s.substring(st, i)
            return if (t.contains('.') || t.contains('e') || t.contains('E')) (t.toDoubleOrNull() ?: 0.0) else (t.toLongOrNull() ?: 0L)
        }
    }

    fun stringify(v: Any?): String = StringBuilder().also { write(v, it) }.toString()
    private fun write(v: Any?, sb: StringBuilder) {
        when (v) {
            null -> sb.append("null")
            is String -> {
                sb.append('"')
                for (c in v) when (c) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\n' -> sb.append("\\n")
                    '\t' -> sb.append("\\t")
                    '\r' -> sb.append("\\r")
                    else -> sb.append(c)
                }
                sb.append('"')
            }
            is Boolean -> sb.append(if (v) "true" else "false")
            is Number -> sb.append(v.toString())
            is Map<*, *> -> {
                sb.append('{'); var first = true
                for ((k, x) in v) {
                    if (!first) sb.append(','); first = false
                    write(k.toString(), sb); sb.append(':'); write(x, sb)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                v.forEachIndexed { idx, x -> if (idx > 0) sb.append(','); write(x, sb) }
                sb.append(']')
            }
            else -> write(v.toString(), sb)
        }
    }

    fun obj(v: Any?): Map<String, Any?> = (v as? Map<String, Any?>) ?: emptyMap()
    fun arr(v: Any?): List<Any?> = (v as? List<Any?>) ?: emptyList()
    fun str(m: Map<String, Any?>, k: String, d: String = ""): String = (m[k] as? String) ?: d
    fun int(m: Map<String, Any?>, k: String, d: Int = 0): Int = when (val x = m[k]) {
        is Number -> x.toInt(); is String -> x.toIntOrNull() ?: d; else -> d
    }
    fun dbl(m: Map<String, Any?>, k: String, d: Double = 0.0): Double = when (val x = m[k]) {
        is Number -> x.toDouble(); is String -> x.toDoubleOrNull() ?: d; else -> d
    }
}
