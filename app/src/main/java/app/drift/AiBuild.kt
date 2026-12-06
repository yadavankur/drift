package app.drift

import org.json.JSONObject

/**
 * "Build it with AI": a prompt that teaches any AI chat (ChatGPT, Gemini, Claude…) how Drift's
 * rule playlists work, so it can turn a plain-words request into something Drift imports.
 *
 * The pattern, meant for every app: one copyable prompt that holds everything an AI needs,
 * ends by asking the person what they want, and answers in a small, strict, importable format.
 * A web page carries the longer version for AIs that can read links.
 *
 * Plain Kotlin (no Android), generated from [Smart]'s fields and operators so it can't drift out of date.
 */
object AiBuild {
    const val GUIDE_URL = "https://yadavankur.github.io/drift/ai.html"
    const val FORMAT = "drift-list"

    fun prompt(): String = buildString {
        appendLine("You are helping me make a smart playlist for Drift, my Android music player.")
        appendLine("Drift builds the playlist itself from rules, so you only write the rules.")
        appendLine("FIRST: if you can open web pages, read the full guide before replying: $GUIDE_URL")
        appendLine()
        appendLine("FIELDS (what a rule can look at):")
        for (k in Smart.Kind.entries) {
            val fs = Smart.Field.entries.filter { it.kind == k }
            val kind = when (k) {
                Smart.Kind.TEXT -> "text"
                Smart.Kind.NUMBER -> "number"
                Smart.Kind.DATE -> "date"
                Smart.Kind.BOOL -> "yes/no"
            }
            appendLine("- $kind: " + fs.joinToString(", ") { "${it.word} (${it.label.lowercase()})" })
        }
        appendLine("Notes: text matching ignores case. 'anything' searches the title and the artist (or album when there's no artist) together.")
        appendLine("'length' is in minutes. 'score' is how much the shuffle likes a song for this listener (about 0.2 to 15, 1 = neutral).")
        appendLine("'playlist' is the names of the playlists a song is in. 'rare' = skipped far more often than finished.")
        appendLine("There is NO genre, year, mood, tempo or language. If asked for those, use title/artist/folder words instead and say so.")
        appendLine()
        appendLine("RULE SYNTAX (one line):")
        appendLine("- text: <field> contains | doesn't contain | is | starts with | ends with <value>")
        appendLine("  several values in brackets mean ANY of them: title contains (Zelda, Kirby, Pikmin)")
        appendLine("  'has word' / 'doesn't have word' match whole words only (OST will not match Ghost)")
        appendLine("  quote values with spaces or special words: artist is \"the corrs\"")
        appendLine("- number: <field> >= | <= | > | < | = <number>     e.g. plays30 >= 3, length > 6")
        appendLine("- date: <field> in last <N> days | more than <N> days ago | never | ever")
        appendLine("  weeks, months (30 days) and years also work: played more than 6 months ago")
        appendLine("- yes/no: <field> is yes | <field> is no      e.g. hearted is yes")
        appendLine("- join rules with 'and' / 'or'; 'and' binds tighter; use ( ) to group")
        appendLine("- optional at the end: sort by <field> asc|desc, and/or limit <N>")
        appendLine("  a list can be just a sort and limit: sort by added desc limit 15")
        appendLine()
        appendLine("EXAMPLES:")
        for (t in Templates.all) appendLine("- ${t.name}: ${t.rules}")
        appendLine()
        appendLine("ANSWER FORMAT: start your reply with the words \"Try this search:\" and one short sentence saying what the list")
        appendLine("will contain (say \"try\" because it may need a tweak), then exactly one JSON code block:")
        appendLine("```json")
        appendLine("{\"$FORMAT\": 1, \"name\": \"Short playlist name\", \"rules\": \"title contains (Zelda, Kirby)\"}")
        appendLine("```")
        appendLine("Keep the name under 30 characters. Use only the fields and words above. Ask one short question only if the request is truly unclear.")
        appendLine("If I ask for changes, send a new complete reply in the same format.")
        appendLine()
        appendLine("Drift can't hear the music, so it doesn't know mood, vibe, genre, tempo or year.")
        appendLine("Now ask me exactly this, word for word, and then wait for my answer:")
        appendLine()
        for (q in QUESTION) appendLine(q)
    }

    /** The exact question the AI asks, with examples that are all things Drift can really do. */
    val QUESTION = listOf(
        "What playlist would you like? Describe it in a sentence, for example:",
        "• My newest 15 songs",
        "• Songs from the OST folder",
        "• Zelda, Kirby and Pikmin music",
        "• Songs I haven't played in 6 months",
        "• Favourites I haven't heard lately",
        "• Short songs under 3 minutes",
    )

    data class Imported(val name: String, val group: Smart.Group)

    class ImportError(message: String) : Exception(message)

    /**
     * Reads what the AI answered: the JSON block (with or without prose or ``` fences around it),
     * or just the rules on their own.
     */
    fun read(pasted: String): Imported {
        val text = pasted.trim()
        if (text.isEmpty()) throw ImportError("Nothing to import yet: paste the AI's answer")
        val json = jsonIn(text)
        if (json != null) {
            val name = json.optString("name").trim().take(60)
            val r = json.opt("rules")
            val group = try {
                when (r) {
                    is String -> Smart.parse(r)
                    is JSONObject -> Smart.groupFromJson(r)
                    else -> throw ImportError("The answer has no rules in it")
                }
            } catch (e: Smart.ParseError) {
                throw ImportError("The AI's rules have a problem: ${e.message}. Ask it to fix that.")
            }
            if (!Smart.usable(group)) throw ImportError("Those rules are empty. Ask the AI to try again.")
            return Imported(name, group)
        }
        // No JSON: maybe just the rules line.
        val line = text.lines().map { it.trim().trim('`') }.lastOrNull { it.isNotEmpty() } ?: ""
        return try {
            Imported("", Smart.parse(line))
        } catch (e: Smart.ParseError) {
            throw ImportError("Couldn't find the list in that. Paste the AI's whole answer, including the code block.")
        }
    }

    /** The first {...} that parses as JSON and looks like a Drift list. */
    private fun jsonIn(text: String): JSONObject? {
        var start = text.indexOf('{')
        while (start >= 0) {
            var depth = 0
            var inStr = false
            var esc = false
            for (i in start until text.length) {
                val c = text[i]
                if (inStr) {
                    if (esc) esc = false
                    else if (c == '\\') esc = true
                    else if (c == '"') inStr = false
                    continue
                }
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            val o = runCatching { JSONObject(text.substring(start, i + 1)) }.getOrNull()
                            if (o != null && (o.has("rules") || o.has(FORMAT))) return o
                            break
                        }
                    }
                }
            }
            start = text.indexOf('{', start + 1)
        }
        return null
    }
}
