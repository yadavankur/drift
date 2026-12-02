package app.drift

/** Turns messy download filenames into readable titles. */
object Names {
    private val uuid = Regex("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$")
    private val ext = Regex("\\.(mp3|m4a|aac|flac|ogg|opus|wav|wma)$", RegexOption.IGNORE_CASE)
    private val contraction = Regex("(?<=[A-Za-z])_(s|t|re|ll|ve|d|m)\\b")
    private val trackNo = Regex("^(\\d{1,3}\\s*[.)]\\s+|\\d{1,2}\\s+-\\s+)")
    private val noiseBracket = Regex(
        "[(\\[][^)\\]]*(official|video|lyric|audio|\\bhd\\b|4k|full song)[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE,
    )
    private val noise = Regex(
        "\\b(full video song|full video|video song|full song|official music video|official video|" +
            "official audio|lyrical video|lyric video|lyrics|new video|hd|4k)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val dots = Regex("(\\s*·\\s*)+")

    fun clean(raw: String): String {
        var t = raw.trim().replace(ext, "")
        if (uuid.matches(t)) return "Untitled track"
        t = t.replace(contraction, "'\$1")
        t = t.replace(" _ ", " · ").replace(" | ", " · ")
        t = t.replace('_', ' ')
        t = t.replace(noiseBracket, " ")
        t = t.replace(noise, " ")
        t = t.replace(trackNo, "")
        t = t.replace(Regex("\\s+"), " ")
        t = t.replace(dots, " · ")
        t = t.trim { it == ' ' || it == '-' || it == '·' || it == ':' || it == '|' }
        t = t.ifBlank { raw }
        // Capitalise the first English letter (display only; files aren't renamed).
        val i = t.indexOfFirst { it.isLetter() }
        if (i >= 0 && t[i] in 'a'..'z') t = t.substring(0, i) + t[i].uppercaseChar() + t.substring(i + 1)
        return t
    }
}
