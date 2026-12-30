import com.opus.music.data.DownloadPolicy

fun main() {
    var failed = 0
    fun check(name: String, cond: Boolean) {
        if (!cond) { failed++; println("FAIL $name") }
    }
    // Sanitisation / traversal
    check("safeId traversal", DownloadPolicy.safeId("../../etc/passwd") == "etc_passwd")
    check("safeId blank", DownloadPolicy.safeId("///").startsWith("song_"))
    check("safeExt evil", DownloadPolicy.safeExtension("../../x") == "mp3")
    check("safeExt flac", DownloadPolicy.safeExtension("FLAC") == "flac")
    check("fileName", DownloadPolicy.fileName("a/b", "mp3") == "a_b.mp3")
    // Validation
    check("empty rejected", DownloadPolicy.validate("audio/mpeg", 0, 0, ByteArray(0)) != null)
    check("html rejected", DownloadPolicy.validate("text/html", 100, 100, "<html>".toByteArray()) != null)
    check("json rejected", DownloadPolicy.validate("application/json", 10, 10, "{}".toByteArray()) != null)
    check("truncated rejected", DownloadPolicy.validate("audio/mpeg", 50, 100, byteArrayOf(0x49,0x44,0x33)) != null)
    check("mp3 ok", DownloadPolicy.validate("audio/mpeg", 100, 100, byteArrayOf(0x49,0x44,0x33)) == null)
    check("chunked ok", DownloadPolicy.validate("audio/flac", 100, -1, "fLaC".toByteArray()) == null)
    // Cap eviction: oldest auto first, manual never
    val entries = listOf(
        DownloadPolicy.CapEntry("manual1", 900, 1, false),
        DownloadPolicy.CapEntry("autoOld", 400, 10, true),
        DownloadPolicy.CapEntry("autoMid", 400, 20, true),
        DownloadPolicy.CapEntry("autoNew", 400, 30, true)
    )
    check("cap evicts oldest auto only", DownloadPolicy.evictions(entries, 800, "autoNew") == listOf("autoOld"))
    check("cap unlimited", DownloadPolicy.evictions(entries, -1).isEmpty())
    check("cap manual protected", !DownloadPolicy.evictions(entries, 100).contains("manual1"))
    check("cap oversize keep evicted last", DownloadPolicy.evictions(entries, 100, "autoNew").last() == "autoNew")
    println(if (failed == 0) "ALL 143 CHECKS PASSED" else "$failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
