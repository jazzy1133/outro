package com.opus.music.cast

/** Speaker families Outro can cast to. */
enum class SpeakerKind(val label: String) {
    SONOS("Sonos"),
    CHROMECAST("Chromecast"),
    AIRPLAY("AirPlay"),
}

/** A discovered speaker. */
sealed interface SpeakerDevice {
    val id: String
    val name: String
    val kind: SpeakerKind
}

data class SonosSpeaker(
    override val id: String,
    override val name: String,
    val avTransportUrl: String,
    /** RenderingControl control URL (volume); null when discovery didn't see it. */
    val renderingControlUrl: String? = null,
) : SpeakerDevice {
    override val kind: SpeakerKind = SpeakerKind.SONOS
}

/** A discovered AirPlay/RAOP speaker (HomePod, Apple TV, AirPort Express …). */
data class AirPlaySpeaker(
    override val id: String,
    override val name: String,
    val host: String,
    val port: Int,
    /**
     * Raw `et` TXT-record value (e.g. "0,3,5"): the encryption types the
     * speaker advertises — 0 = clear, 1 = classic RSA key exchange
     * (a=rsaaeskey), 3/5 = FairPlay (needs Apple's keys; unsupported).
     * The ANNOUNCE must offer one of these, or the speaker rejects it.
     */
    val et: String? = null,
    /**
     * Port of the same device's `_raop._tcp` service when it differs from
     * [port] (split-service receivers like Kodi/LibreELEC advertise AirPlay
     * and RAOP on different ports). The RAOP failover must target this
     * port; null means RAOP lives on [port] itself (Apple receivers,
     * RAOP-only devices). Set by the discovery merge — see
     * [mergeAirPlayServices]. Ported from Airvia 1.2.4.
     */
    val raopPort: Int? = null,
    /** `et` modes taken from the `_raop._tcp` TXT, when a sibling exists. */
    val raopEt: String? = null,
) : SpeakerDevice {
    override val kind: SpeakerKind = SpeakerKind.AIRPLAY
}


/**
 * One raw NSD service entry, before device merging. Pure data — no
 * Android APIs — so the merge below is unit-testable on the JVM.
 */
data class RawAirPlayService(
    /** Service name exactly as advertised (RAOP form: "<id>@<name>"). */
    val rawName: String,
    /** Display name with any "<id>@" prefix stripped. */
    val name: String,
    val host: String,
    val port: Int,
    /** TXT `et` value, when present. */
    val et: String?,
    /** True when this entry came from `_raop._tcp` (vs `_airplay._tcp`). */
    val isRaopService: Boolean,
)

/**
 * Merge the raw `_airplay._tcp` / `_raop._tcp` entries of one physical
 * device (same host + cleaned display name) into a single
 * [AirPlaySpeaker]: the AirPlay entry is primary ([AirPlaySpeaker.port]
 * is the AP2 target), and a RAOP sibling on a different port is
 * remembered in [AirPlaySpeaker.raopPort] / [AirPlaySpeaker.raopEt] so
 * the RAOP failover can aim at the right endpoint. Devices advertising
 * only one service pass through unchanged. First-seen device order is
 * preserved. The speaker id keeps today's `raop:<rawName>` form,
 * preferring the RAOP entry's raw name so ids stay stable for devices
 * that were already discoverable before the merge existed.
 *
 * Ported from Airvia 1.2.4's mergeDeviceSpeakers (issue #2: the RAOP
 * failover broke on split-port receivers like Kodi/LibreELEC because it
 * reused the AirPlay port).
 */
fun mergeAirPlayServices(raw: List<RawAirPlayService>): List<AirPlaySpeaker> {
    val groups = LinkedHashMap<String, MutableList<RawAirPlayService>>()
    for (svc in raw) {
        val key = "${svc.host.lowercase()}|${svc.name.lowercase()}"
        groups.getOrPut(key) { ArrayList() }.add(svc)
    }
    val out = ArrayList<AirPlaySpeaker>(groups.size)
    for (group in groups.values) {
        val airplay = group.firstOrNull { !it.isRaopService }
        val raop = group.firstOrNull { it.isRaopService }
        val primary = airplay ?: raop ?: continue
        var raopPort: Int? = null
        var raopEt: String? = null
        if (airplay != null && raop != null && raop.port != primary.port) {
            raopPort = raop.port
            raopEt = raop.et
        }
        out.add(
            AirPlaySpeaker(
                id = "raop:${(raop ?: primary).rawName}",
                name = primary.name,
                host = primary.host,
                port = primary.port,
                et = primary.et ?: raop?.et,
                raopPort = raopPort,
                raopEt = raopEt,
            ),
        )
    }
    return out
}

/**
 * Strip the "<device-id>@" prefix RAOP service names carry
 * ("B8:27:EB:…@Living Room" → "Living Room"). `_airplay._tcp` names
 * are already clean. Matches Airvia's cleanName.
 */
fun cleanAirPlayName(raw: String): String =
    if (raw.contains("@")) raw.substringAfterLast("@").trim() else raw.trim()
