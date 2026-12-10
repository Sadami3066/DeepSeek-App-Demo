package com.opends.chat.feature.chat.ui

internal const val MessageWindowSize = 10

internal fun windowShownCount(extraLoaded: Int, total: Int, page: Int = MessageWindowSize): Int {
    if (total <= 0) return 0
    val base = if (extraLoaded <= 0) page else page + extraLoaded
    return base.coerceAtMost(total)
}

internal fun windowStart(shown: Int, total: Int): Int = (total - shown).coerceAtLeast(0)

internal fun loadEarlierCount(shown: Int, total: Int, page: Int = MessageWindowSize): Int =
    (shown + page).coerceAtMost(total)

internal fun shouldFoldWindow(
    extraLoaded: Int,
    appendedSinceFold: Int,
    sentNewMessage: Boolean,
    followingBottom: Boolean,
    page: Int = MessageWindowSize,
): Boolean {
    if (extraLoaded <= 0) return false
    if (!followingBottom) return false
    return sentNewMessage || appendedSinceFold >= page
}
