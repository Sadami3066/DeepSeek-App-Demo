package com.opends.chat.render

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.isActive

internal const val STREAM_FADE_DURATION_MS = 320L
internal const val STREAM_FADE_STAGGER_MS = 14f
internal const val STREAM_FADE_STAGGER_MAX_MS = 160f
internal const val STREAM_FADE_ALPHA_LEVELS = 32
internal const val STREAM_FADE_MAX_INSERTIONS = 24

internal class StreamFadeAnimator {
    private class Insertion(
        val length: Int,
        var after: Int,
        val startTimeMs: Long,
        val intervalMs: Float,
    )

    private val insertions = ArrayDeque<Insertion>()
    private var previous = ""

    fun sync(text: String, live: Boolean, nowMs: Long) {
        if (!live) {
            insertions.clear()
            previous = text
            return
        }
        if (!text.startsWith(previous)) {
            insertions.clear()
            previous = text
            return
        }
        val added = text.length - previous.length
        if (added <= 0) {
            previous = text
            return
        }
        insertions.forEach { it.after += added }
        insertions.addLast(Insertion(added, 0, nowMs, intervalFor(added)))
        while (insertions.size > STREAM_FADE_MAX_INSERTIONS) insertions.removeFirst()
        previous = text
    }

    fun hasActive(nowMs: Long): Boolean {
        for (index in insertions.indices.reversed()) {
            val insertion = insertions[index]
            val lastStart = insertion.startTimeMs + (insertion.length - 1) * insertion.intervalMs
            if (nowMs < lastStart + STREAM_FADE_DURATION_MS) return true
        }
        return false
    }

    fun finish(): Boolean {
        if (insertions.isEmpty()) return false
        insertions.clear()
        return true
    }

    fun alphaAt(distanceFromEnd: Int, nowMs: Long): Float {
        for (index in insertions.indices.reversed()) {
            val insertion = insertions[index]
            val start = insertion.after + 1
            val end = insertion.after + insertion.length
            if (distanceFromEnd < start || distanceFromEnd > end) continue
            val fromStart = end - distanceFromEnd
            val unitStart = insertion.startTimeMs + (fromStart * insertion.intervalMs).toLong()
            return alphaFor(nowMs - unitStart)
        }
        return 1f
    }

    fun applyTo(annotated: AnnotatedString, baseColor: Color, nowMs: Long): AnnotatedString {
        if (insertions.isEmpty() || annotated.isEmpty()) return annotated
        val length = annotated.length
        var builder: AnnotatedString.Builder? = null
        for (insertion in insertions) {
            val lastStart = insertion.startTimeMs + (insertion.length - 1) * insertion.intervalMs
            if (nowMs >= lastStart + STREAM_FADE_DURATION_MS) continue
            val start = (length - insertion.after - insertion.length).coerceAtLeast(0)
            val end = (length - insertion.after).coerceAtMost(length)
            if (start >= end) continue
            val target = builder ?: AnnotatedString.Builder(annotated).also { builder = it }
            var runStart = -1
            var runAlpha = 1f
            var unitStart = start
            while (unitStart < end) {
                val unitEnd = if (unitStart + 1 < end && annotated[unitStart].isHighSurrogate()) {
                    unitStart + 2
                } else {
                    unitStart + 1
                }
                val unitTime = insertion.startTimeMs + ((unitStart - start) * insertion.intervalMs).toLong()
                val alpha = alphaFor(nowMs - unitTime)
                if (alpha < 1f) {
                    if (runStart < 0) {
                        runStart = unitStart
                        runAlpha = alpha
                    } else if (alpha != runAlpha) {
                        target.addStyle(SpanStyle(color = fadedColor(annotated, runStart, baseColor, runAlpha)), runStart, unitStart)
                        runStart = unitStart
                        runAlpha = alpha
                    }
                } else if (runStart >= 0) {
                    target.addStyle(SpanStyle(color = fadedColor(annotated, runStart, baseColor, runAlpha)), runStart, unitStart)
                    runStart = -1
                }
                unitStart = unitEnd
            }
            if (runStart >= 0) {
                target.addStyle(SpanStyle(color = fadedColor(annotated, runStart, baseColor, runAlpha)), runStart, end)
            }
        }
        return builder?.toAnnotatedString() ?: annotated
    }

    private fun intervalFor(added: Int): Float =
        if (added <= 1) 0f else minOf(STREAM_FADE_STAGGER_MS, STREAM_FADE_STAGGER_MAX_MS / (added - 1))

    private fun alphaFor(elapsedMs: Long): Float = when {
        elapsedMs <= 0L -> 0f
        elapsedMs >= STREAM_FADE_DURATION_MS -> 1f
        else -> quantizedEase(elapsedMs / STREAM_FADE_DURATION_MS.toFloat())
    }

    private fun fadedColor(annotated: AnnotatedString, offset: Int, baseColor: Color, alpha: Float): Color {
        val resolved = resolvedColorAt(annotated, offset, baseColor)
        return resolved.copy(alpha = resolved.alpha * alpha)
    }

    private fun quantizedEase(progress: Float): Float {
        val inverse = 1f - progress.coerceIn(0f, 1f)
        val eased = 1f - inverse * inverse * inverse
        val level = (eased * STREAM_FADE_ALPHA_LEVELS).roundToInt().coerceIn(0, STREAM_FADE_ALPHA_LEVELS)
        return level / STREAM_FADE_ALPHA_LEVELS.toFloat()
    }

    companion object {
        fun resolvedColorAt(base: AnnotatedString, offset: Int, defaultColor: Color): Color {
            var resolved = defaultColor
            val styles = base.spanStyles
            for (styleIndex in styles.indices) {
                val range = styles[styleIndex]
                if (offset in range.start until range.end && range.item.color != Color.Unspecified) {
                    resolved = range.item.color
                }
            }
            return resolved
        }
    }
}

@Stable
class StreamTextFade internal constructor(
    private val animator: StreamFadeAnimator,
    private val frameTick: MutableIntState,
) {
    fun apply(annotated: AnnotatedString, baseColor: Color): AnnotatedString {
        frameTick.intValue
        return animator.applyTo(annotated, baseColor, SystemClock.uptimeMillis())
    }

    fun apply(text: String, baseColor: Color): AnnotatedString =
        apply(AnnotatedString(text), baseColor)
}

@Composable
fun rememberStreamTextFade(text: String, live: Boolean): StreamTextFade? {
    if (!live) return null
    val animator = remember { StreamFadeAnimator() }
    val frameTick = remember { mutableIntStateOf(0) }
    animator.sync(text, live = true, nowMs = SystemClock.uptimeMillis())
    LaunchedEffect(animator) {
        while (isActive) {
            withFrameMillis { }
            if (animator.hasActive(SystemClock.uptimeMillis())) {
                frameTick.intValue += 1
            } else if (animator.finish()) {
                frameTick.intValue += 1
            }
        }
    }
    return remember(animator) { StreamTextFade(animator, frameTick) }
}
