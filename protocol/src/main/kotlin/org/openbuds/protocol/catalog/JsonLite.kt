// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.protocol.catalog

/**
 * Lightweight zero-dependency JSON parser and formatter for pure-Kotlin `:protocol` modules.
 * Works identically on JVM unit tests and Android runtime without `org.json` stub differences.
 */
sealed interface JsonValue {
    data class Obj(val entries: Map<String, JsonValue>) : JsonValue {
        fun stringOrNull(key: String): String? = (entries[key] as? Str)?.value
        fun intOrNull(key: String): Int? = (entries[key] as? Num)?.value?.toInt()
        fun floatOrNull(key: String): Float? = (entries[key] as? Num)?.value?.toFloat()
        fun boolOrNull(key: String): Boolean? = (entries[key] as? Bool)?.value
        fun objOrNull(key: String): Obj? = entries[key] as? Obj
        fun arrayOrNull(key: String): Arr? = entries[key] as? Arr
    }

    data class Arr(val items: List<JsonValue>) : JsonValue
    data class Str(val value: String) : JsonValue
    data class Num(val value: Double) : JsonValue
    data class Bool(val value: Boolean) : JsonValue
    data object Null : JsonValue
}

object JsonLite {
    fun parse(text: String): JsonValue {
        val reader = Reader(text)
        val value = reader.readValue()
        reader.skipWhitespace()
        require(reader.isEof) { "Unexpected trailing content at index ${reader.pos}" }
        return value
    }

    fun format(value: JsonValue, pretty: Boolean = true): String {
        val sb = StringBuilder()
        writeValue(value, sb, indent = if (pretty) 0 else -1)
        return sb.toString()
    }

    private fun writeValue(value: JsonValue, sb: StringBuilder, indent: Int) {
        when (value) {
            is JsonValue.Null -> sb.append("null")
            is JsonValue.Bool -> sb.append(value.value)
            is JsonValue.Num -> {
                val d = value.value
                if (d == d.toLong().toDouble()) sb.append(d.toLong()) else sb.append(d)
            }
            is JsonValue.Str -> writeString(value.value, sb)
            is JsonValue.Arr -> {
                if (value.items.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append('[')
                val nextIndent = if (indent >= 0) indent + 2 else -1
                value.items.forEachIndexed { idx, item ->
                    if (idx > 0) sb.append(',')
                    if (nextIndent >= 0) sb.append('\n').append(" ".repeat(nextIndent))
                    writeValue(item, sb, nextIndent)
                }
                if (indent >= 0) sb.append('\n').append(" ".repeat(indent))
                sb.append(']')
            }
            is JsonValue.Obj -> {
                if (value.entries.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append('{')
                val nextIndent = if (indent >= 0) indent + 2 else -1
                var idx = 0
                for ((k, v) in value.entries) {
                    if (idx++ > 0) sb.append(',')
                    if (nextIndent >= 0) sb.append('\n').append(" ".repeat(nextIndent))
                    writeString(k, sb)
                    sb.append(if (indent >= 0) ": " else ":")
                    writeValue(v, sb, nextIndent)
                }
                if (indent >= 0) sb.append('\n').append(" ".repeat(indent))
                sb.append('}')
            }
        }
    }

    private fun writeString(s: String, sb: StringBuilder) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    private class Reader(private val src: String) {
        var pos: Int = 0
        val isEof: Boolean get() = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        fun readValue(): JsonValue {
            skipWhitespace()
            require(pos < src.length) { "Unexpected end of JSON input" }
            return when (val ch = src[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> JsonValue.Str(readString())
                't', 'f' -> readBool()
                'n' -> readNull()
                '-', in '0'..'9' -> readNumber()
                else -> error("Unexpected character '$ch' at index $pos")
            }
        }

        private fun readObject(): JsonValue.Obj {
            pos++ // '{'
            skipWhitespace()
            val map = linkedMapOf<String, JsonValue>()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return JsonValue.Obj(map)
            }
            while (true) {
                skipWhitespace()
                require(pos < src.length && src[pos] == '"') { "Expected string key at index $pos" }
                val key = readString()
                skipWhitespace()
                require(pos < src.length && src[pos] == ':') { "Expected ':' at index $pos" }
                pos++
                map[key] = readValue()
                skipWhitespace()
                require(pos < src.length) { "Unterminated JSON object" }
                when (src[pos++]) {
                    ',' -> continue
                    '}' -> return JsonValue.Obj(map)
                    else -> error("Expected ',' or '}' in object at index ${pos - 1}")
                }
            }
        }

        private fun readArray(): JsonValue.Arr {
            pos++ // '['
            skipWhitespace()
            val list = mutableListOf<JsonValue>()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return JsonValue.Arr(list)
            }
            while (true) {
                list += readValue()
                skipWhitespace()
                require(pos < src.length) { "Unterminated JSON array" }
                when (src[pos++]) {
                    ',' -> continue
                    ']' -> return JsonValue.Arr(list)
                    else -> error("Expected ',' or ']' in array at index ${pos - 1}")
                }
            }
        }

        private fun readString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < src.length) { "Unterminated escape in JSON string" }
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= src.length) { "Invalid \\u escape at index $pos" }
                                val code = src.substring(pos, pos + 4).toInt(16)
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> error("Invalid JSON escape '\\$esc' at index ${pos - 1}")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated JSON string")
        }

        private fun readBool(): JsonValue.Bool {
            return if (src.startsWith("true", pos)) {
                pos += 4
                JsonValue.Bool(true)
            } else if (src.startsWith("false", pos)) {
                pos += 5
                JsonValue.Bool(false)
            } else {
                error("Invalid boolean literal at index $pos")
            }
        }

        private fun readNull(): JsonValue.Null {
            require(src.startsWith("null", pos)) { "Invalid null literal at index $pos" }
            pos += 4
            return JsonValue.Null
        }

        private fun readNumber(): JsonValue.Num {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && (src[pos].isDigit() || src[pos] in ".eE+-")) pos++
            val token = src.substring(start, pos)
            val parsed = token.toDoubleOrNull() ?: error("Invalid number '$token' at index $start")
            return JsonValue.Num(parsed)
        }
    }
}
