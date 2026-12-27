package com.opus.music.data

/** Home rails the user can show/hide and reorder (simple, no style maze). */
object HomeRails {
    const val RECENT = "recent"
    const val NEWEST = "newest"
    const val JUMP_BACK = "jump_back"
    const val HEAVY = "heavy"
    const val MOST_PLAYED = "most_played"
    const val DISCOVER = "discover"
    const val STATIONS = "stations"
    const val PINNED = "pinned"

    val ALL = listOf(JUMP_BACK, RECENT, STATIONS, NEWEST, PINNED, HEAVY, MOST_PLAYED, DISCOVER)

    fun label(id: String): String = when (id) {
        RECENT -> "Recently Added"
        NEWEST -> "Newest Releases"
        JUMP_BACK -> "Recently Played"
        HEAVY -> "Heavy Rotation"
        MOST_PLAYED -> "Most Played"
        DISCOVER -> "Discover"
        STATIONS -> "Made for You"
        PINNED -> "Pinned"
        else -> id
    }

    /** Stored order may be stale/corrupt: keep known ids once, append missing. */
    fun normalize(order: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        for (id in order) if (id in ALL) seen.add(id)
        for (id in ALL) seen.add(id)
        return seen.toList()
    }

    fun visible(order: List<String>, hidden: Set<String>): List<String> =
        normalize(order).filter { it !in hidden }

    fun move(order: List<String>, id: String, delta: Int): List<String> {
        val list = normalize(order).toMutableList()
        val from = list.indexOf(id)
        if (from < 0) return list
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (to == from) return list
        val item = list.removeAt(from)
        list.add(to, item)
        return list
    }
}
