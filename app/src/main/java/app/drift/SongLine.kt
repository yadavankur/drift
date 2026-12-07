package app.drift

/**
 * The line under a song's title (Ankur, 7 Dec):
 *   artist (at most two)  +  (album)  or, with no usable album,  /folder/
 *   e.g. "Patrick Doyle (Thor)", "Hans Zimmer, A. R. Rahman /OST/", "/Download/"
 * Plain Kotlin, no Android.
 */
object SongLine {
    data class Parts(val artists: String, val album: String, val folder: String) {
        /** For lists, the car and the long-press card. */
        val line: String get() = listOf(artists, if (album.isNotEmpty()) "($album)" else if (folder.isNotEmpty()) "/$folder/" else "")
            .filter { it.isNotEmpty() }.joinToString(" ")

        /** Under the title in Now Playing, where the album sits next to the title instead. */
        val underTitle: String get() = listOf(artists, if (album.isEmpty() && folder.isNotEmpty()) "/$folder/" else "")
            .filter { it.isNotEmpty() }.joinToString(" ")
    }

    private val split = Regex("\\s*(?:,|;|&|/|\\bfeat\\.?\\s|\\bft\\.?\\s|\\bfeaturing\\s)\\s*", RegexOption.IGNORE_CASE)
    private val junk = setOf("unknown", "<unknown>", "unknown album", "unknown artist")

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * [folder] is the song's folder path ("Music/OST/"); [base] is the chosen music folder, which is skipped
     * because every song is in it.
     */
    /** The album tag, or "" when Android just filled in the folder's name (#50). */
    fun realAlbum(albumTag: String?, folder: String): String {
        val a = albumTag?.trim().orEmpty()
        if (a.isEmpty() || a.lowercase() in junk) return ""
        return if (norm(a) == norm(folder.trim().trim('/').substringAfterLast('/'))) "" else a
    }

    fun of(title: String, artistTag: String?, albumTag: String?, folder: String, base: String?): Parts {
        val artistList = artistTag?.trim().orEmpty()
            .takeIf { it.lowercase() !in junk }
            ?.split(split)?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinctBy { it.lowercase() }
            .orEmpty()
        val artists = artistList.take(2).joinToString(", ")

        val path = folder.trim().trim('/')
        val isBase = base != null && path.equals(base.trim().trim('/'), ignoreCase = true)
        val folderName = if (path.isEmpty() || isBase) "" else path.substringAfterLast('/')

        // Android fills a missing album tag with the folder name, so an album equal to the folder isn't an album.
        val a = albumTag?.trim().orEmpty()
        val album = when {
            a.isEmpty() || a.lowercase() in junk -> ""
            norm(a) == norm(path.substringAfterLast('/')) -> ""
            artistList.any { norm(it) == norm(a) } || norm(a) == norm(artistTag.orEmpty()) -> ""
            norm(title).contains(norm(a)) -> ""
            else -> a
        }
        return Parts(artists, album, folderName)
    }
}
