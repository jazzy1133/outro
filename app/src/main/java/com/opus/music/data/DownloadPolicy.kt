package com.opus.music.data

/** Pure download validation / storage-cap policy (swarm S2/S4). JVM-testable logic mirrored in scripts/test_143.py. */
object DownloadPolicy {
    val AUDIO_EXTENSIONS = setOf("mp3","flac","m4a","aac","ogg","opus","wav","wma","aif","aiff","mp4","m4b")
    fun safeId(id: String): String {
        val s = id.replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_','-')
        return if (s.isBlank()) "song_" + (id.hashCode().toUInt().toString(16)) else s.take(120)
    }
    fun safeExtension(suffix: String?): String {
        val e = suffix?.lowercase()?.trim()?.trimStart('.')?.replace(Regex("[^a-z0-9]"), "") ?: ""
        return if (e in AUDIO_EXTENSIONS) e else "mp3"
    }
    fun fileName(id: String, suffix: String?): String = "${safeId(id)}.${safeExtension(suffix)}"
    /** Reject HTTP-200 error pages etc. Returns error string or null if acceptable. */
    fun validate(contentType: String?, sizeBytes: Long, expectedBytes: Long, header: ByteArray): String? {
        if (sizeBytes <= 0L) return "Download was empty"
        if (expectedBytes > 0 && sizeBytes != expectedBytes) return "Download incomplete: $sizeBytes of $expectedBytes bytes"
        val ct = contentType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
        if (ct.startsWith("text/") || ct == "application/json" || ct == "application/xml" || ct == "text/xml") {
            return "Server sent an error page instead of audio"
        }
        val head = header.take(64).toByteArray().decodeToString().trimStart('\uFEFF',' ','\n','\r','\t')
        if (head.startsWith("<") || head.startsWith("{")) return "Server sent an error page instead of audio"
        return null
    }
    data class CapEntry(val id: String, val sizeBytes: Long, val downloadedAt: Long, val auto: Boolean, val pinned: Boolean = false)
    /**
     * Ids to evict so auto-downloaded total <= capBytes. Oldest auto first.
     * Manual downloads are NEVER returned. capBytes <=0 means unlimited.
     * [keepId] (just-downloaded) is evicted only if it alone exceeds cap.
     */
    fun evictions(entries: List<CapEntry>, capBytes: Long, keepId: String? = null): List<String> {
        if (capBytes <= 0) return emptyList()
        // Pinned (keep-downloaded) and manual files never evict; only
        // unpinned auto files count toward eviction pressure. Pinned
        // bytes still count in the total so the cap stays honest.
        var total = entries.filter { it.auto }.sumOf { it.sizeBytes.coerceAtLeast(0) }
        if (total <= capBytes) return emptyList()
        val out = mutableListOf<String>()
        val autos = entries.filter { it.auto && !it.pinned }.sortedBy { it.downloadedAt }
        for (e in autos) {
            if (total <= capBytes) break
            if (e.id == keepId) continue
            out += e.id; total -= e.sizeBytes.coerceAtLeast(0)
        }
        if (total > capBytes && keepId != null && autos.any { it.id == keepId }) out += keepId
        // If pinned/manual alone exceed the cap, nothing more evicts:
        // explicit keep-downloaded choices win over the auto cap.
        return out
    }
}
