package com.opends.chat.feature.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollFollowPolicyTest {

    @Test
    fun nearBottomUsesThreshold() {
        assertTrue(ScrollFollowPolicy.nearBottom(distancePx = 0f, thresholdPx = 72f))
        assertTrue(ScrollFollowPolicy.nearBottom(distancePx = 72f, thresholdPx = 72f))
        assertFalse(ScrollFollowPolicy.nearBottom(distancePx = 72.5f, thresholdPx = 72f))
    }

    @Test
    fun softSpringSnapsWhenDisabledOrSettled() {
        val empty = ScrollFollowPolicy.softSpringStep(0f, 50f, 1f / 60f, smooth = true)
        assertTrue(empty.settled)
        assertEquals(0f, empty.stepPx, 0.001f)

        val unsmooth = ScrollFollowPolicy.softSpringStep(420f, 20f, 1f / 60f, smooth = false)
        assertTrue(unsmooth.settled)
        assertEquals(420f, unsmooth.stepPx, 0.001f)
    }

    @Test
    fun softSpringGlidesWithoutOvershoot() {
        val dt = 1f / 60f
        var remaining = 1200f
        var velocity = 0f
        val first = ScrollFollowPolicy.softSpringStep(remaining, velocity, dt, smooth = true)
        assertFalse(first.settled)
        assertTrue(first.stepPx > 0f && first.stepPx < remaining)
        remaining -= first.stepPx
        velocity = first.nextVelocityPxPerSec
        var frames = 1
        while (frames < 240 && remaining > 0f) {
            val step = ScrollFollowPolicy.softSpringStep(remaining, velocity, dt, smooth = true)
            assertTrue(step.stepPx in 0f..(remaining + 0.001f))
            remaining -= step.stepPx
            velocity = step.nextVelocityPxPerSec
            frames++
            if (step.settled) break
        }
        assertEquals(0f, remaining, 0.01f)
        assertEquals(0f, velocity, 0.01f)
    }

    @Test
    fun smallOverflowSnapsImmediately() {
        val step = ScrollFollowPolicy.softSpringStep(0.4f, 0f, 1f / 60f, smooth = true)
        assertTrue(step.settled)
        assertEquals(0.4f, step.stepPx, 0.001f)
    }
}
