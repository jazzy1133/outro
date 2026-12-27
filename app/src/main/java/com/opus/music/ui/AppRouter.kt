package com.opus.music.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One-shot navigation requests from app shortcuts / external intents. */
object AppRouter {
    const val EXTRA_DESTINATION = "outro_destination"

    private val _pendingTab = MutableStateFlow<String?>(null)
    val pendingTab: StateFlow<String?> = _pendingTab.asStateFlow()

    private val _pendingRoute = MutableStateFlow<String?>(null)
    val pendingRoute: StateFlow<String?> = _pendingRoute.asStateFlow()

    fun request(destination: String?) {
        when (destination) {
            "search" -> _pendingTab.value = Routes.SEARCH
            "downloads", "offline" -> _pendingTab.value = Routes.DOWNLOADS
            "library" -> _pendingTab.value = Routes.LIBRARY
            "home" -> _pendingTab.value = Routes.HOME
            "mixes" -> _pendingRoute.value = Routes.MIXES
            "radio" -> _pendingRoute.value = Routes.RADIO
            "stats" -> _pendingRoute.value = Routes.STATS
        }
    }

    private val _pendingLibrarySection = MutableStateFlow<String?>(null)
    val pendingLibrarySection: StateFlow<String?> =
        _pendingLibrarySection.asStateFlow()

    /** Open Library tab at a section (playlists/favorites/albums/...). */
    fun requestLibrarySection(section: String) {
        _pendingLibrarySection.value = section
        _pendingTab.value = Routes.LIBRARY
    }

    fun consumeLibrarySection(): String? =
        _pendingLibrarySection.value.also { _pendingLibrarySection.value = null }

    fun consumeTab(): String? = _pendingTab.value.also { _pendingTab.value = null }
    fun consumeRoute(): String? = _pendingRoute.value.also { _pendingRoute.value = null }
}
