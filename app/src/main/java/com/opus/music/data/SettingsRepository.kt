package com.opus.music.data

import android.content.Context
import android.content.SharedPreferences
import com.opus.music.player.EqualizerEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Stores server credentials in plain SharedPreferences.
 * (Encrypted prefs via Keystore/Tink caused startup crashes on some devices;
 *  plain prefs are stable. Credentials are only a music-server login.)
 */
class SettingsRepository(private val context: Context) {
    private val _config = MutableStateFlow<ServerConfig?>(null)
    val configFlow: Flow<ServerConfig?> = _config

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    val accountsFlow: Flow<List<Account>> = _accounts

    private val _activeAccount = MutableStateFlow<Account?>(null)
    val activeAccountFlow: Flow<Account?> = _activeAccount

    private val prefs: SharedPreferences by lazy {
        val p = context.getSharedPreferences("opus_prefs", Context.MODE_PRIVATE)
        _config.value = load(p)
        migrateAccounts(p)
        migrateDefaults144(p)
        p
    }

    /** Safe to call from any thread; never throws. */
    fun ensureInit() {
        try {
            prefs // trigger lazy init
        } catch (_: Exception) {}
    }

    private fun load(p: SharedPreferences): ServerConfig? {
        return try {
            val url = p.getString(KEY_URL, "").orEmpty().trim()
            val user = p.getString(KEY_USER, "").orEmpty().trim()
            val pass = p.getString(KEY_PASS, "").orEmpty()
            if (url.isBlank() || user.isBlank() || pass.isEmpty()) null
            else ServerConfig(url, user, pass)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun save(url: String, username: String, password: String) {
        ensureInit()
        val existing = _accounts.value
        if (existing.isEmpty()) {
            // First login ever: create the first account (synchronous commit,
            // so a crash seconds later can't lose the credentials).
            addAccount("", url, username, password)
        } else {
            // Update the active account's credentials in place.
            val active = _activeAccount.value ?: existing.first()
            val updated = active.copy(
                baseUrl = url.trim(),
                username = username.trim(),
                password = password
            )
            persistAccounts(prefs, existing.map { if (it.id == active.id) updated else it }, active.id)
        }
    }

    /** Logout: clear credentials only, keep theme/EQ/swipe/etc. (swarm S3). */
    suspend fun clear() {
        try {
            prefs.edit().remove(KEY_ACCOUNTS).remove(KEY_ACTIVE_ACCOUNT)
                .remove(KEY_URL).remove(KEY_USER).remove(KEY_PASS).commit()
        } catch (_: Exception) {}
        _config.value = null
        _accounts.value = emptyList()
        _activeAccount.value = null
    }

    // --- Multiple accounts ---

    fun getAccounts(): List<Account> {
        ensureInit()
        return _accounts.value
    }

    fun getActiveAccount(): Account? {
        ensureInit()
        return _activeAccount.value
    }

    /**
     * Save a new account and make it active. Returns the created account.
     * Uses commit() so the credentials survive an immediate crash.
     */
    fun addAccount(label: String, url: String, username: String, password: String): Account {
        ensureInit()
        val acc = Account(
            id = java.util.UUID.randomUUID().toString(),
            label = label.ifBlank { accountLabel(username, url) },
            baseUrl = url.trim(),
            username = username.trim(),
            password = password
        )
        persistAccounts(prefs, _accounts.value + acc, acc.id)
        return acc
    }

    fun setActiveAccountId(id: String) {
        ensureInit()
        if (_accounts.value.any { it.id == id }) {
            persistAccounts(prefs, _accounts.value, id)
        }
    }

    /**
     * Remove an account. Returns the account that is now active
     * (null when no accounts remain).
     */
    fun removeAccount(id: String): Account? {
        ensureInit()
        val list = _accounts.value.filterNot { it.id == id }
        val next = if (_activeAccount.value?.id == id) list.firstOrNull() else _activeAccount.value
        persistAccounts(prefs, list, next?.id)
        return next
    }

    /**
     * One-time migration: pre-1.1.0 installs stored a single set of
     * credentials in server_url/username/password. Adopt them as the
     * first account; the legacy keys are left untouched.
     */
    private fun migrateAccounts(p: SharedPreferences) {
        try {
            val raw = p.getString(KEY_ACCOUNTS, null)
            if (raw != null && parseAccounts(raw).isNotEmpty()) {
                val list = parseAccounts(raw)
                val activeId = p.getString(KEY_ACTIVE_ACCOUNT, null)
                val active = list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
                _accounts.value = list
                _activeAccount.value = active
                _config.value = active?.toConfig()
                return
            }
            if (raw != null) {
                // Corrupt/blank accounts_json: quarantine, fall through to legacy creds (S8).
                try { p.edit().putString("accounts_json_bad", raw).remove(KEY_ACCOUNTS).apply() } catch (_: Exception) {}
            }
            val url = p.getString(KEY_URL, "").orEmpty().trim()
            val user = p.getString(KEY_USER, "").orEmpty().trim()
            val pass = p.getString(KEY_PASS, "").orEmpty()
            if (url.isNotBlank() && user.isNotBlank() && pass.isNotEmpty()) {
                val acc = Account(
                    id = java.util.UUID.randomUUID().toString(),
                    label = accountLabel(user, url),
                    baseUrl = url,
                    username = user,
                    password = pass
                )
                persistAccounts(p, listOf(acc), acc.id)
            }
        } catch (_: Exception) {
        }
    }

    private fun persistAccounts(p: SharedPreferences, list: List<Account>, activeId: String?) {
        try {
            val arr = org.json.JSONArray()
            for (a in list) {
                arr.put(
                    org.json.JSONObject()
                        .put("id", a.id)
                        .put("label", a.label)
                        .put("url", a.baseUrl)
                        .put("user", a.username)
                        .put("pass", a.password)
                )
            }
            val ok = p.edit()
                .putString(KEY_ACCOUNTS, arr.toString())
                .putString(KEY_ACTIVE_ACCOUNT, activeId)
                .commit()
            if (!ok) return
        } catch (_: Exception) {
            return
        }
        _accounts.value = list
        val active = list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
        _activeAccount.value = active
        _config.value = active?.toConfig()
    }

    /** Valid http/https URL with a host (S8 corrupt-URL crash loop guard). */
    fun isValidServerUrl(url: String?): Boolean {
            val u = url?.trim().orEmpty(); if (u.isEmpty()) return false
            return try {
                val uri = java.net.URI(u)
                (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()
            } catch (_: Exception) { false }
    }
    private fun parseAccounts(raw: String): List<Account> {
        val out = ArrayList<Account>()
        try {
            val arr = org.json.JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isEmpty()) continue
                val u = o.optString("url").trim(); val usr = o.optString("user").trim()
                if (!isValidServerUrl(u) || usr.isEmpty() || o.optString("pass").isEmpty()) continue
                out.add(
                    Account(
                        id = id,
                        label = o.optString("label", "Server").ifEmpty { "Server" },
                        baseUrl = o.optString("url"),
                        username = o.optString("user"),
                        password = o.optString("pass")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    companion object {
        private const val KEY_URL = "server_url"
        private const val KEY_USER = "username"
        private const val KEY_PASS = "password"
        private const val KEY_BITRATE = "stream_bitrate" // 0 = original, else kbps
        private const val KEY_SCROBBLE = "scrobble_enabled"
        private const val KEY_SCREEN_LOCK = "prevent_screen_lock" // never | playing | always
        private const val KEY_GAPLESS = "gapless_enabled"
        private const val KEY_ARTWORK_HIGH = "artwork_high_quality"
        private const val KEY_CROSSFADE = "crossfade_sec" // 0 = off
        private const val KEY_SLEEP_FADE = "sleep_fade_min"
        private const val KEY_SLEEP_EOT = "sleep_end_of_track"
        private const val KEY_AUTO_DOWNLOAD = "auto_download_played"
        private const val KEY_MIX_ENABLED = "offline_mix_enabled"
        private const val KEY_MIX_SIZE = "offline_mix_size" // -1 = unlimited
        private const val KEY_MIX_WIFI = "offline_mix_wifi_only"
        private const val KEY_THEME = "app_theme" // dark | light
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_ACCENT = "accent_name"
        private const val KEY_PLAYER_LAYOUT = "player_layout" // classic | immersive
        private const val KEY_REDUCE_MOTION = "reduce_motion"
        private const val KEY_REPLAYGAIN_MODE = "replaygain_mode"
        private const val KEY_JANK_STATS = "jank_stats"
        private const val KEY_JANK_FRAMES = "jank_frames"
        private const val KEY_JANK_JANK = "jank_jank"
        private const val KEY_JANK_WORST = "jank_worst_ms"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_ACTIVE_ACCOUNT = "active_account_id"
        private const val KEY_EQ_ENABLED = "eq_enabled"
        private const val KEY_EQ_PRESET = "eq_preset" // -1 = custom bands
        private const val KEY_EQ_BANDS = "eq_bands" // csv millibels, e.g. "0,0,0,0,0"
        private const val KEY_EQ_PREAMP = "eq_preamp" // millibels, -1200..1200
        private const val KEY_VOLUME_BOOST = "volume_boost" // millibels, 0..1000
        private const val KEY_SKIP_SILENCE = "skip_silence"
        private const val KEY_COMPRESSOR = "compressor" // 0 off, 1 gentle, 2 firm
        private const val KEY_HEADPHONE_PROFILE = "headphone_profile" // profile name or ""
        private const val KEY_HEADPHONE_PREV_BANDS = "headphone_prev_bands" // csv millibels
        private const val KEY_CAST_VOLUME_PREFIX = "cast_volume_" // + deviceId, 0..100
        private const val KEY_AUTO_CAP_GB = "auto_download_cap_gb"
        private const val KEY_AUTO_WIFI = "auto_download_wifi_only"
        private const val KEY_UPDATE_AUTO = "update_auto_check"
        private const val KEY_UPDATE_LAST = "update_last_check_ms"
        private const val KEY_RECENT_SEARCHES = "recent_searches"
        private const val KEY_DEFAULTS_144 = "defaults_144_migrated"
        private const val KEY_DOWNLOAD_BITRATE = "download_bitrate" // 0 original
        private const val KEY_KEEP_SIMILAR = "keep_playing_similar"
        private const val KEY_PRECACHE = "precache_next"
        private const val KEY_KEEP_FAVORITES = "keep_favorites_downloaded"
        private const val KEY_ALBUM_SORT = "album_sort"
        private const val KEY_HOME_ORDER = "home_rails_order"
        private const val KEY_HOME_HIDDEN = "home_rails_hidden"
        private const val KEY_PINNED_ALBUMS = "pinned_albums"
        private const val KEY_PINNED_PLAYLISTS = "pinned_playlists"
        private const val KEY_AUTOPLAY_MODE = "autoplay_mode" // similar|artist|library|silence
        private const val KEY_PRECACHE_COUNT = "precache_count" // 2|5|15
        private const val KEY_ARTIST_SORT = "artist_sort" // az|za
        private const val KEY_PLAYLIST_SORT = "playlist_sort" // name|updated
        private const val KEY_ALBUM_GRID = "album_grid_cols" // 2|3
        private const val KEY_COVER_HINT = "cover_hint_seen"
        private const val KEY_SONG_SORT = "song_sort" // title|artist|album|recent|played|duration
        private const val KEY_LONG_POS = "long_track_positions" // id=ms lines

        /** Offline mix size sentinel meaning "no cap": all mix candidates. */
        const val MIX_UNLIMITED = -1
        val ALBUM_SORTS = listOf(
            "alphabeticalByName", "alphabeticalByArtist", "recent",
            "newest", "frequent", "random", "starred"
        )
        private val SONG_SORTS = setOf("title", "artist", "album", "recent", "played", "duration")
    }

    /**
     * 1.4.4 defaults flip (useful features on by default +
     * played-song auto-download on any network).
     * Setters are only called from explicit toggles, so a key ABSENT from
     * prefs means the user never chose — apply the new default to those
     * keys only. A present key (deliberate on OR off) is respected.
     * One-time, guarded by KEY_DEFAULTS_144.
     */
    private fun migrateDefaults144(p: SharedPreferences) {
        try {
            if (p.getBoolean(KEY_DEFAULTS_144, false)) return
            val e = p.edit()
            if (!p.contains(KEY_MIX_ENABLED)) e.putBoolean(KEY_MIX_ENABLED, true)
            if (!p.contains(KEY_UPDATE_AUTO)) e.putBoolean(KEY_UPDATE_AUTO, true)
            if (!p.contains(KEY_SLEEP_EOT)) e.putBoolean(KEY_SLEEP_EOT, true)
            if (!p.contains(KEY_AUTO_WIFI)) e.putBoolean(KEY_AUTO_WIFI, false)
            e.putBoolean(KEY_DEFAULTS_144, true).apply()
        } catch (_: Exception) {}
    }

    // --- App preferences (not credentials) ---

    fun getStreamBitrate(): Int = try {
        prefs.getInt(KEY_BITRATE, 0)
    } catch (_: Exception) { 0 }

    fun setStreamBitrate(kbps: Int) {
        try {
            prefs.edit().putInt(KEY_BITRATE, kbps).apply()
        } catch (_: Exception) {}
    }

    fun isScrobbleEnabled(): Boolean = try {
        prefs.getBoolean(KEY_SCROBBLE, true)
    } catch (_: Exception) { true }

    fun setScrobbleEnabled(enabled: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_SCROBBLE, enabled).apply()
        } catch (_: Exception) {}
    }

    // --- Amperfy-style settings ---

    /** never | playing | always */
    fun getPreventScreenLock(): String = try {
        prefs.getString(KEY_SCREEN_LOCK, "never") ?: "never"
    } catch (_: Exception) { "never" }

    fun setPreventScreenLock(value: String) {
        try {
            prefs.edit().putString(KEY_SCREEN_LOCK, value).apply()
        } catch (_: Exception) {}
    }

    fun isGaplessEnabled(): Boolean = try {
        prefs.getBoolean(KEY_GAPLESS, true)
    } catch (_: Exception) { true }

    fun setGaplessEnabled(enabled: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_GAPLESS, enabled).apply()
        } catch (_: Exception) {}
    }

    fun isArtworkHighQuality(): Boolean = try {
        prefs.getBoolean(KEY_ARTWORK_HIGH, true)
    } catch (_: Exception) { true }

    fun setArtworkHighQuality(enabled: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_ARTWORK_HIGH, enabled).apply()
        } catch (_: Exception) {}
    }

    // --- Crossfade ---

    /** Overlap between tracks in seconds; 0 = off. */
    fun getCrossfadeSec(): Int = try {
        prefs.getInt(KEY_CROSSFADE, 2)
    } catch (_: Exception) { 0 }

    fun setCrossfadeSec(sec: Int) {
        try {
            prefs.edit().putInt(KEY_CROSSFADE, sec.coerceIn(0, 12)).apply()
        } catch (_: Exception) {}
    }

    // --- Smart sleep fade ---

    /** Minutes over which the volume fades out before the timer ends. */
    fun getSleepFadeMin(): Int = try {
        prefs.getInt(KEY_SLEEP_FADE, 5)
    } catch (_: Exception) { 5 }

    fun setSleepFadeMin(min: Int) {
        try {
            prefs.edit().putInt(KEY_SLEEP_FADE, min.coerceIn(1, 15)).apply()
        } catch (_: Exception) {}
    }

    fun isSleepEndOfTrack(): Boolean = try {
        prefs.getBoolean(KEY_SLEEP_EOT, true)
    } catch (_: Exception) { true }

    fun setSleepEndOfTrack(enabled: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_SLEEP_EOT, enabled).apply()
        } catch (_: Exception) {}
    }

    // --- Smart Offline Mix ---

    /** Auto-download songs as they are played (default on). */
    fun isAutoDownloadPlayedEnabled(): Boolean = try {
        prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)
    } catch (_: Exception) { true }

    fun setAutoDownloadPlayedEnabled(enabled: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD, enabled).apply()
        } catch (_: Exception) {}
    }

    fun isOfflineMixEnabled(): Boolean = try {
        prefs.getBoolean(KEY_MIX_ENABLED, true)
    } catch (_: Exception) { true }

    fun setOfflineMixEnabled(enabled: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_MIX_ENABLED, enabled).apply()
        } catch (_: Exception) {}
    }

    fun getOfflineMixSize(): Int = try {
        val v = prefs.getInt(KEY_MIX_SIZE, 25)
        if (v == MIX_UNLIMITED) MIX_UNLIMITED
        else when (v) { 25, 50, 100 -> v; else -> 25 }
    } catch (_: Exception) { 25 }

    /**
     * Size of the Smart Offline Mix: 25/50/100, or MIX_UNLIMITED (-1).
     * Any legacy/out-of-range value migrates to 25.
     */
    fun setOfflineMixSize(n: Int) {
        try {
            val v = if (n == MIX_UNLIMITED) MIX_UNLIMITED
                else when (n) { 25, 50, 100 -> n; else -> 25 }
            prefs.edit().putInt(KEY_MIX_SIZE, v).apply()
        } catch (_: Exception) {}
    }

    fun isOfflineMixWifiOnly(): Boolean = try {
        prefs.getBoolean(KEY_MIX_WIFI, true)
    } catch (_: Exception) { true }

    fun setOfflineMixWifiOnly(enabled: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_MIX_WIFI, enabled).apply()
        } catch (_: Exception) {}
    }

    // --- Appearance / theme ---

    /** "dark" | "light"; defaults to dark (the original jazzy dark theme). */
    fun getThemeMode(): String = try {
        val v = prefs.getString(KEY_THEME, "dark") ?: "dark"
        if (v == "light") "light" else "dark"
    } catch (_: Exception) { "dark" }

    fun setThemeMode(mode: String) {
        try {
            prefs.edit().putString(KEY_THEME, if (mode == "light") "light" else "dark").apply()
        } catch (_: Exception) {}
    }

    /** Material You dynamic color (Android 12+); defaults to off (brand theme). */
    fun isDynamicColor(): Boolean = try {
        prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
    } catch (_: Exception) { false }

    fun setDynamicColor(v: Boolean) {
        try { prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, v).apply() } catch (_: Exception) {}
    }

    /** Accent colour name (1.5.0); brass default. */
    fun getAccentName(): String = try { prefs.getString(KEY_ACCENT, "Brass") ?: "Brass" } catch (_: Exception) { "Brass" }
    fun setAccentName(name: String) {
        try { prefs.edit().putString(KEY_ACCENT, name).apply() } catch (_: Exception) {}
    }

    /** Now Playing layout: "classic" (art card + text below) or "immersive"
     * (full-width art with the title overlaid on it). */
    fun getPlayerLayout(): String = try {
        val v = prefs.getString(KEY_PLAYER_LAYOUT, "classic") ?: "classic"
        if (v == "immersive") "immersive" else "classic"
    } catch (_: Exception) { "classic" }

    fun setPlayerLayout(v: String) {
        try {
            prefs.edit().putString(KEY_PLAYER_LAYOUT, if (v == "immersive") "immersive" else "classic").apply()
        } catch (_: Exception) {}
    }

    /** Reduce motion: calms the splash, the player morph and the
     * visualizer. The system animator setting also counts (see
     * ui/Motion.kt); this pref is the in-app override. */
    fun isReduceMotion(): Boolean = try {
        prefs.getBoolean(KEY_REDUCE_MOTION, false)
    } catch (_: Exception) { false }

    fun setReduceMotion(v: Boolean) {
        try { prefs.edit().putBoolean(KEY_REDUCE_MOTION, v).apply() } catch (_: Exception) {}
    }

    /** ReplayGain mode: off | track | album (Phase F1). */
    fun getReplayGainMode(): String = try {
        val v = prefs.getString(KEY_REPLAYGAIN_MODE, "track") ?: "track"
        if (v == "off" || v == "album") v else "track"
    } catch (_: Exception) { "track" }

    fun setReplayGainMode(v: String) {
        try {
            prefs.edit().putString(
                KEY_REPLAYGAIN_MODE,
                if (v == "off" || v == "album") v else "track"
            ).apply()
        } catch (_: Exception) {}
    }

    /** JankStats frame tracking (Phase C3), off by default. */
    fun isJankStatsEnabled(): Boolean = try {
        prefs.getBoolean(KEY_JANK_STATS, false)
    } catch (_: Exception) { false }

    fun setJankStatsEnabled(v: Boolean) {
        try { prefs.edit().putBoolean(KEY_JANK_STATS, v).apply() } catch (_: Exception) {}
    }

    fun saveJankSummary(frames: Long, jank: Long, worstMs: Long) {
        try {
            prefs.edit()
                .putLong(KEY_JANK_FRAMES, frames)
                .putLong(KEY_JANK_JANK, jank)
                .putLong(KEY_JANK_WORST, worstMs)
                .apply()
        } catch (_: Exception) {}
    }

    /** "12,340 frames · 2.1% jank · worst 84 ms" or null if never measured. */
    fun jankSummaryText(): String? = try {
        val f = prefs.getLong(KEY_JANK_FRAMES, 0)
        if (f <= 0) null
        else {
            val j = prefs.getLong(KEY_JANK_JANK, 0)
            val w = prefs.getLong(KEY_JANK_WORST, 0)
            val pct = (j * 1000 / f) / 10.0
            "$f frames · $pct% jank · worst $w ms (last session)"
        }
    } catch (_: Exception) { null }

    // --- Equalizer (built-in 5-band) ---

    fun isEqEnabled(): Boolean = try {
        prefs.getBoolean(KEY_EQ_ENABLED, false)
    } catch (_: Exception) { false }

    fun setEqEnabled(enabled: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_EQ_ENABLED, enabled).apply()
        } catch (_: Exception) {}
    }

    /** Preset index into EqualizerEngine.presets, or -1 for a custom curve. */
    fun getEqPreset(): Int = try {
        prefs.getInt(KEY_EQ_PRESET, -1)
    } catch (_: Exception) { -1 }

    /**
     * Band gains in millibels, size = EqualizerEngine.BAND_COUNT.
     * Falls back to the named preset's curve when bands were never customized.
     */
    fun getEqBands(): List<Int> {
        val count = EqualizerEngine.BAND_COUNT
        val max = EqualizerEngine.MAX_DB_MB
        return try {
            val raw = prefs.getString(KEY_EQ_BANDS, null)
            val parsed = raw?.split(",")?.map { it.trim().toIntOrNull() }
            if (parsed != null && parsed.size == count && parsed.all { it != null }) {
                parsed.filterNotNull().map { it.coerceIn(-max, max) }
            } else {
                val preset = getEqPreset()
                EqualizerEngine.presets.getOrNull(preset)?.bands ?: List(count) { 0 }
            }
        } catch (_: Exception) {
            List(count) { 0 }
        }
    }

    /** Save custom bands in millibels; clears the preset selection. */
    fun setEqBands(bands: List<Int>) {
        try {
            val count = EqualizerEngine.BAND_COUNT
            val max = EqualizerEngine.MAX_DB_MB
            val safe = List(count) { i ->
                bands.getOrElse(i) { 0 }.coerceIn(-max, max)
            }
            prefs.edit()
                .putString(KEY_EQ_BANDS, safe.joinToString(","))
                .putInt(KEY_EQ_PRESET, -1)
                .apply()
        } catch (_: Exception) {}
    }

    /** Apply a preset: updates both the preset index and the saved bands. */
    fun setEqPreset(index: Int) {
        try {
            val bands = EqualizerEngine.presets.getOrNull(index)?.bands
                ?: List(EqualizerEngine.BAND_COUNT) { 0 }
            prefs.edit()
                .putString(KEY_EQ_BANDS, bands.joinToString(","))
                .putInt(KEY_EQ_PRESET, index)
                .apply()
        } catch (_: Exception) {}
    }

    /** Preamp gain in millibels, -1200..+1200 (±12 dB). */
    fun getEqPreamp(): Int = try {
        prefs.getInt(KEY_EQ_PREAMP, 0).coerceIn(-1200, 1200)
    } catch (_: Exception) { 0 }

    fun setEqPreamp(mb: Int) {
        try {
            prefs.edit().putInt(KEY_EQ_PREAMP, mb.coerceIn(-1200, 1200)).apply()
        } catch (_: Exception) {}
    }

    /** Volume boost in millibels, 0..1000 (+10 dB max). */
    fun getVolumeBoost(): Int = try {
        prefs.getInt(KEY_VOLUME_BOOST, 0).coerceIn(0, 1000)
    } catch (_: Exception) { 0 }

    fun setVolumeBoost(mb: Int) {
        try {
            prefs.edit().putInt(KEY_VOLUME_BOOST, mb.coerceIn(0, 1000)).apply()
        } catch (_: Exception) {}
    }

    fun isSkipSilence(): Boolean = try {
        prefs.getBoolean(KEY_SKIP_SILENCE, false)
    } catch (_: Exception) { false }

    fun setSkipSilence(on: Boolean) {
        try {
            prefs.edit().putBoolean(KEY_SKIP_SILENCE, on).apply()
        } catch (_: Exception) {}
    }

    /** Compressor preset: 0 off, 1 gentle, 2 firm. */
    fun getCompressor(): Int = try {
        prefs.getInt(KEY_COMPRESSOR, 0).coerceIn(0, 2)
    } catch (_: Exception) { 0 }

    fun setCompressor(preset: Int) {
        try {
            prefs.edit().putInt(KEY_COMPRESSOR, preset.coerceIn(0, 2)).apply()
        } catch (_: Exception) {}
    }

    /** Selected AutoEQ headphone profile name, or "" for none. */
    fun getHeadphoneProfile(): String = try {
        prefs.getString(KEY_HEADPHONE_PROFILE, "") ?: ""
    } catch (_: Exception) { "" }

    fun setHeadphoneProfile(name: String) {
        try {
            prefs.edit().putString(KEY_HEADPHONE_PROFILE, name).apply()
        } catch (_: Exception) {}
    }

    /**
     * The user's own EQ bands stashed when a headphone profile was applied,
     * so picking "None" can restore them. Null when nothing is stashed.
     */
    fun getHeadphonePrevBands(): List<Int>? = try {
        val count = EqualizerEngine.BAND_COUNT
        val raw = prefs.getString(KEY_HEADPHONE_PREV_BANDS, null) ?: return null
        val parsed = raw.split(",").map { it.trim().toIntOrNull() }
        if (parsed.size == count && parsed.all { it != null }) parsed.filterNotNull() else null
    } catch (_: Exception) { null }

    fun setHeadphonePrevBands(bands: List<Int>?) {
        try {
            val e = prefs.edit()
            if (bands == null) e.remove(KEY_HEADPHONE_PREV_BANDS)
            else e.putString(KEY_HEADPHONE_PREV_BANDS, bands.joinToString(","))
            e.apply()
        } catch (_: Exception) {}
    }

    // --- Cast volume (per speaker) ---

    /**
     * Last cast volume (0..100) the user set for [deviceId], or null
     * when never set. Stored under `cast_volume_<deviceId>`.
     */
    fun getCastVolume(deviceId: String): Int? = try {
        val v = prefs.getInt(KEY_CAST_VOLUME_PREFIX + deviceId, -1)
        if (v in 0..100) v else null
    } catch (_: Exception) { null }

    fun setCastVolume(deviceId: String, percent: Int) {
        try {
            prefs.edit()
                .putInt(KEY_CAST_VOLUME_PREFIX + deviceId, percent.coerceIn(0, 100))
                .apply()
        } catch (_: Exception) {}
    }

    // --- 1.4.3: auto-download cap / wifi, updates, recent searches ---
    /** GB cap for auto-downloads only; -1 unlimited. Default 5 GB. */
    fun getAutoDownloadCapGb(): Int = try {
        val v = prefs.getInt(KEY_AUTO_CAP_GB, 5); if (v in listOf(1,2,5,10,20,-1)) v else 5
    } catch (_: Exception) { 5 }
    fun setAutoDownloadCapGb(gb: Int) { try { prefs.edit().putInt(KEY_AUTO_CAP_GB, if (gb in listOf(1,2,5,10,20,-1)) gb else 5).apply() } catch (_: Exception) {} }
    fun autoDownloadCapBytes(): Long { val gb = getAutoDownloadCapGb(); return if (gb < 0) -1L else gb * 1024L * 1024L * 1024L }
    fun isAutoDownloadWifiOnly(): Boolean = try { prefs.getBoolean(KEY_AUTO_WIFI, false) } catch (_: Exception) { false }
    fun setAutoDownloadWifiOnly(v: Boolean) { try { prefs.edit().putBoolean(KEY_AUTO_WIFI, v).apply() } catch (_: Exception) {} }
    fun isUpdateAutoCheck(): Boolean = try { prefs.getBoolean(KEY_UPDATE_AUTO, true) } catch (_: Exception) { true }
    fun setUpdateAutoCheck(v: Boolean) { try { prefs.edit().putBoolean(KEY_UPDATE_AUTO, v).apply() } catch (_: Exception) {} }
    fun getLastUpdateCheckMs(): Long = try { prefs.getLong(KEY_UPDATE_LAST, 0L) } catch (_: Exception) { 0L }
    fun setLastUpdateCheckMs(ms: Long) { try { prefs.edit().putLong(KEY_UPDATE_LAST, ms).apply() } catch (_: Exception) {} }
    fun getRecentSearches(): List<String> = try {
        (prefs.getString(KEY_RECENT_SEARCHES, "") ?: "").split("\n").map { it.trim() }.filter { it.isNotEmpty() }.take(10)
    } catch (_: Exception) { emptyList() }
    fun addRecentSearch(q: String) {
        val clean = q.trim().take(80); if (clean.isEmpty()) return
        val next = (listOf(clean) + getRecentSearches().filterNot { it.equals(clean, true) }).take(10)
        try { prefs.edit().putString(KEY_RECENT_SEARCHES, next.joinToString("\n")).apply() } catch (_: Exception) {}
    }
    fun clearRecentSearches() { try { prefs.edit().remove(KEY_RECENT_SEARCHES).apply() } catch (_: Exception) {} }

    // --- Swipe actions ---

    fun getSwipeAction(key: String): String {
        val def = SwipeActions.defaultFor(key)
        return try {
            val v = prefs.getString(key, def) ?: def
            if (SwipeActions.allowedFor(key).contains(v)) v else def
        } catch (_: Exception) { def }
    }

    private val _swipeActions = MutableStateFlow<Map<String,String>>(emptyMap())
    val swipeActionsFlow: kotlinx.coroutines.flow.StateFlow<Map<String,String>> = _swipeActions
    fun swipeActionsSnapshot(): Map<String,String> {
        if (_swipeActions.value.isEmpty()) {
            _swipeActions.value = listOf(SwipeActions.KEY_SONG_LEFT, SwipeActions.KEY_SONG_RIGHT,
                SwipeActions.KEY_MINI_LEFT, SwipeActions.KEY_MINI_RIGHT,
                SwipeActions.KEY_MINI_UP, SwipeActions.KEY_MINI_DOWN)
                .associateWith { getSwipeAction(it) }
        }
        return _swipeActions.value
    }
    fun setSwipeAction(key: String, action: String) {
        if (!SwipeActions.allowedFor(key).contains(action)) return
        try { prefs.edit().putString(key, action).apply() } catch (_: Exception) {}
        _swipeActions.value = swipeActionsSnapshot() + (key to action)
    }
    // --- 1.4.5: download quality / radio / pins / home / backup ---
    /** Download quality kbps; 0 = original (existing behaviour, default). */
    fun getDownloadBitrate(): Int = try {
        val v = prefs.getInt(KEY_DOWNLOAD_BITRATE, 0)
        if (v in listOf(0, 320, 192, 128)) v else 0
    } catch (_: Exception) { 0 }
    fun setDownloadBitrate(kbps: Int) {
        try { prefs.edit().putInt(KEY_DOWNLOAD_BITRATE, if (kbps in listOf(0,320,192,128)) kbps else 0).apply() } catch (_: Exception) {}
    }
    /** Keep playing similar songs when the queue ends. Default ON. */
    /** Autoplay at queue end: similar (default) | artist | library | silence. */
    fun getAutoplayMode(): String = try {
        val v = prefs.getString(KEY_AUTOPLAY_MODE, null)
        when {
            v in listOf("similar", "artist", "library", "silence") -> v!!
            // Migrate the earlier boolean toggle if present.
            prefs.contains(KEY_KEEP_SIMILAR) && !prefs.getBoolean(KEY_KEEP_SIMILAR, true) -> "silence"
            else -> "similar"
        }
    } catch (_: Exception) { "similar" }
    fun setAutoplayMode(v: String) {
        try {
            prefs.edit().putString(KEY_AUTOPLAY_MODE,
                if (v in listOf("similar", "artist", "library", "silence")) v else "similar")
                .putBoolean(KEY_KEEP_SIMILAR, v != "silence").apply()
        } catch (_: Exception) {}
    }
    fun isKeepPlayingSimilar(): Boolean = getAutoplayMode() != "silence"
    fun setKeepPlayingSimilar(v: Boolean) { setAutoplayMode(if (v) "similar" else "silence") }

    fun getPrecacheCount(): Int = try {
        val v = prefs.getInt(KEY_PRECACHE_COUNT, 5); if (v in listOf(2, 5, 15)) v else 5
    } catch (_: Exception) { 5 }
    fun setPrecacheCount(n: Int) { try { prefs.edit().putInt(KEY_PRECACHE_COUNT, if (n in listOf(2,5,15)) n else 5).apply() } catch (_: Exception) {} }

    fun getArtistSort(): String = try { if (prefs.getString(KEY_ARTIST_SORT, "az") == "za") "za" else "az" } catch (_: Exception) { "az" }
    fun setArtistSort(v: String) { try { prefs.edit().putString(KEY_ARTIST_SORT, if (v == "za") "za" else "az").apply() } catch (_: Exception) {} }
    fun getPlaylistSort(): String = try { if (prefs.getString(KEY_PLAYLIST_SORT, "name") == "updated") "updated" else "name" } catch (_: Exception) { "name" }
    fun setPlaylistSort(v: String) { try { prefs.edit().putString(KEY_PLAYLIST_SORT, if (v == "updated") "updated" else "name").apply() } catch (_: Exception) {} }
    fun getSongSort(): String = try {
        val v = prefs.getString(KEY_SONG_SORT, "title") ?: "title"
        if (v in SONG_SORTS) v else "title"
    } catch (_: Exception) { "title" }
    fun setSongSort(v: String) {
        try { prefs.edit().putString(KEY_SONG_SORT, if (v in SONG_SORTS) v else "title").apply() } catch (_: Exception) {}
    }
    fun getAlbumGridCols(): Int = try { if (prefs.getInt(KEY_ALBUM_GRID, 2) == 3) 3 else 2 } catch (_: Exception) { 2 }
    fun setAlbumGridCols(n: Int) { try { prefs.edit().putInt(KEY_ALBUM_GRID, if (n == 3) 3 else 2).apply() } catch (_: Exception) {} }

    fun isCoverHintSeen(): Boolean = try { prefs.getBoolean(KEY_COVER_HINT, false) } catch (_: Exception) { true }
    fun setCoverHintSeen() { try { prefs.edit().putBoolean(KEY_COVER_HINT, true).apply() } catch (_: Exception) {} }

    /** Long-track (katha/mix) resume positions, capped map. */
    fun getLongTrackPosition(id: String): Long = try {
        (prefs.getString(KEY_LONG_POS, "") ?: "").lineSequence()
            .firstOrNull { it.substringBefore('=') == id }
            ?.substringAfter('=', "")?.toLongOrNull() ?: 0L
    } catch (_: Exception) { 0L }
    fun setLongTrackPosition(id: String, ms: Long) {
        try {
            val map = LinkedHashMap<String, Long>()
            (prefs.getString(KEY_LONG_POS, "") ?: "").lineSequence().forEach { line ->
                val k = line.substringBefore('='); val v = line.substringAfter('=', "").toLongOrNull()
                if (k.isNotBlank() && v != null) map[k] = v
            }
            if (ms <= 0) map.remove(id) else { map.remove(id); map[id] = ms }
            while (map.size > 200) map.remove(map.keys.first())
            prefs.edit().putString(KEY_LONG_POS,
                map.entries.joinToString("\n") { "${it.key}=${it.value}" }).apply()
        } catch (_: Exception) {}
    }

    /** Pins belong to one server library; clear on account switch/logout. */
    fun clearPins() {
        try { prefs.edit().remove(KEY_PINNED_ALBUMS).remove(KEY_PINNED_PLAYLISTS).apply() } catch (_: Exception) {}
    }

    /** Per-section restore defaults (Poweramp pattern, plain). */
    fun resetSection(section: String) {
        try {
            val e = prefs.edit()
            when (section) {
                "appearance" -> listOf(KEY_THEME, KEY_DYNAMIC_COLOR, KEY_PLAYER_LAYOUT,
                    KEY_REDUCE_MOTION, KEY_HOME_ORDER, KEY_HOME_HIDDEN, KEY_ARTWORK_HIGH)
                    .forEach { e.remove(it) }
                "playback" -> listOf(KEY_BITRATE, KEY_GAPLESS, KEY_CROSSFADE, KEY_SLEEP_FADE,
                    KEY_SLEEP_EOT, KEY_SCROBBLE, KEY_SCREEN_LOCK, KEY_AUTOPLAY_MODE,
                    KEY_KEEP_SIMILAR).forEach { e.remove(it) }
                "sound" -> listOf(KEY_EQ_ENABLED, KEY_EQ_PRESET, KEY_EQ_BANDS, KEY_EQ_PREAMP,
                    KEY_VOLUME_BOOST, KEY_SKIP_SILENCE, KEY_COMPRESSOR, KEY_REPLAYGAIN_MODE,
                    KEY_HEADPHONE_PROFILE, KEY_HEADPHONE_PREV_BANDS).forEach { e.remove(it) }
                "offline" -> listOf(KEY_AUTO_DOWNLOAD, KEY_MIX_ENABLED, KEY_MIX_SIZE,
                    KEY_MIX_WIFI, KEY_AUTO_CAP_GB, KEY_AUTO_WIFI, KEY_DOWNLOAD_BITRATE,
                    KEY_PRECACHE, KEY_PRECACHE_COUNT, KEY_KEEP_FAVORITES).forEach { e.remove(it) }
                "gestures" -> {
                    listOf(SwipeActions.KEY_SONG_LEFT, SwipeActions.KEY_SONG_RIGHT,
                        SwipeActions.KEY_MINI_LEFT, SwipeActions.KEY_MINI_RIGHT,
                        SwipeActions.KEY_MINI_UP, SwipeActions.KEY_MINI_DOWN)
                        .forEach { e.remove(it) }
                    _swipeActions.value = emptyMap()
                }
            }
            e.apply()
        } catch (_: Exception) {}
    }
    /** Pre-download the next queue tracks (Wi-Fi/unmetered, inside auto cap). Default ON. */
    fun isPrecacheNext(): Boolean = try { prefs.getBoolean(KEY_PRECACHE, true) } catch (_: Exception) { true }
    fun setPrecacheNext(v: Boolean) { try { prefs.edit().putBoolean(KEY_PRECACHE, v).apply() } catch (_: Exception) {} }
    /** Keep every loved song downloaded (Wi-Fi sync, inside auto cap). Default ON. */
    fun isKeepFavoritesDownloaded(): Boolean = try { prefs.getBoolean(KEY_KEEP_FAVORITES, true) } catch (_: Exception) { true }
    fun setKeepFavoritesDownloaded(v: Boolean) { try { prefs.edit().putBoolean(KEY_KEEP_FAVORITES, v).apply() } catch (_: Exception) {} }

    fun getAlbumSort(): String = try {
        val v = prefs.getString(KEY_ALBUM_SORT, "alphabeticalByName") ?: "alphabeticalByName"
        if (v in ALBUM_SORTS) v else "alphabeticalByName"
    } catch (_: Exception) { "alphabeticalByName" }
    fun setAlbumSort(v: String) {
        try { prefs.edit().putString(KEY_ALBUM_SORT, if (v in ALBUM_SORTS) v else "alphabeticalByName").apply() } catch (_: Exception) {}
    }

    fun getHomeRailsOrder(): List<String> = try {
        HomeRails.normalize((prefs.getString(KEY_HOME_ORDER, "") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() })
    } catch (_: Exception) { HomeRails.ALL }
    fun setHomeRailsOrder(order: List<String>) {
        try { prefs.edit().putString(KEY_HOME_ORDER, HomeRails.normalize(order).joinToString(",")).apply() } catch (_: Exception) {}
    }
    fun getHomeRailsHidden(): Set<String> = try {
        (prefs.getString(KEY_HOME_HIDDEN, "") ?: "").split(",").map { it.trim() }
            .filter { it in HomeRails.ALL }.toSet()
    } catch (_: Exception) { emptySet() }
    fun setHomeRailHidden(id: String, hidden: Boolean) {
        if (id !in HomeRails.ALL) return
        val next = if (hidden) getHomeRailsHidden() + id else getHomeRailsHidden() - id
        try { prefs.edit().putString(KEY_HOME_HIDDEN, next.joinToString(",")).apply() } catch (_: Exception) {}
    }

    private fun idSet(key: String): Set<String> = try {
        (prefs.getString(key, "") ?: "").split("\n").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    } catch (_: Exception) { emptySet() }
    private fun putIdSet(key: String, ids: Set<String>) {
        try { prefs.edit().putString(key, ids.take(1000).joinToString("\n")).apply() } catch (_: Exception) {}
    }
    fun pinnedAlbumIds(): Set<String> = idSet(KEY_PINNED_ALBUMS)
    fun isAlbumPinned(id: String): Boolean = id in pinnedAlbumIds()
    fun setAlbumPinned(id: String, pinned: Boolean) {
        if (id.isBlank()) return
        putIdSet(KEY_PINNED_ALBUMS, if (pinned) pinnedAlbumIds() + id else pinnedAlbumIds() - id)
    }
    fun pinnedPlaylistIds(): Set<String> = idSet(KEY_PINNED_PLAYLISTS)
    fun isPlaylistPinned(id: String): Boolean = id in pinnedPlaylistIds()
    fun setPlaylistPinned(id: String, pinned: Boolean) {
        if (id.isBlank()) return
        putIdSet(KEY_PINNED_PLAYLISTS, if (pinned) pinnedPlaylistIds() + id else pinnedPlaylistIds() - id)
    }

    /** Settings backup JSON. Whitelist codec: passwords/accounts never export. */
    fun exportSettingsJson(): String = try {
        SettingsBackup.encode(prefs.all, System.currentTimeMillis())
    } catch (_: Exception) { SettingsBackup.encode(emptyMap(), System.currentTimeMillis()) }

    /** Import a backup; returns applied count, or -1 for a bad file. */
    fun importSettingsJson(text: String): Int {
        val values = SettingsBackup.decode(text) ?: return -1
        return try {
            val e = prefs.edit()
            var n = 0
            for ((k, v) in values) {
                when (v) {
                    is Boolean -> e.putBoolean(k, v)
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                    is String -> e.putString(k, v)
                    else -> continue
                }
                n++
            }
            if (!e.commit()) return -1
            _swipeActions.value = emptyMap()
            n
        } catch (_: Exception) { -1 }
    }

}
