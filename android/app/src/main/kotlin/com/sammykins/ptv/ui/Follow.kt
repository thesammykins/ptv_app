package com.sammykins.ptv.ui

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.withTimeoutOrNull

/** How long a button takes to come in, or something in a list to open. */
private const val SETTLES = 1000L

/** Keeps the bottom of an item in view while it opens, or while a button comes in below the list. */
suspend fun LazyListState.follow(item: Int) {
    withTimeoutOrNull(SETTLES) {
        // Every layout counts, because two rows of the same height ask for the same move.
        snapshotFlow { layoutInfo }.collect {
            val hidden = it.hidden(item)
            if (hidden > 0) scrollBy(hidden.toFloat())
        }
    }
}

/** How much of an item is below the bottom of the list, as far as its top can move up. One that is all below it comes in row by row. */
private fun LazyListLayoutInfo.hidden(item: Int): Int {
    val end = viewportEndOffset - afterContentPadding
    val it = visibleItemsInfo.find { it.index == item }
    if (it != null) return minOf(it.offset + it.size - end, it.offset)
    val last = visibleItemsInfo.lastOrNull() ?: return 0
    return if (last.index < item) last.offset + last.size - end + 1 else 0
}
