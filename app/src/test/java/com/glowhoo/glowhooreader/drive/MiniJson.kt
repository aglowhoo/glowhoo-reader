package com.glowhoo.glowhooreader.drive

/**
 * テスト用の小さな JSON の読み取り（パソコンで動かすテストでは、Android の org.json は中身のない作りもので使えない）。
 * 結果は Map / List / String / Long / Double / Boolean / null
 */
internal object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value()
        p.space()
        require(p.i == text.length) { "JSON の後ろに余分な文字があります（${p.i} 文字目）" }
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun space() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Any? {
            space()
            require(i < s.length) { "JSON が途中で終わっています" }
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("JSON の ${i} 文字目が読めません：$c")
            }
        }

        fun word(w: String, v: Any?): Any? {
            require(s.startsWith(w, i)) { "JSON の ${i} 文字目が読めません" }
            i += w.length
            return v
        }

        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            space()
            if (s[i] == '}') return m.also { i++ }
            while (true) {
                space()
                val k = str()
                space()
                require(s[i] == ':') { "JSON の ${i} 文字目に : がありません" }
                i++
                m[k] = value()
                space()
                if (s[i] == ',') i++ else break
            }
            require(s[i] == '}') { "JSON の ${i} 文字目に } がありません" }
            i++
            return m
        }

        fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++
            space()
            if (s[i] == ']') return l.also { i++ }
            while (true) {
                l.add(value())
                space()
                if (s[i] == ',') i++ else break
            }
            require(s[i] == ']') { "JSON の ${i} 文字目に ] がありません" }
            i++
            return l
        }

        fun str(): String {
            require(s[i] == '"') { "JSON の ${i} 文字目に \" がありません" }
            i++
            val b = StringBuilder()
            while (s[i] != '"') {
                val c = s[i++]
                if (c != '\\') {
                    b.append(c)
                    continue
                }
                when (val e = s[i++]) {
                    'n' -> b.append('\n')
                    't' -> b.append('\t')
                    'r' -> b.append('\r')
                    'b' -> b.append('\b')
                    'f' -> b.append('\u000C')
                    'u' -> b.append(s.substring(i, i + 4).toInt(16).toChar()).also { i += 4 }
                    else -> b.append(e)
                }
            }
            i++
            return b.toString()
        }

        fun num(): Any {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            val t = s.substring(start, i)
            return t.toLongOrNull() ?: t.toDouble()
        }
    }
}
