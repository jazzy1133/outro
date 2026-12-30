import com.opus.music.cast.RawAirPlayService
import com.opus.music.cast.cleanAirPlayName
import com.opus.music.cast.mergeAirPlayServices

/**
 * JVM self-tests for the per-device merge of NSD AirPlay/RAOP services
 * — ported from Airvia 1.2.4's tests/test_discovery_merge.kt
 * (issue #2): split-service receivers like Kodi/LibreELEC advertise
 * _airplay._tcp and _raop._tcp on DIFFERENT ports, and the RAOP
 * failover must target the RAOP port, not the AirPlay port.
 *
 * Adaptation note: Airvia passes its Speaker model through an Intent
 * codec (SpeakerWire) between discovery and engine, and its companion
 * test proves raopPort/raopEt survive that hop — the hop that vc7
 * lost. Outro has no such hop: the merged AirPlaySpeaker object flows
 * CastManager -> transport unchanged, so the merge output itself is
 * the last place the fields can be lost, and it is what is asserted
 * here (plus a static check in test_140.py that RaopTransport.play
 * consumes sp.raopPort / sp.raopEt).
 */
var failures = 0

fun check(name: String, cond: Boolean) {
    if (cond) println("PASS: $name") else {
        println("FAIL: $name")
        failures++
    }
}

fun svc(name: String, host: String, port: Int, raop: Boolean, et: String? = null): RawAirPlayService =
    RawAirPlayService(
        rawName = if (raop) "B827EB000000@$name" else name,
        name = name,
        host = host,
        port = port,
        et = et,
        isRaopService = raop,
    )

fun main() {
    // --- Name cleaning (RAOP "MAC@Name" form) ---
    check("cleanName strips MAC@ prefix", cleanAirPlayName("B827EB123456@Living Room") == "Living Room")
    check("cleanName keeps clean names", cleanAirPlayName("Bedroom") == "Bedroom")
    check("cleanName trims", cleanAirPlayName("  Porch  ") == "Porch")

    // 1) Kodi/LibreELEC: one device, AirPlay :36667 (no et), RAOP :36666 (et 0,1).
    val kodi = mergeAirPlayServices(
        listOf(
            svc("libreelec", "192.168.123.100", 36667, raop = false),
            svc("libreelec", "192.168.123.100", 36666, raop = true, et = "0,1"),
        ),
    )
    check("kodi: merged to one device", kodi.size == 1)
    check("kodi: primary port is the AirPlay port", kodi[0].port == 36667)
    check("kodi: raopPort remembered", kodi[0].raopPort == 36666)
    check("kodi: raopEt remembered", kodi[0].raopEt == "0,1")
    check("kodi: failover target = raopPort", (kodi[0].raopPort ?: kodi[0].port) == 36666)
    check("kodi: id keeps the RAOP raw-name form", kodi[0].id == "raop:B827EB000000@libreelec")

    // 2) Same pair, RAOP resolved first (resolve order must not matter).
    val kodiRev = mergeAirPlayServices(
        listOf(
            svc("libreelec", "192.168.123.100", 36666, raop = true, et = "0,1"),
            svc("libreelec", "192.168.123.100", 36667, raop = false),
        ),
    )
    check("kodi reversed: still one device, AirPlay primary", kodiRev.size == 1 && kodiRev[0].port == 36667 && kodiRev[0].raopPort == 36666)

    // 3) HomePod: both services on :7000 — merged, no separate RAOP port.
    val pod = mergeAirPlayServices(
        listOf(
            svc("Bedroom", "192.168.1.148", 7000, raop = true, et = "0,3,5"),
            svc("Bedroom", "192.168.1.148", 7000, raop = false),
        ),
    )
    check("homepod: merged to one device", pod.size == 1)
    check("homepod: raopPort null (same port)", pod[0].raopPort == null)
    check("homepod: et kept from RAOP TXT", pod[0].et == "0,3,5")
    check("homepod: failover target = own port", (pod[0].raopPort ?: pod[0].port) == 7000)

    // 4) RAOP-only receiver (old AirPort Express style): passes through.
    val raopOnly = mergeAirPlayServices(
        listOf(svc("Express", "192.168.1.50", 5000, raop = true, et = "0,1")),
    )
    check("raop-only: single entry, own port", raopOnly.size == 1 && raopOnly[0].port == 5000 && raopOnly[0].raopPort == null)

    // 5) AirPlay-only device: passes through.
    val apOnly = mergeAirPlayServices(
        listOf(svc("TV", "192.168.1.60", 7000, raop = false)),
    )
    check("airplay-only: single entry", apOnly.size == 1 && apOnly[0].raopPort == null)

    // 6) Same display name on two different hosts must NOT merge.
    val twoHosts = mergeAirPlayServices(
        listOf(
            svc("Speaker", "192.168.1.1", 7000, raop = false),
            svc("Speaker", "192.168.1.2", 7000, raop = false),
        ),
    )
    check("same name, two hosts: two devices", twoHosts.size == 2)

    // 7) First-seen device order is preserved across devices.
    val multi = mergeAirPlayServices(
        listOf(
            svc("libreelec", "192.168.123.100", 36667, raop = false),
            svc("Bedroom", "192.168.1.148", 7000, raop = false),
            svc("libreelec", "192.168.123.100", 36666, raop = true, et = "0,1"),
        ),
    )
    check("order: kodi first, homepod second", multi.size == 2 && multi[0].name == "libreelec" && multi[1].name == "Bedroom")

    if (failures > 0) {
        println("RESULT: $failures FAILURES")
        kotlin.system.exitProcess(1)
    }
    println("ALL SPEAKER MERGE CHECKS PASSED")
}
