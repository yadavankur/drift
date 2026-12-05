package app.drift

import org.json.JSONArray
import org.json.JSONObject

/**
 * Rule playlists (#40): saved searches that combine conditions, e.g.
 *   title contains (Zelda, Kirby)
 *   title has word OST and title doesn't contain ghost
 * Everything is case-insensitive; "contains" needs no wildcards. Plain Kotlin, no Android.
 */
object Smart {

    enum class Field(val label: String, val word: String) {
        ANY("Anything", "anything"),
        TITLE("Title", "title"),
        ARTIST("Artist", "artist"),
        ALBUM("Album", "album"),
        FOLDER("Folder", "folder"),
        FILE("File name", "file"),
    }

    enum class Op(val label: String, val word: String, val negative: Boolean = false) {
        CONTAINS("contains", "contains"),
        NOT_CONTAINS("doesn't contain", "doesn't contain", negative = true),
        IS("is", "is"),
        STARTS("starts with", "starts with"),
        ENDS("ends with", "ends with"),
    }

    sealed interface Node

    /** Several values mean "any of them" (for doesn't contain: "none of them"). */
    data class Rule(
        val field: Field = Field.TITLE,
        val op: Op = Op.CONTAINS,
        val values: List<String> = emptyList(),
        val wholeWord: Boolean = false,
    ) : Node

    data class Group(val matchAll: Boolean = true, val items: List<Node> = emptyList()) : Node

    // ---------- matching ----------

    /** [text] gives the (lowercase) text of a field for one song. */
    fun matches(n: Node, text: (Field) -> String): Boolean = when (n) {
        is Group -> {
            val live = n.items.filter { !(it is Rule && it.values.all { v -> v.isBlank() }) }
            when {
                live.isEmpty() -> false
                n.matchAll -> live.all { matches(it, text) }
                else -> live.any { matches(it, text) }
            }
        }
        is Rule -> {
            val t = text(n.field)
            val hit = n.values.filter { it.isNotBlank() }.any { one(n.op, t, it.trim().lowercase(), n.wholeWord) }
            if (n.op.negative) !hit else hit
        }
    }

    private fun one(op: Op, t: String, v: String, whole: Boolean): Boolean = when (op) {
        Op.CONTAINS, Op.NOT_CONTAINS ->
            if (whole) Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(v) + "(?![\\p{L}\\p{N}])").containsMatchIn(t)
            else t.contains(v)
        Op.IS -> t.trim() == v
        Op.STARTS -> t.trimStart().startsWith(v)
        Op.ENDS -> t.trimEnd().endsWith(v)
    }

    // ---------- storage ----------

    fun toJson(n: Node): JSONObject = when (n) {
        is Group -> JSONObject().put("all", n.matchAll).put("items", JSONArray().apply { n.items.forEach { put(toJson(it)) } })
        is Rule -> JSONObject().put("f", n.field.name).put("o", n.op.name)
            .put("v", JSONArray(n.values)).put("w", n.wholeWord)
    }

    fun fromJson(o: JSONObject): Node =
        if (o.has("items")) {
            val a = o.getJSONArray("items")
            Group(o.optBoolean("all", true), (0 until a.length()).map { fromJson(a.getJSONObject(it)) })
        } else {
            val v = o.optJSONArray("v") ?: JSONArray()
            Rule(
                runCatching { Field.valueOf(o.getString("f")) }.getOrDefault(Field.ANY),
                runCatching { Op.valueOf(o.getString("o")) }.getOrDefault(Op.CONTAINS),
                (0 until v.length()).map { v.getString(it) },
                o.optBoolean("w"),
            )
        }

    fun groupFromJson(o: JSONObject): Group = when (val n = fromJson(o)) {
        is Group -> n
        is Rule -> Group(true, listOf(n))
    }

    /** An old one-phrase saved search, as a rule. */
    fun fromQuery(q: String, whole: Boolean) = Group(true, listOf(Rule(Field.ANY, Op.CONTAINS, listOf(q.trim()), whole)))

    // ---------- text ----------

    fun format(g: Group, top: Boolean = true): String {
        val join = if (g.matchAll) " and " else " or "
        val s = g.items.joinToString(join) { n ->
            when (n) {
                is Rule -> formatRule(n)
                is Group -> if (n.items.size == 1) format(n, top = false) else "(" + format(n, top = false) + ")"
            }
        }
        return s
    }

    private fun formatRule(r: Rule): String {
        val op = if (r.wholeWord && r.op == Op.CONTAINS) "has word"
        else if (r.wholeWord && r.op == Op.NOT_CONTAINS) "doesn't have word"
        else r.op.word
        val vals = r.values.map(::quote)
        val v = if (vals.size == 1) vals[0] else "(" + vals.joinToString(", ") + ")"
        return "${r.field.word} $op $v"
    }

    private fun quote(v: String): String {
        val plain = v.isNotEmpty() && v.all { it.isLetterOrDigit() || it in "'-_.&!?" }
        val reserved = v.lowercase() in setOf("and", "or", "not", "in")
        return if (plain && !reserved) v else "\"" + v.replace("\"", "'") + "\""
    }

    class ParseError(message: String) : Exception(message)

    /** Parses the text syntax into a group; throws [ParseError] with a friendly message. */
    fun parse(text: String): Group {
        val p = Parser(tokenize(text))
        val n = p.expr()
        if (!p.done()) throw ParseError("Didn't understand \"${p.peekText()}\" - join rules with and / or")
        return when (n) {
            is Group -> n
            is Rule -> Group(true, listOf(n))
        }
    }

    private data class Tok(val text: String, val quoted: Boolean = false)

    private fun tokenize(s: String): List<Tok> {
        val out = mutableListOf<Tok>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c.isWhitespace() -> i++
                c == '(' || c == ')' || c == ',' -> { out += Tok(c.toString()); i++ }
                c == '"' || c == '“' || c == '”' -> {
                    val end = s.indexOfAny(charArrayOf('"', '“', '”'), i + 1)
                    if (end < 0) throw ParseError("A quote isn't closed")
                    out += Tok(s.substring(i + 1, end), quoted = true)
                    i = end + 1
                }
                c == '=' -> { out += Tok("="); i++ }
                c == '!' && s.getOrNull(i + 1) == '=' -> { out += Tok("!="); i += 2 }
                else -> {
                    val st = i
                    while (i < s.length && !s[i].isWhitespace() && s[i] !in "(),=\"") i++
                    if (i == st) i++ // a lone character such as '!'
                    out += Tok(s.substring(st, maxOf(i, st + 1)))
                }
            }
        }
        return out
    }

    private class Parser(val t: List<Tok>) {
        var i = 0
        fun done() = i >= t.size
        fun peekText() = t.getOrNull(i)?.text ?: ""
        private fun isWord(k: Int, w: String) = t.getOrNull(k)?.let { !it.quoted && it.text.equals(w, true) } == true
        private fun accept(w: String): Boolean = if (isWord(i, w)) { i++; true } else false

        fun expr(): Node {
            val parts = mutableListOf(term())
            while (accept("or")) parts += term()
            return if (parts.size == 1) parts[0] else Group(false, parts.flatMap { flat(it, false) })
        }

        private fun term(): Node {
            val parts = mutableListOf(factor())
            while (accept("and")) parts += factor()
            return if (parts.size == 1) parts[0] else Group(true, parts.flatMap { flat(it, true) })
        }

        /** (a and b) and c → a and b and c. */
        private fun flat(n: Node, all: Boolean): List<Node> = if (n is Group && n.matchAll == all) n.items else listOf(n)

        private fun factor(): Node {
            if (accept("(")) {
                val n = expr()
                if (!accept(")")) throw ParseError("A bracket isn't closed")
                return n
            }
            return rule()
        }

        private fun rule(): Rule {
            val fw = t.getOrNull(i) ?: throw ParseError("Expected a rule like: title contains Zelda")
            val field = fieldOf(fw.text, t.getOrNull(i + 1)?.text)
                ?: throw ParseError("\"${fw.text}\" isn't a field - try title, artist, album, folder, file or anything")
            i += if (field.second) 2 else 1
            var (op, whole) = op() ?: throw ParseError("After ${field.first.word}, say contains, doesn't contain, is, starts with or ends with")
            var values = values()
            if (values.isEmpty()) throw ParseError("${field.first.word} ${op.word} what?")
            // Wildcards: *x* means contains, x* starts with, *x ends with.
            if (op == Op.IS && values.size == 1) {
                val v = values[0]
                when {
                    v.length > 1 && v.startsWith("*") && v.endsWith("*") -> { op = Op.CONTAINS; values = listOf(v.trim('*')) }
                    v.length > 1 && v.endsWith("*") -> { op = Op.STARTS; values = listOf(v.trimEnd('*')) }
                    v.length > 1 && v.startsWith("*") -> { op = Op.ENDS; values = listOf(v.trimStart('*')) }
                }
            }
            values = values.map { if (op == Op.CONTAINS || op == Op.NOT_CONTAINS) it.trim('*') else it }
            return Rule(field.first, op, values, whole)
        }

        private fun fieldOf(a: String, b: String?): Pair<Field, Boolean>? {
            val x = a.lowercase()
            if (x == "file" && b?.lowercase() == "name") return Field.FILE to true
            return when (x) {
                "title", "name", "song" -> Field.TITLE
                "artist" -> Field.ARTIST
                "album" -> Field.ALBUM
                "folder", "path" -> Field.FOLDER
                "file", "filename" -> Field.FILE
                "anything", "any", "all" -> Field.ANY
                else -> null
            }?.let { it to false }
        }

        /** Does a field followed by an operator start here? (Looks ahead without moving.) */
        fun startsRule(): Boolean {
            val save = i
            val f = t.getOrNull(i)?.takeIf { !it.quoted }?.let { fieldOf(it.text, t.getOrNull(i + 1)?.text) } ?: return false
            i += if (f.second) 2 else 1
            val ok = op() != null
            i = save
            return ok
        }

        /** Operator words, longest first. Returns the op and whether it's whole-word. */
        private fun op(): Pair<Op, Boolean>? {
            val forms = listOf(
                listOf("does", "not", "contain") to (Op.NOT_CONTAINS to false),
                listOf("doesn't", "contain") to (Op.NOT_CONTAINS to false),
                listOf("doesnt", "contain") to (Op.NOT_CONTAINS to false),
                listOf("not", "contains") to (Op.NOT_CONTAINS to false),
                listOf("not", "in") to (Op.NOT_CONTAINS to false),
                listOf("doesn't", "have", "word") to (Op.NOT_CONTAINS to true),
                listOf("has", "word") to (Op.CONTAINS to true),
                listOf("starts", "with") to (Op.STARTS to false),
                listOf("ends", "with") to (Op.ENDS to false),
                listOf("contains") to (Op.CONTAINS to false),
                listOf("has") to (Op.CONTAINS to false),
                listOf("in") to (Op.CONTAINS to false),
                listOf("is") to (Op.IS to false),
                listOf("=") to (Op.IS to false),
                listOf("!=") to (Op.NOT_CONTAINS to false),
            )
            for ((words, res) in forms) {
                if (words.indices.all { isWord(i + it, words[it]) }) {
                    i += words.size
                    return res
                }
            }
            return null
        }

        private fun values(): List<String> {
            if (accept("(")) {
                val out = mutableListOf<String>()
                while (true) {
                    val v = word() ?: throw ParseError("Expected a value inside ( )")
                    out += v
                    if (accept(",")) continue
                    if (accept(")")) break
                    throw ParseError("Separate values with commas and close with )")
                }
                return out
            }
            return listOfNotNull(word())
        }

        /** One value: a quoted string, or unquoted words up to and / or / a bracket. */
        private fun word(): String? {
            val tok = t.getOrNull(i) ?: return null
            if (tok.quoted) { i++; return tok.text }
            val parts = mutableListOf<String>()
            while (true) {
                val k = t.getOrNull(i) ?: break
                if (!k.quoted && (k.text in setOf("(", ")", ",") || k.text.equals("and", true) || k.text.equals("or", true))) break
                if (k.quoted && parts.isNotEmpty()) break
                if (parts.isNotEmpty() && startsRule()) break // a new rule without and / or between
                parts += k.text
                i++
            }
            return parts.joinToString(" ").ifEmpty { null }
        }
    }
}
