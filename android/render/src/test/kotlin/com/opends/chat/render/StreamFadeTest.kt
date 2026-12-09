package com.opends.chat.render

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamFadeTest {

    @Test
    fun appendedTextFadesInAndSettles() {
        val animator = StreamFadeAnimator()
        animator.sync("hello", live = true, nowMs = 0)
        assertTrue(animator.hasActive(0))

        animator.sync("hello world!", live = true, nowMs = 100)
        assertTrue(animator.hasActive(100))
        assertEquals(0f, animator.alphaAt(distanceFromEnd = 1, nowMs = 100), 0.001f)

        val mid = animator.alphaAt(distanceFromEnd = 1, nowMs = 300)
        assertTrue(mid > 0f && mid < 1f)

        assertFalse(animator.hasActive(100 + STREAM_FADE_DURATION_MS + STREAM_FADE_STAGGER_MAX_MS.toLong() + 1))
    }

    @Test
    fun staggeredUnitsStartInOrder() {
        val animator = StreamFadeAnimator()
        animator.sync("", live = true, nowMs = 0)
        animator.sync("abcdefgh", live = true, nowMs = 0)
        val now = STREAM_FADE_DURATION_MS / 2
        val oldest = animator.alphaAt(distanceFromEnd = 8, nowMs = now)
        val newest = animator.alphaAt(distanceFromEnd = 1, nowMs = now)
        assertTrue(newest < oldest)
    }

    @Test
    fun bigBurstIsSpreadWithinStaggerBudget() {
        val animator = StreamFadeAnimator()
        animator.sync("", live = true, nowMs = 0)
        val burst = "x".repeat(400)
        animator.sync(burst, live = true, nowMs = 0)
        val sampleAt = STREAM_FADE_DURATION_MS / 2
        val first = animator.alphaAt(distanceFromEnd = 400, nowMs = sampleAt)
        val last = animator.alphaAt(distanceFromEnd = 1, nowMs = sampleAt)
        assertTrue(first > 0f)
        assertTrue(last <= first)
        assertTrue(animator.alphaAt(distanceFromEnd = 1, nowMs = STREAM_FADE_DURATION_MS) > 0f)
    }

    @Test
    fun rewriteClearsRunningBatches() {
        val animator = StreamFadeAnimator()
        animator.sync("say **wor", live = true, nowMs = 0)
        animator.sync("say wor", live = true, nowMs = 10)
        animator.sync("say **wor**", live = true, nowMs = 20)
        animator.sync("say word", live = true, nowMs = 30)
        assertFalse(animator.hasActive(30))
    }

    @Test
    fun activeBatchesStayBounded() {
        val animator = StreamFadeAnimator()
        animator.sync("", live = true, nowMs = 0)
        var text = ""
        for (index in 0 until STREAM_FADE_MAX_INSERTIONS + 20) {
            text += "w$index "
            animator.sync(text, live = true, nowMs = index.toLong())
        }
        val annotated = animator.applyTo(AnnotatedString(text), Color.White, 100)
        assertEquals(text.length, annotated.length)
        val faded = annotated.spanStyles.filter { it.item.color.alpha < 1f }
        assertTrue(faded.isNotEmpty())
        assertTrue(faded.maxOf { it.end } == text.length)
    }

    @Test
    fun completedBatchesStopFading() {
        val animator = StreamFadeAnimator()
        animator.sync("", live = true, nowMs = 0)
        val head = "a".repeat(4_000)
        animator.sync(head, live = true, nowMs = 0)
        animator.sync(head + "bcd", live = true, nowMs = 1_000)
        val annotated = animator.applyTo(AnnotatedString(head + "bcd"), Color.White, 1_400)
        assertTrue(annotated.spanStyles.all { it.end > 4_000 })
        assertTrue(annotated.spanStyles.none { it.item.color.alpha >= 1f })
    }
}
