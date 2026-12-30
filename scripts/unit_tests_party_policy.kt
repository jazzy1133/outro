// Pure-JVM tests for the Phase H PartyPolicy additions: castVote
// (duplicate-merge semantics), token-keyed identity, and the Auto-DJ
// shortfall function. Compile PartyPolicy.kt alongside this file.
import com.opus.music.party.PartyPolicy
import com.opus.music.party.autoDjShortfall
var failures = 0
fun check(name: String, cond: Boolean) {
    if (cond) println("PASS: $name") else { println("FAIL: $name"); failures++ }
}

fun main() {
    // --- castVote never toggles off (H4) ---
    val p = PartyPolicy(maxAddsPerGuest = 3, votingEnabled = true)
    check("castVote records a vote", p.castVote("s1", "tokA") && p.voteCount("s1") == 1)
    check("castVote twice stays voted (no toggle-off)", p.castVote("s1", "tokA") && p.voteCount("s1") == 1)
    check("second guest's castVote adds up", p.castVote("s1", "tokB") && p.voteCount("s1") == 2)
    check("toggleVote still toggles", !p.toggleVote("s1", "tokA") && p.voteCount("s1") == 1)
    val pOff = PartyPolicy(votingEnabled = false)
    check("castVote is a no-op when voting is disabled", !pOff.castVote("s1", "tokA") && pOff.voteCount("s1") == 0)

    // --- token identity (H3): the key is the identity, not the network ---
    val p2 = PartyPolicy(maxAddsPerGuest = 2, votingEnabled = true)
    check("same token keeps its add budget", p2.tryAdd("tokX") && p2.tryAdd("tokX") && !p2.tryAdd("tokX"))
    check("a different token has its own budget", p2.tryAdd("tokY"))
    check("a token that rejoins keeps its votes", run {
        p2.castVote("s9", "tokX")
        // Simulate the guest's IP changing mid-party: PartyServer now
        // presents the SAME token, so policy state is untouched.
        p2.hasVoted("s9", "tokX") && p2.voteCount("s9") == 1
    })
    check("IP-fallback key is just another key", p2.tryAdd("192.168.1.44"))

    // --- Auto-DJ shortfall (H2) ---
    check("shortfall: empty queue, threshold 3 -> 3", autoDjShortfall(0, 0, 3, true) == 3)
    check("shortfall: 1 guest song of 1 total -> 2", autoDjShortfall(1, 1, 3, true) == 2)
    check("shortfall: guests at threshold -> 0", autoDjShortfall(5, 3, 3, true) == 0)
    check("shortfall: queue full of Auto-DJ picks -> 0 (terminates)",
        autoDjShortfall(3, 0, 3, true) == 0)
    check("shortfall: disabled -> 0", autoDjShortfall(0, 0, 3, false) == 0)
    check("shortfall: threshold 0 -> 0", autoDjShortfall(0, 0, 0, true) == 0)
    check("shortfall: 2 guest + 0 total impossible state clamps",
        autoDjShortfall(0, 2, 3, true) == 3)

    if (failures > 0) { println("$failures FAILURES"); kotlin.system.exitProcess(1) }
    println("ALL PARTY POLICY CHECKS PASSED")
}
