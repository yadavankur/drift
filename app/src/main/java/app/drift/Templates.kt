package app.drift

/**
 * Ready-made rule lists (#41). Read-only: picking one opens the editor with a copy, and
 * "Save as" makes it your own. Plain Kotlin so the tests can check every one parses.
 */
object Templates {
    data class Template(val name: String, val about: String, val rules: String) {
        val group: Smart.Group get() = Smart.parse(rules)
    }

    val all = listOf(
        Template("Nintendo", "Zelda, Kirby and Pikmin, all in one place", "title contains (Zelda, Kirby, Pikmin)"),
        Template("Game soundtracks", "Anything marked OST, but not songs with Ghost in the name", "title has word OST and title doesn't contain ghost"),
        Template("Recently added", "The 15 newest songs on your phone", "sort by added desc limit 15"),
        Template("New this month", "Everything added in the last 30 days, newest first", "added in last 30 days sort by added desc"),
        Template("Most played lately", "Played 3 or more times in the last 30 days", "plays30 >= 3 sort by plays30 desc"),
        Template("Recently played", "Your last 50 songs, most recent first", "played ever sort by played desc limit 50"),
        Template("Not played in 6 months", "Songs you used to play and haven't for a while", "played more than 180 days ago sort by played asc"),
        Template("Never played", "Songs that haven't had a single play yet", "played never sort by added desc"),
        Template("Hearted, but not lately", "Favourites you haven't played this month", "hearted is yes and plays30 = 0"),
        Template("Long songs", "Over 6 minutes, longest first", "length > 6 sort by length desc"),
        Template("Rarely enjoyed", "Skipped far more than finished: candidates to delete", "rare is yes sort by skips desc"),
        Template("Shuffle's favourites", "The 50 songs the shuffle rates highest for you", "sort by score desc limit 50"),
    )
}
