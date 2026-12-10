package com.graduates.app

/**
 * Minimal JSON parser / serializer (no external libraries).
 * محلل ومُسلسل JSON بسيط بدون مكتبات خارجية.
 *
 * Values: Obj (LinkedHashMap), ArrayList<Any?>, String, Long, Double, Boolean, null.
 */
typealias Obj = LinkedHashMap<String, Any?>

fun obj(vararg pairs: Pair<String, Any?>): Obj = LinkedHashMap<String, Any?>().also { m -> pairs.forEach { m[it.first] = it.second } }

object Json {
    class ParseException(msg: String) : Exception(msg)

    private const val MAX_DEPTH = 32

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value(0)
        p.ws()
        if (p.i != text.length) throw ParseException("trailing characters")
        return v
    }

    /** Parse a request body that must be a JSON object. */
    @Suppress("UNCHECKED_CAST")
    fun parseObject(bytes: ByteArray): Obj {
        if (bytes.isEmpty()) throw ParseException("empty body")
        val text = try {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (e: Exception) { throw ParseException("invalid UTF-8") }
        val v = parse(text)
        if (v !is LinkedHashMap<*, *>) throw ParseException("expected object")
        return v as Obj
    }

    fun stringify(v: Any?): String = StringBuilder().also { write(it, v) }.toString()

    private fun write(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (v) "true" else "false")
            is Int, is Long, is Short, is Byte -> sb.append(v.toString())
            is Double -> sb.append(if (v.isFinite()) v.toString() else "null")
            is Float -> sb.append(if (v.isFinite()) v.toString() else "null")
            is String -> quote(sb, v)
            is Map<*, *> -> {
                sb.append('{'); var first = true
                for ((k, x) in v) { if (!first) sb.append(','); first = false; quote(sb, k.toString()); sb.append(':'); write(sb, x) }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('['); var first = true
                for (x in v) { if (!first) sb.append(','); first = false; write(sb, x) }
                sb.append(']')
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c == '\b' -> sb.append("\\b")
                c == '\u000c' -> sb.append("\\f")
                c < ' ' || c == ' ' || c == ' ' -> sb.append(String.format("\\u%04x", c.code))
                else -> sb.append(c)
            }
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var i = 0
        fun fail(m: String): Nothing = throw ParseException("$m at $i")
        fun ws() { while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++ }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) fail("too deep")
            if (i >= s.length) fail("unexpected end")
            return when (val c = s[i]) {
                '{' -> objectValue(depth)
                '[' -> arrayValue(depth)
                '"' -> string()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') number() else fail("unexpected '$c'")
            }
        }

        fun lit(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) fail("bad literal"); i += w.length; return v }

        fun objectValue(depth: Int): Obj {
            val m = Obj(); i++; ws()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                ws(); if (i >= s.length || s[i] != '"') fail("expected key")
                val k = string(); ws()
                if (i >= s.length || s[i] != ':') fail("expected ':'")
                i++; ws()
                m[k] = value(depth + 1); ws()
                if (i >= s.length) fail("unexpected end")
                if (s[i] == ',') { i++; continue }
                if (s[i] == '}') { i++; return m }
                fail("expected ',' or '}'")
            }
        }

        fun arrayValue(depth: Int): ArrayList<Any?> {
            val l = ArrayList<Any?>(); i++; ws()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                ws(); l.add(value(depth + 1)); ws()
                if (i >= s.length) fail("unexpected end")
                if (s[i] == ',') { i++; continue }
                if (s[i] == ']') { i++; return l }
                fail("expected ',' or ']'")
            }
        }

        fun string(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) fail("unterminated string")
                val c = s[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (i >= s.length) fail("bad escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000c'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail("bad unicode escape")
                                val h = s.substring(i, i + 4)
                                if (!h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail("bad unicode escape")
                                sb.append(h.toInt(16).toChar()); i += 4
                            }
                            else -> fail("bad escape '$e'")
                        }
                    }
                    c < ' ' -> fail("control character in string")
                    else -> sb.append(c)
                }
            }
        }

        fun number(): Any {
            val st = i
            if (s[i] == '-') i++
            if (i >= s.length) fail("bad number")
            if (s[i] == '0') i++ else if (s[i] in '1'..'9') { while (i < s.length && s[i] in '0'..'9') i++ } else fail("bad number")
            var isInt = true
            if (i < s.length && s[i] == '.') { isInt = false; i++; val d = i; while (i < s.length && s[i] in '0'..'9') i++; if (i == d) fail("bad number") }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                isInt = false; i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                val d = i; while (i < s.length && s[i] in '0'..'9') i++; if (i == d) fail("bad number")
            }
            val t = s.substring(st, i)
            if (isInt) t.toLongOrNull()?.let { return it }
            return t.toDouble()
        }
    }
}

// ---- small typed accessors on Obj / تسهيلات قراءة القيم ----
fun Obj.str(k: String): String? = this[k] as? String
fun Obj.long(k: String): Long? = when (val v = this[k]) { is Long -> v; is Int -> v.toLong(); is Double -> if (v == Math.floor(v) && Math.abs(v) < 9e15) v.toLong() else null; else -> null }
fun Obj.bool(k: String): Boolean? = this[k] as? Boolean
@Suppress("UNCHECKED_CAST")
fun Obj.list(k: String): List<Any?>? = this[k] as? List<Any?>
@Suppress("UNCHECKED_CAST")
fun Obj.map(k: String): Obj? = this[k] as? Obj
