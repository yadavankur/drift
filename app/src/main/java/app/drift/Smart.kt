package app.drift

import org.json.JSONArray
import org.json.JSONObject

/**
 * Rule playlists (#40, #41): playlists that build themselves from rules, e.g.
 *   title contains (Zelda, Kirby, Pikmin)
 *   title has word OST and title doesn't contain ghost
 *   plays30 >= 3 sort by plays30 desc
 *   played more than 180 days ago or played never
 * Text is case-insensitive and needs no wildcards. Plain Kotlin, no Android.
 */
object Smart {

    enum class Kind { TEXT, NUMBER, DATE, BOOL }

    enum class Field(val label: String, val word: String, val kind: Kind, val also: List<String> = emptyList()) {
        ANY("Anything", "anything", Kind.TEXT, listOf("any", "all")),
        TITLE("Title", "title", Kind.TEXT, listOf("name", "song")),
        ARTIST("Artist", "artist", Kind.TEXT),
        ALBUM("Album", "album", Kind.TEXT),
        FOLDER("Folder", "folder", Kind.TEXT, listOf("path")),
        FILE("File name", "file", Kind.TEXT, listOf("filename")),
        PLAYLIST("Playlist", "playlist", Kind.TEXT, listOf("list")),
        PLAYS30("Plays (last 30 days)", "plays30", Kind.NUMBER),
        PLAYS("Plays (all time)", "plays", Kind.NUMBER),
        FINISHES("Finishes", "finishes", Kind.NUMBER, listOf("finished")),
        SKIPS("Skips", "skips", Kind.NUMBER, listOf("skipped")),
        LENGTH("Length (minutes)", "length", Kind.NUMBER, listOf("minutes", "duration")),
        SCORE("Score", "score", Kind.NUMBER, listOf("weight")),
        ADDED("Date added", "added", Kind.DATE),
        PLAYED("Last played", "played", Kind.DATE, listOf("lastplayed")),
        HEARTED("Hearted", "hearted", Kind.BOOL, listOf("favourite", "favorite", "loved")),
        RARE("Rarely enjoyed", "rare", Kind.BOOL, listOf("rarely")),
    }

    enum class Op(
        val label: String,
        val word: String,
        val kind: Kind,
        val negative: Boolean = false,
        val needsValue: Boolean = true,
    ) {
        CONTAINS("contains", "contains", Kind.TEXT),
        NOT_CONTAINS("doesn't contain", "doesn't contain", Kind.TEXT, negative = true),
        IS("is", "is", Kind.TEXT),
        STARTS("starts with", "starts with", Kind.TEXT),
        ENDS("ends with", "ends with", Kind.TEXT),

        AT_LEAST("at least", ">=", Kind.NUMBER),
        AT_MOST("at most", "<=", Kind.NUMBER),
        MORE("more than", ">", Kind.NUMBER),
        LESS("less than", "<", Kind.NUMBER),
        EQUALS("exactly", "=", Kind.NUMBER),

        WITHIN("in the last … days", "in last", Kind.DATE),
        OLDER("more than … days ago", "more than", Kind.DATE),
        NEVER("never", "never", Kind.DATE, needsValue = false),
        EVER("at any time", "ever", Kind.DATE, needsValue = false),

        YES("yes", "is yes", Kind.BOOL, needsValue = false),
        NO("no", "is no", Kind.BOOL, needsValue = false);

        companion object {
            fun forKind(k: Kind) = entries.filter { it.kind == k }
        }
    }

    sealed interface Node

    /** Several text values mean "any of them" (for doesn't contain: "none of them"). */
    data class Rule(
        val field: Field = Field.TITLE,
        val op: Op = Op.CONTAINS,
        val values: List<String> = emptyList(),
        val wholeWord: Boolean = false,
    ) : Node {
        /** A rule with nothing filled in yet is ignored. */
        val live: Boolean get() = !op.needsValue || values.any { it.isNotBlank() }
    }

    /** [sort], [desc] and [limit] are only used on the outermost group. */
    data class Group(
        val matchAll: Boolean = true,
        val items: List<Node> = emptyList(),
        val sort: Field? = null,
        val desc: Boolean = true,
        val limit: Int = 0,
    ) : Node

    /** One song, as rules see it. Dates are in ms; null means never. */
    interface Song {
        val now: Long
        fun text(f: Field): String
        fun number(f: Field): Double
        fun date(f: Field): Long?
        fun flag(f: Field): Boolean
    }

    private const val DAY_MS = 86_400_000L

    // ---------- matching ----------

    private fun live(n: Node): Boolean = when (n) {
        is Rule -> n.live
        is Group -> n.items.any { live(it) }
    }

    fun matches(n: Node, s: Song): Boolean = when (n) {
        is Group -> {
            val items = n.items.filter { live(it) }
            when {
                items.isEmpty() -> false
                n.matchAll -> items.all { matches(it, s) }
                else -> items.any { matches(it, s) }
            }
        }
        is Rule -> rule(n, s)
    }

    private fun rule(r: Rule, s: Song): Boolean = when (r.field.kind) {
        Kind.TEXT -> {
            val t = s.text(r.field)
            val hit = r.values.filter { it.isNotBlank() }.any { text(r.op, t, it.trim().lowercase(), r.wholeWord) }
            if (r.op.negative) !hit else hit
        }
        Kind.NUMBER -> {
            val v = r.values.firstOrNull()?.trim()?.toDoubleOrNull()
            val x = s.number(r.field)
            v != null && when (r.op) {
                Op.AT_LEAST -> x >= v
                Op.AT_MOST -> x <= v
                Op.MORE -> x > v
                Op.LESS -> x < v
                else -> x == v
            }
        }
        Kind.DATE -> {
            val d = s.date(r.field)
            val days = r.values.firstOrNull()?.trim()?.toDoubleOrNull()
            when (r.op) {
                Op.NEVER -> d == null
                Op.EVER -> d != null
                Op.WITHIN -> d != null && days != null && s.now - d <= days * DAY_MS
                else -> d != null && days != null && s.now - d > days * DAY_MS
            }
        }
        Kind.BOOL -> if (r.op == Op.NO) !s.flag(r.field) else s.flag(r.field)
    }

    private fun text(op: Op, t: String, v: String, whole: Boolean): Boolean = when (op) {
        Op.IS -> t.trim() == v
        Op.STARTS -> t.trimStart().startsWith(v)
        Op.ENDS -> t.trimEnd().endsWith(v)
        else ->
            if (whole) Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(v) + "(?![\\p{L}\\p{N}])").containsMatchIn(t)
            else t.contains(v)
    }

    /** True when a list can be saved: at least one filled-in rule, or a sort / limit on its own. */
    fun usable(g: Group): Boolean = live(g) || g.sort != null || g.limit > 0

    /** Filter, sort and limit. With no rules, a sort or limit on its own applies to every song. */
    fun <T> apply(g: Group, all: List<T>, song: (T) -> Song): List<T> {
        val songs = HashMap<T, Song>()
        fun s(t: T) = songs.getOrPut(t) { song(t) }
        var out = if (live(g)) all.filter { matches(g, s(it)) } else if (g.sort != null || g.limit > 0) all else emptyList()
        g.sort?.let { f ->
            val c: Comparator<T> = when (f.kind) {
                Kind.TEXT -> compareBy { s(it).text(f) }
                Kind.NUMBER -> compareBy { s(it).number(f) }
                Kind.DATE -> compareBy { s(it).date(f) ?: Long.MIN_VALUE }
                Kind.BOOL -> compareBy { s(it).flag(f) }
            }
            out = out.sortedWith(if (g.desc) c.reversed() else c)
        }
        if (g.limit > 0) out = out.take(g.limit)
        return out
    }

    // ---------- storage ----------

    fun toJson(n: Node): JSONObject = when (n) {
        is Group -> JSONObject().put("all", n.matchAll).put("items", JSONArray().apply { n.items.forEach { put(toJson(it)) } }).also { o ->
            n.sort?.let { o.put("sort", it.name).put("desc", n.desc) }
            if (n.limit > 0) o.put("limit", n.limit)
        }
        is Rule -> JSONObject().put("f", n.field.name).put("o", n.op.name)
            .put("v", JSONArray(n.values)).put("w", n.wholeWord)
    }

    fun fromJson(o: JSONObject): Node =
        if (o.has("items")) {
            val a = o.getJSONArray("items")
            Group(
                o.optBoolean("all", true),
                (0 until a.length()).map { fromJson(a.getJSONObject(it)) },
                o.optString("sort").takeIf { it.isNotEmpty() }?.let { runCatching { Field.valueOf(it) }.getOrNull() },
                o.optBoolean("desc", true),
                o.optInt("limit", 0),
            )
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

    fun format(g: Group): String {
        val rules = formatItems(g)
        val tail = buildList {
            g.sort?.let { add("sort by ${it.word} ${if (g.desc) "desc" else "asc"}") }
            if (g.limit > 0) add("limit ${g.limit}")
        }.joinToString(" ")
        return listOf(rules, tail).filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun formatItems(g: Group): String {
        val join = if (g.matchAll) " and " else " or "
        return g.items.joinToString(join) { n ->
            when (n) {
                is Rule -> formatRule(n)
                is Group -> if (n.items.size == 1) formatItems(n) else "(" + formatItems(n) + ")"
            }
        }
    }

    private fun num(v: String): String = v.trim().toDoubleOrNull()?.let { d ->
        if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()
    } ?: v.trim()

    private fun formatRule(r: Rule): String {
        val f = r.field.word
        val v0 = r.values.firstOrNull() ?: ""
        return when (r.field.kind) {
            Kind.TEXT -> {
                val op = if (r.wholeWord && r.op == Op.CONTAINS) "has word"
                else if (r.wholeWord && r.op == Op.NOT_CONTAINS) "doesn't have word"
                else r.op.word
                val vals = r.values.map(::quote)
                val v = if (vals.size == 1) vals[0] else "(" + vals.joinToString(", ") + ")"
                "$f $op $v"
            }
            Kind.NUMBER -> "$f ${r.op.word} ${num(v0)}"
            Kind.DATE -> when (r.op) {
                Op.NEVER -> "$f never"
                Op.EVER -> "$f ever"
                Op.WITHIN -> "$f in last ${num(v0)} days"
                else -> "$f more than ${num(v0)} days ago"
            }
            Kind.BOOL -> "$f ${r.op.word}"
        }
    }

    private val reservedWords = setOf("and", "or", "not", "in", "sort", "limit")

    private fun quote(v: String): String {
        val plain = v.isNotEmpty() && v.all { it.isLetterOrDigit() || it in "'-_.&!?" }
        return if (plain && v.lowercase() !in reservedWords) v else "\"" + v.replace("\"", "'") + "\""
    }

    class ParseError(message: String) : Exception(message)

    /** Parses the text syntax into a group; throws [ParseError] with a friendly message. */
    fun parse(text: String): Group {
        val p = Parser(tokenize(text))
        val n: Node = if (p.atTail()) Group(true, emptyList()) else p.expr()
        var g = when (n) {
            is Group -> n
            is Rule -> Group(true, listOf(n))
        }
        g = p.tail(g)
        if (!p.done()) throw ParseError("Didn't understand \"${p.peekText()}\" - join rules with and / or")
        return g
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
                c in "<>=!" -> {
                    val two = s.substring(i, minOf(i + 2, s.length))
                    if (two in setOf(">=", "<=", "!=", "==")) { out += Tok(if (two == "==") "=" else two); i += 2 }
                    else { out += Tok(c.toString()); i++ }
                }
                else -> {
                    val st = i
                    while (i < s.length && !s[i].isWhitespace() && s[i] !in "(),\"<>=!") i++
                    out += Tok(s.substring(st, i))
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
        private fun accept(vararg ws: String): Boolean {
            if (ws.indices.all { isWord(i + it, ws[it]) }) { i += ws.size; return true }
            return false
        }

        fun atTail() = done() || isWord(i, "sort") || isWord(i, "limit")

        /** "sort by played desc" and/or "limit 50", in either order. */
        fun tail(g: Group): Group {
            var out = g
            while (!done()) {
                if (accept("sort", "by") || accept("sort")) {
                    val f = field() ?: throw ParseError("Sort by what? e.g. sort by added desc")
                    val desc = when {
                        accept("desc") || accept("descending") || accept("newest") || accept("highest") -> true
                        accept("asc") || accept("ascending") || accept("oldest") || accept("lowest") -> false
                        else -> f.kind != Kind.TEXT // newest / highest first, A-Z for text
                    }
                    out = out.copy(sort = f, desc = desc)
                } else if (accept("limit")) {
                    val n = t.getOrNull(i)?.text?.toIntOrNull()?.takeIf { it > 0 }
                        ?: throw ParseError("Limit to how many? e.g. limit 50")
                    i++
                    out = out.copy(limit = n)
                } else break
            }
            return out
        }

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
        private fun flat(n: Node, all: Boolean): List<Node> =
            if (n is Group && n.matchAll == all && n.sort == null && n.limit == 0) n.items else listOf(n)

        private fun factor(): Node {
            if (accept("(")) {
                val n = expr()
                if (!accept(")")) throw ParseError("A bracket isn't closed")
                return n
            }
            if (accept("not")) {
                val r = rule()
                if (r.field.kind != Kind.BOOL) throw ParseError("\"not\" only goes before yes/no fields like hearted")
                return r.copy(op = if (r.op == Op.NO) Op.YES else Op.NO)
            }
            return rule()
        }

        /** A field name (one or two words). */
        fun field(): Field? {
            val a = t.getOrNull(i)?.takeIf { !it.quoted }?.text?.lowercase() ?: return null
            val b = t.getOrNull(i + 1)?.takeIf { !it.quoted }?.text?.lowercase()
            val two = when {
                a == "file" && b == "name" -> Field.FILE
                a == "last" && b == "played" -> Field.PLAYED
                a == "date" && b == "added" -> Field.ADDED
                a == "rarely" && b == "enjoyed" -> Field.RARE
                else -> null
            }
            if (two != null) { i += 2; return two }
            val one = Field.entries.firstOrNull { it.word == a || a in it.also } ?: return null
            i += 1
            return one
        }

        private fun rule(): Rule {
            val fw = t.getOrNull(i) ?: throw ParseError("Expected a rule like: title contains Zelda")
            val f = field() ?: throw ParseError(
                "\"${fw.text}\" isn't a field - try title, artist, album, folder, file, playlist, plays30, plays, " +
                    "skips, finishes, length, score, added, played, hearted or rare"
            )
            return when (f.kind) {
                Kind.TEXT -> textRule(f)
                Kind.NUMBER -> numberRule(f)
                Kind.DATE -> dateRule(f)
                Kind.BOOL -> boolRule(f)
            }
        }

        private fun textRule(f: Field): Rule {
            var (op, whole) = textOp() ?: throw ParseError("After ${f.word}, say contains, doesn't contain, is, starts with or ends with")
            var values = values()
            if (values.isEmpty()) throw ParseError("${f.word} ${op.word} what?")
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
            return Rule(f, op, values, whole)
        }

        private fun numberRule(f: Field): Rule {
            val op = when {
                accept(">=") || accept("at", "least") || accept("is", "at", "least") -> Op.AT_LEAST
                accept("<=") || accept("at", "most") || accept("is", "at", "most") -> Op.AT_MOST
                accept(">") || accept("more", "than") || accept("over") || accept("is", "more", "than") -> Op.MORE
                accept("<") || accept("less", "than") || accept("under") || accept("fewer", "than") || accept("is", "less", "than") -> Op.LESS
                accept("=") || accept("is") || accept("exactly") -> Op.EQUALS
                else -> throw ParseError("After ${f.word}, say >=, <=, >, < or = and a number")
            }
            return Rule(f, op, listOf(number(f)))
        }

        private fun number(f: Field): String {
            val tok = t.getOrNull(i)?.text ?: throw ParseError("${f.word} needs a number")
            tok.toDoubleOrNull() ?: throw ParseError("\"$tok\" isn't a number")
            i++
            return tok
        }

        /** "30 days", "6 months", "2 weeks", "1 year" → days. */
        private fun days(f: Field): String {
            val n = number(f).toDouble()
            val mult = when {
                accept("day") || accept("days") -> 1.0
                accept("week") || accept("weeks") -> 7.0
                accept("month") || accept("months") -> 30.0
                accept("year") || accept("years") -> 365.0
                else -> 1.0
            }
            val d = n * mult
            return if (d == Math.floor(d)) d.toLong().toString() else d.toString()
        }

        private fun dateRule(f: Field): Rule = when {
            accept("is", "never") || accept("never") -> Rule(f, Op.NEVER)
            accept("is", "ever") || accept("ever") || accept("any", "time") -> Rule(f, Op.EVER)
            accept("in", "the", "last") || accept("in", "last") || accept("within", "the", "last") || accept("within") ->
                Rule(f, Op.WITHIN, listOf(days(f)))
            accept("more", "than") || accept("older", "than") || accept("over") || accept("before") ->
                Rule(f, Op.OLDER, listOf(days(f))).also { accept("ago") }
            else -> throw ParseError("After ${f.word}, say in last 30 days, more than 180 days ago, never or ever")
        }

        private fun boolRule(f: Field): Rule = when {
            accept("is", "yes") || accept("yes") || accept("is", "true") || accept("=", "yes") -> Rule(f, Op.YES)
            accept("is", "no") || accept("no") || accept("is", "false") || accept("=", "no") || accept("isn't") || accept("is", "not") -> Rule(f, Op.NO)
            else -> Rule(f, Op.YES) // a bare "hearted" means yes
        }

        /** Text operator words, longest first. Returns the op and whether it's whole-word. */
        private fun textOp(): Pair<Op, Boolean>? = when {
            accept("does", "not", "contain") || accept("doesn't", "contain") || accept("doesnt", "contain") ||
                accept("not", "contains") || accept("not", "in") || accept("!=") -> Op.NOT_CONTAINS to false
            accept("doesn't", "have", "word") -> Op.NOT_CONTAINS to true
            accept("has", "word") -> Op.CONTAINS to true
            accept("starts", "with") -> Op.STARTS to false
            accept("ends", "with") -> Op.ENDS to false
            accept("contains") || accept("has") || accept("in") -> Op.CONTAINS to false
            accept("is") || accept("=") -> Op.IS to false
            else -> null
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

        /** Does a new rule (field + operator) start here? Looks ahead without moving. */
        private fun startsRule(): Boolean {
            val save = i
            val f = field()
            val next = t.getOrNull(i)?.takeIf { !it.quoted }?.text?.lowercase()
            val ok = f != null && when (f.kind) {
                Kind.TEXT -> textOp() != null
                // Other fields only count when an operator follows, so "final score" stays a value.
                Kind.NUMBER -> next in setOf(">=", "<=", ">", "<", "=", "at", "more", "less", "over", "under", "fewer", "exactly", "is")
                Kind.DATE -> next in setOf("in", "within", "more", "older", "over", "before", "never", "ever", "is")
                Kind.BOOL -> next in setOf("is", "yes", "no", "isn't")
            }
            i = save
            return ok
        }

        /** One text value: a quoted string, or unquoted words up to and / or / sort / limit / a bracket. */
        private fun word(): String? {
            val tok = t.getOrNull(i) ?: return null
            if (tok.quoted) { i++; return tok.text }
            val parts = mutableListOf<String>()
            while (true) {
                val k = t.getOrNull(i) ?: break
                if (k.quoted) break
                val w = k.text.lowercase()
                if (k.text in setOf("(", ")", ",") || w == "and" || w == "or") break
                if (parts.isNotEmpty() && (w == "sort" || w == "limit" || startsRule())) break
                parts += k.text
                i++
            }
            return parts.joinToString(" ").ifEmpty { null }
        }
    }
}
