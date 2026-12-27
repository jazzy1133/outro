package com.opus.music.party

/**
 * Pure guest-policy logic for Party Queue (no Android dependencies,
 * unit-testable on the JVM).
 *
 * Each guest is identified by an opaque guest KEY: since 1.4.0 that is
 * a random token the guest's browser keeps in a cookie/localStorage
 * (PartyServer resolves it; the raw IP is only a fallback when a client
 * sends no token), so a Wi-Fi blip no longer costs a guest their votes
 * or remaining adds. Guests may add a limited number of songs and vote
 * once per song.
 *
 * Thread safety: the embedded web server calls into this from its own
 * request threads, so every method is synchronized.
 */
class PartyPolicy(
    @Volatile var maxAddsPerGuest: Int = 3,
    @Volatile var votingEnabled: Boolean = true
) {
    private val addsUsed = mutableMapOf<String, Int>()
    private val votes = mutableMapOf<String, MutableSet<String>>() // songId -> guest ips

    /** True if this guest may add another song right now. */
    @Synchronized
    fun canAdd(guestKey: String): Boolean =
        (addsUsed[guestKey] ?: 0) < maxAddsPerGuest.coerceAtLeast(0)

    @Synchronized
    fun recordAdd(guestKey: String) {
        addsUsed[guestKey] = (addsUsed[guestKey] ?: 0) + 1
    }

    /**
     * Atomically check the limit and consume one add.
     * @return true if the add was allowed (and counted).
     */
    @Synchronized
    fun tryAdd(guestKey: String): Boolean {
        if (!canAdd(guestKey)) return false
        recordAdd(guestKey)
        return true
    }

    @Synchronized
    fun addsRemaining(guestKey: String): Int =
        (maxAddsPerGuest - (addsUsed[guestKey] ?: 0)).coerceAtLeast(0)

    /**
     * Cast (or retract) a vote. Returns true if the song is now voted by
     * this guest, false if the vote was retracted or voting is disabled.
     */
    @Synchronized
    fun toggleVote(songId: String, guestKey: String): Boolean {
        if (!votingEnabled) return false
        val set = votes.getOrPut(songId) { mutableSetOf() }
        return if (set.contains(guestKey)) {
            set.remove(guestKey)
            false
        } else {
            set.add(guestKey)
            true
        }
    }

    /**
     * Cast a vote WITHOUT toggling: used when a guest adds a song that
     * is already queued (the add becomes their vote — H4 duplicate
     * merge). A duplicate add must never retract an existing vote.
     * @return true if the guest's vote is recorded after the call.
     */
    @Synchronized
    fun castVote(songId: String, guestKey: String): Boolean {
        if (!votingEnabled) return false
        votes.getOrPut(songId) { mutableSetOf() }.add(guestKey)
        return true
    }

    @Synchronized
    fun voteCount(songId: String): Int = votes[songId]?.size ?: 0

    @Synchronized
    fun hasVoted(songId: String, guestKey: String): Boolean =
        votes[songId]?.contains(guestKey) == true

    /** Order song ids by votes (desc), stable for ties. */
    @Synchronized
    fun orderByVotes(ids: List<String>): List<String> =
        ids.sortedWith(compareByDescending<String> { voteCount(it) }.thenBy { ids.indexOf(it) })

    @Synchronized
    fun clearVotesFor(songId: String) {
        votes.remove(songId)
    }

    @Synchronized
    fun reset() {
        addsUsed.clear()
        votes.clear()
    }
}

/**
 * Auto-DJ top-up decision (pure, JVM-tested): top up only while GUEST
 * picks are below [threshold]; fill the upcoming queue back up to
 * [threshold] total entries (Auto-DJ picks don't count as guest picks,
 * but they do fill the queue, so each top-up terminates).
 */
fun autoDjShortfall(upcomingTotal: Int, guestUpcoming: Int, threshold: Int, enabled: Boolean): Int {
    if (!enabled) return 0
    if (guestUpcoming >= threshold) return 0
    return (threshold - upcomingTotal).coerceAtLeast(0)
}
