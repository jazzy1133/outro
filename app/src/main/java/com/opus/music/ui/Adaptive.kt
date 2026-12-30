package com.opus.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Universal adaptive action row (1.4.9 layout round).
 *
 * A plain Row squeezes its children when the screen is narrow or the
 * font scale is large — button labels wrap letter-by-letter into a
 * vertical column (the Playlists "+ New playlist" bug) and chip rows
 * overflow into tall empty pills (the Offline mix-size bug).
 *
 * FlowRow instead measures each child at its natural width and wraps
 * whole items onto the next line, so this row adapts to any width
 * (320/360/393/430dp, foldables, large font) without squeezing text.
 * Pair with maxLines = 1 + softWrap = false on button labels.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdaptiveFlowRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(8.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(4.dp),
    content: @Composable () -> Unit
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = verticalArrangement,
        content = { content() }
    )
}

/**
 * Pure layout math for the adaptive rows, unit-tested at phone widths
 * (320/360/393/430dp) and large font scales. Returns how many lines a
 * set of natural-width items needs inside [availableDp]; an item wider
 * than the row still gets its own line (never squeezed).
 */
object AdaptiveLayoutMath {
    fun linesNeeded(itemWidthsDp: List<Int>, availableDp: Int, spacingDp: Int = 8): Int {
        if (itemWidthsDp.isEmpty() || availableDp <= 0) return 0
        var lines = 1
        var used = 0
        for (w in itemWidthsDp) {
            val need = if (used == 0) w else used + spacingDp + w
            if (need <= availableDp || used == 0) {
                used = need.coerceAtMost(availableDp)
            } else {
                lines++
                used = w.coerceAtMost(availableDp)
            }
        }
        return lines
    }

    /** True when every item fits on one line without squeezing. */
    fun fitsOneLine(itemWidthsDp: List<Int>, availableDp: Int, spacingDp: Int = 8): Boolean =
        linesNeeded(itemWidthsDp, availableDp, spacingDp) <= 1
}
