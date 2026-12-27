package com.opus.music.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Settings backup/export codec. Whitelist-only: credentials, accounts,
 * cast-device volumes and diagnostics can never enter an export, even if
 * a hand-edited file tries to smuggle them back in on import.
 */
object SettingsBackup {
    const val FORMAT = "outro-settings"
    const val VERSION = 1
    const val MAX_BYTES = 256 * 1024

    val ALLOWED_KEYS: Set<String> = setOf(
        "stream_bitrate", "download_bitrate", "scrobble_enabled",
        "prevent_screen_lock", "gapless_enabled", "artwork_high_quality",
        "crossfade_sec", "sleep_fade_min", "sleep_end_of_track",
        "auto_download_played", "offline_mix_enabled", "offline_mix_size",
        "offline_mix_wifi_only", "app_theme", "dynamic_color", "player_layout",
        "reduce_motion", "replaygain_mode", "eq_enabled", "eq_preset",
        "eq_bands", "eq_preamp", "volume_boost", "skip_silence", "compressor",
        "headphone_profile", "auto_download_cap_gb", "auto_download_wifi_only",
        "update_auto_check", "keep_playing_similar", "precache_next",
        "keep_favorites_downloaded", "album_sort", "home_rails_order",
        "home_rails_hidden", "pinned_albums", "pinned_playlists",
        "autoplay_mode", "precache_count", "artist_sort", "playlist_sort",
        "album_grid_cols",
        SwipeActions.KEY_MINI_UP, SwipeActions.KEY_MINI_DOWN,
        SwipeActions.KEY_MINI_LEFT, SwipeActions.KEY_MINI_RIGHT,
        SwipeActions.KEY_SONG_LEFT, SwipeActions.KEY_SONG_RIGHT
    )

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    /** [values] is a SharedPreferences-style map; only whitelisted scalars export. */
    fun encode(values: Map<String, Any?>, exportedAtMs: Long): String {
        val settings = buildJsonObject {
            for ((k, v) in values.toSortedMap()) {
                if (k !in ALLOWED_KEYS) continue
                when (v) {
                    is Boolean -> put(k, v)
                    is Int -> put(k, v)
                    is Long -> put(k, v)
                    is String -> put(k, v.take(4096))
                    else -> Unit
                }
            }
        }
        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("exportedAtMs", exportedAtMs)
            put("settings", settings)
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /** Returns whitelisted scalar values, or null for a bad/foreign file. */
    fun decode(text: String): Map<String, Any>? {
        if (text.length > MAX_BYTES) return null
        return try {
            val root = json.parseToJsonElement(text) as? JsonObject ?: return null
            val format = (root["format"] as? JsonPrimitive)?.contentOrNull
            if (format != FORMAT) return null
            val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: return null
            if (version < 1 || version > VERSION) return null
            val settings = root["settings"] as? JsonObject ?: return null
            val out = LinkedHashMap<String, Any>()
            for ((k, v) in settings) {
                if (k !in ALLOWED_KEYS) continue
                val p = v as? JsonPrimitive ?: continue
                when {
                    p.isString -> p.contentOrNull?.take(4096)?.let { out[k] = it }
                    p.booleanOrNull != null -> out[k] = p.booleanOrNull!!
                    p.intOrNull != null -> out[k] = p.intOrNull!!
                    p.longOrNull != null -> out[k] = p.longOrNull!!
                }
            }
            out
        } catch (_: Exception) { null }
    }
}
