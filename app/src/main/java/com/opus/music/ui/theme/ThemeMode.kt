package com.opus.music.ui.theme

import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.StateFlow

/**
 * App-wide theme switch. Holds "dark" or "light"; MainActivity seeds it from
 * SharedPreferences at startup, Settings writes to it so the whole app
 * re-composes instantly without a restart.
 */
object ThemeController {
    const val DARK = "dark"
    const val LIGHT = "light"

    private val _mode = MutableStateFlow(DARK)
    val mode: StateFlow<String> = _mode

    private val _dynamicColor = MutableStateFlow(false)
    val dynamicColor: StateFlow<Boolean> = _dynamicColor

    fun init(mode: String) {
        _mode.value = if (mode == LIGHT) LIGHT else DARK
    }

    fun initDynamic(v: Boolean) {
        _dynamicColor.value = v
    }

    fun set(mode: String) {
        _mode.value = if (mode == LIGHT) LIGHT else DARK
    }

    fun setDynamic(v: Boolean) {
        _dynamicColor.value = v
    }

    fun label(mode: String): String = if (mode == LIGHT) "Light" else "Dark"

    // --- Accent colour (1.5.0, iOS parity): brass default, user picks. ---
    val ACCENTS: List<Pair<String, Color>> = listOf(
        "Brass" to Color(0xFFE8B04B),
        "Silver" to Color(0xFFE5E5EA),
        "Amber" to Color(0xFFFF9F0A),
        "Crimson" to Color(0xFFFF453A),
        "Rose" to Color(0xFFFF6482),
        "Emerald" to Color(0xFF30D158),
        "Teal" to Color(0xFF64D2FF),
        "Sapphire" to Color(0xFF0A84FF)
    )
    private val _accentName = MutableStateFlow("Brass")
    val accentName: StateFlow<String> = _accentName
    fun accentColor(name: String): Color =
        ACCENTS.firstOrNull { it.first == name }?.second ?: ACCENTS[0].second
    fun initAccent(name: String) { _accentName.value = if (ACCENTS.any { it.first == name }) name else "Brass" }
    fun setAccent(name: String) { initAccent(name) }
}
