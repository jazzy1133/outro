package com.opus.music.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * One user-visible message (snackbar) posted from anywhere in the UI.
 * [playerOnly] messages are shown by the Now Playing screen's own host —
 * the root host sits behind the player dialog and would be invisible.
 */
data class UiMessage(
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val playerOnly: Boolean = false
)

/**
 * App-level snackbar bus (F5): failures that used to be swallowed
 * (download, star, shuffle) post here; Nav's root host (and the
 * player's host for [UiMessage.playerOnly]) renders them.
 */
object UiEvents {
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    fun show(
        text: String,
        actionLabel: String? = null,
        playerOnly: Boolean = false,
        onAction: (() -> Unit)? = null
    ) {
        _messages.tryEmit(UiMessage(text, actionLabel, onAction, playerOnly))
    }
}
