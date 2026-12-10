package app.drift

/**
 * "Make a skin with AI" (#24): the same pattern as [AiBuild]. One prompt that holds everything an
 * AI needs to write a skin.json, generated from Drift's own lists (layouts, fonts, shapes) so it
 * can't drift out of date, ending with a question. What the AI answers is then just another
 * untrusted skin file: it goes through [SkinFile] like any other and is tried before it's kept.
 *
 * Plain Kotlin (no Android).
 */
object SkinAi {
    const val GUIDE_URL = "https://yadavankur.github.io/drift/skins-ai.html"

    fun prompt(): String = buildString {
        appendLine("You are helping me make a skin (a look) for Drift, my Android music player.")
        appendLine("A skin only changes colours, fonts, the Now Playing layout and decorations. You write one JSON file.")
        appendLine("FIRST: if you can open web pages, read the full guide before replying: $GUIDE_URL")
        appendLine()
        appendLine("THE FILE (every part except format, version and name is optional):")
        appendLine("""{"format": "drift-skin", "version": 1, "name": "Short name", "emblem": "🎄",""")
        appendLine(""" "layout": "drift", "fonts": {"title": "sans", "text": "sans"}, "motion": "calm",""")
        appendLine(""" "colors": {"background": "#0B0D12", "surface": "#161A24", "accent": "#FF7A45", "accent2": "#FFC069", "accent3": "#6FE3D0", "textLo": "#8A93A8", "textHi": "#ECEFF5"},""")
        appendLine(""" "backdrop": {"glow": "song", "glowColors": ["#..", "#.."], "gradient": ["#top", "#bottom"]},""")
        appendLine(""" "particles": {...}, "frame": {...}, "halo": {...}, "hangings": {...}, "corners": {...}}""")
        appendLine()
        appendLine("COLOURS: \"#RRGGBB\". background = screens (dark works best), surface = cards and sheets,")
        appendLine("accent = play button, heart, switches; accent2/accent3 = the other highlights; textLo = quiet text; textHi = main text.")
        appendLine("Text must stand out clearly from background and surface (Drift fixes it if not).")
        appendLine("layout: " + PlayerLayout.entries.joinToString(", ") { it.id } +
            " (drift = Drift's own; tape = cassette deck; glass = frosted panels over the blurred cover;" +
            " orbit = round turning cover with a progress ring; brutal = hard edges, thick borders, hazard stripes).")
        appendLine("fonts (title = big text, text = everything else): " + FontChoice.entries.joinToString(", ") { it.id } +
            " (orbitron = techy, cinzel = elegant capitals, bebas = tall condensed).")
        appendLine("motion: " + MotionLevel.entries.joinToString(", ") { it.id } + ". emblem: ONE emoji, shown on Drift's cover tiles in the car.")
        appendLine("backdrop.glow: song (the song's own colour), fixed (glowColors), off.")
        appendLine()
        appendLine("DECORATIONS (shapes Drift draws, behind the controls; all optional):")
        appendLine("Every decoration has: \"shape\", \"colors\": [\"#..\"], \"size\": [min, max] (dp, 1-64), \"opacity\": [min, max] (0-1), \"glow\": true/false.")
        appendLine("shape: " + ShapeKind.entries.joinToString(", ") { it.id } + ".")
        appendLine("  star and polygon take \"points\": 3-12. emoji takes \"emoji\": [\"🪔\", \"✨\"] (real emoji only, up to 8).")
        appendLine("- particles: \"count\" 1-150, \"speed\" 0-3, \"direction\": fall|rise|drift, \"spin\": true/false, \"react\": none|bass|beat")
        appendLine("- frame (around the cover): \"repeat\" 3-120, \"rings\" 1-3, \"radius\" 0.8-1.4, \"around\": ring|square, \"spin\": none|slow|beat")
        appendLine("- halo (around the play button): \"repeat\" 3-48, \"radius\" 1-2.2, \"spin\": none|slow|beat")
        appendLine("- hangings (along the top): \"count\" 1-24, \"where\": top|bottom|both, \"strings\": true/false, \"sway\": true/false")
        appendLine("- corners (clusters): \"count\" 1-12, \"where\": [\"topLeft\", \"topRight\", \"bottomLeft\", \"bottomRight\"]")
        appendLine()
        appendLine("TASTE: keep it light. 20-60 particles, small sizes (2-8), calm motion; let the music and cover stay the stars.")
        appendLine("Pictures need a zip, so don't use \"images\"; use shapes and emoji instead.")
        appendLine()
        appendLine("ANSWER FORMAT: one short sentence about the skin, then exactly one JSON code block with the whole file.")
        appendLine("No comments inside the JSON. If I ask for changes, send the whole file again.")
        appendLine()
        appendLine("Now ask me exactly this, word for word, and then wait for my answer:")
        appendLine()
        for (q in QUESTION) appendLine(q)
    }

    val QUESTION = listOf(
        "What should your Drift skin feel like? For example:",
        "• Cosy autumn evening, warm oranges, falling leaves 🍂",
        "• Neon arcade with a tape deck",
        "• Calm ocean, glassy and blue, gentle bubbles",
        "• My favourite team's colours",
    )

    /** The skin file inside whatever the AI answered (with prose or ``` fences around it). */
    fun read(pasted: String): SkinFile.Result {
        val text = pasted.trim()
        if (text.isEmpty()) return SkinFile.Result.Bad("Nothing to use yet: copy the AI's whole answer, then paste")
        val json = jsonIn(text) ?: return SkinFile.Result.Bad("Couldn't find a skin in that. Copy the AI's whole answer, including the code block.")
        return SkinFile.read(json.toByteArray())
    }

    /** The first {...} block that mentions "drift-skin". */
    private fun jsonIn(text: String): String? {
        var start = text.indexOf('{')
        while (start >= 0) {
            var depth = 0
            var inStr = false
            var esc = false
            for (i in start until text.length) {
                val c = text[i]
                if (inStr) {
                    if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
                    continue
                }
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            val block = text.substring(start, i + 1)
                            if (block.contains("drift-skin")) return block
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
