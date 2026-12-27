package com.opus.music.data

/**
 * Graceful display names: servers (Navidrome with untagged files)
 * report "[Unknown Album]" / "[Unknown Artist]". Never show that
 * bracketed placeholder in rails — fall back to the artist, then a
 * plain noun.
 */
object DisplayNames {
    private val UNKNOWN = setOf(
        "", "unknown", "unknown album", "unknown artist", "unknown title",
        "[unknown album]", "[unknown artist]", "[unknown]", "<unknown>"
    )

    fun isUnknown(raw: String?): Boolean =
        raw?.trim()?.lowercase() in UNKNOWN

    private fun clean(raw: String?): String? {
        val t = raw?.trim().orEmpty()
        return if (isUnknown(t)) null else t
    }

    /** Album card title: album name, else artist, else "Album". */
    fun albumTitle(name: String?, artist: String?): String =
        clean(name) ?: clean(artist) ?: "Album"

    /** Album card subtitle: artist, else "Album" when title fell back. */
    fun albumSubtitle(name: String?, artist: String?): String =
        if (clean(name) == null && clean(artist) != null) "Album"
        else clean(artist) ?: "Album"

    /** Song title: title, else artist, else "Song". */
    fun songTitle(title: String?, artist: String?): String =
        clean(title) ?: clean(artist) ?: "Song"

    fun artistName(name: String?): String = clean(name) ?: "Artist"
}
