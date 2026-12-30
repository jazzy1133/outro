// JVM tests for the offline write-back outbox (Phase F3):
// data/WriteBackQueue.kt's pure Outbox logic. Android-free surface.
// Run against the app's compiled classes jar (app-classes.jar) plus
// the serialization jars the app itself resolves.
import com.opus.music.data.Outbox
import com.opus.music.data.OutboxState
import kotlinx.serialization.json.Json

private var pass = 0
private var fail = 0
private fun check(name: String, cond: Boolean) {
    if (cond) { pass++; println("PASS  $name") }
    else { fail++; println("FAIL  $name") }
}

private val json = Json { ignoreUnknownKeys = true }
private fun roundTrip(o: Outbox): Outbox {
    val raw = json.encodeToString(OutboxState.serializer(), o.state)
    return Outbox(json.decodeFromString<OutboxState>(raw))
}

fun main() {
    // Star latest-wins: star then unstar leaves only the unstar.
    run {
        val o = Outbox()
        o.enqueueStar("s1", true)
        o.enqueueStar("s1", false)
        check("star latest-wins single entry", o.state.stars.size == 1)
        check("star latest-wins value",
            o.state.stars.single().starred == false)
        check("star id kept", o.state.stars.single().id == "s1")
    }
    // Distinct songs coexist.
    run {
        val o = Outbox()
        o.enqueueStar("a", true)
        o.enqueueStar("b", false)
        check("stars for two songs", o.state.stars.size == 2)
    }
    // Scrobbles append in order, elapsed preserved.
    run {
        val o = Outbox()
        o.enqueueScrobble("s1", 60_000, 1_000)
        o.enqueueScrobble("s2", 90_000, 2_000)
        check("scrobbles keep order",
            o.state.scrobbles.map { it.id } == listOf("s1", "s2"))
        check("scrobble elapsed kept",
            o.state.scrobbles[1].elapsedMs == 90_000L)
    }
    // Cap: 250 enqueues keep the newest 200.
    run {
        val o = Outbox()
        repeat(250) { o.enqueueScrobble("song$it", 1_000, it.toLong()) }
        check("scrobble cap 200", o.state.scrobbles.size == Outbox.MAX_SCROBBLES)
        check("cap drops oldest", o.state.scrobbles.first().id == "song50")
    }
    // Drops remove exactly the flushed op.
    run {
        val o = Outbox()
        o.enqueueStar("s1", true)
        o.enqueueScrobble("s1", 5_000, 1)
        o.enqueueScrobble("s2", 6_000, 2)
        o.dropStar(o.state.stars.single())
        o.dropScrobble(o.state.scrobbles.first())
        check("dropStar removes star", o.state.stars.isEmpty())
        check("dropScrobble removes that op",
            o.state.scrobbles.map { it.id } == listOf("s2"))
    }
    // Serialize/parse round trip (the WriteBackQueue persistence shape).
    run {
        val o = Outbox()
        o.enqueueStar("x", true)
        o.enqueueStar("y", false)
        o.enqueueScrobble("x", 42_000, 7)
        val back = roundTrip(o)
        check("round-trip stars", back.state.stars == o.state.stars)
        check("round-trip scrobbles",
            back.state.scrobbles == o.state.scrobbles)
        check("round-trip not empty", !back.isEmpty)
    }
    // Garbage persisted JSON decodes to an empty state downstream:
    // WriteBackQueue catches decode failures -> OutboxState().
    run {
        val st = try {
            json.decodeFromString<OutboxState>("not json {{{")
        } catch (_: Exception) { OutboxState() }
        check("garbage -> empty outbox", Outbox(st).isEmpty)
        check("fresh outbox is empty", Outbox().isEmpty)
    }
    // A star dropped after reload stays dropped after re-save.
    run {
        val o = Outbox()
        o.enqueueStar("z", true)
        val reloaded = roundTrip(o)
        reloaded.dropStar(reloaded.state.stars.single())
        check("dropped star stays dropped",
            roundTrip(reloaded).state.stars.isEmpty())
    }

    println("---")
    println("$pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
