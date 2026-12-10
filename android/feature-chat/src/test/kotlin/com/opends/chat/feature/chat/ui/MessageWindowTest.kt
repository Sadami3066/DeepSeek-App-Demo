package com.opends.chat.feature.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageWindowTest {

    @Test
    fun defaultShowsLastPage() {
        assertEquals(4, windowShownCount(extraLoaded = 0, total = 4))
        assertEquals(10, windowShownCount(extraLoaded = 0, total = 10))
        assertEquals(10, windowShownCount(extraLoaded = 0, total = 200))
        assertEquals(0, windowShownCount(extraLoaded = 0, total = 0))
    }

    @Test
    fun startIsTailAnchored() {
        assertEquals(0, windowStart(shown = 10, total = 10))
        assertEquals(190, windowStart(shown = 10, total = 200))
        assertEquals(150, windowStart(shown = 50, total = 200))
    }

    @Test
    fun loadEarlierAddsOnePage() {
        assertEquals(20, loadEarlierCount(shown = 10, total = 200))
        assertEquals(200, loadEarlierCount(shown = 195, total = 200))
        assertEquals(12, loadEarlierCount(shown = 10, total = 12))
    }

    @Test
    fun shownCountNeverExceedsTotal() {
        assertEquals(30, windowShownCount(extraLoaded = 50, total = 30))
        assertEquals(10, windowShownCount(extraLoaded = -3, total = 30))
    }

    @Test
    fun pagingReachesFirstMessage() {
        var shown = windowShownCount(extraLoaded = 0, total = 45)
        var guard = 0
        while (shown < 45 && guard < 20) {
            shown = loadEarlierCount(shown, 45)
            guard++
        }
        assertEquals(45, shown)
        assertEquals(0, windowStart(shown, 45))
        assertEquals(4, guard)
    }

    @Test
    fun windowStaysFoldedWhenNotExpanded() {
        assertEquals(10, windowShownCount(extraLoaded = 0, total = 40))
        assertEquals(32, windowStart(10, 42))
        assertEquals(10, windowShownCount(extraLoaded = 0, total = 42))
    }

    @Test
    fun foldRequiresExpandedWindow() {
        assertFalse(shouldFoldWindow(extraLoaded = 0, appendedSinceFold = 50, sentNewMessage = true, followingBottom = true))
    }

    @Test
    fun foldRequiresFollowingBottom() {
        assertFalse(shouldFoldWindow(extraLoaded = 10, appendedSinceFold = 0, sentNewMessage = true, followingBottom = false))
    }

    @Test
    fun sendingNewMessageFoldsImmediately() {
        assertTrue(shouldFoldWindow(extraLoaded = 10, appendedSinceFold = 0, sentNewMessage = true, followingBottom = true))
    }

    @Test
    fun fullCycleFoldsWithoutNewQuestion() {
        assertFalse(shouldFoldWindow(extraLoaded = 10, appendedSinceFold = 9, sentNewMessage = false, followingBottom = true))
        assertTrue(shouldFoldWindow(extraLoaded = 10, appendedSinceFold = 10, sentNewMessage = false, followingBottom = true))
        assertTrue(shouldFoldWindow(extraLoaded = 20, appendedSinceFold = 12, sentNewMessage = false, followingBottom = true))
    }
}
