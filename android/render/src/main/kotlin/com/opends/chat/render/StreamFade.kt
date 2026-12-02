package com.opends.chat.render

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import kotlin.math.roundToInt
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal const val STREAM_FADE_DURATION_MS = 320L
internal const val STREAM_FADE_STAGGER_MS = 14f
internal const val STREAM_FADE_STAGGER_MAX_MS = 160f
internal const val STREAM_FADE_ALPHA_LEVELS = 32
internal const val STREAM_FADE_MAX_INSERTIONS = 24
internal const val STREAM_FADE_WINDOW_CHARS = 1024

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
            val elapsed = nowMs - unitStart
            if (elapsed <= 0L) return 0f
            if (elapsed >= STREAM_FADE_DURATION_MS) return 1f
            return quantizedEase(elapsed / STREAM_FADE_DURATION_MS.toFloat())
        }
        return 1f
    }

    fun applyTo(annotated: AnnotatedString, baseColor: Color, nowMs: Long): AnnotatedString {
        if (insertions.isEmpty() || annotated.isEmpty()) return annotated
        var maxDistance = 0
        insertions.forEach { maxDistance = maxOf(maxDistance, it.after + it.length) }
        if (maxDistance <= 0) return annotated
        val length = annotated.length
        val window = minOf(length, maxDistance, STREAM_FADE_WINDOW_CHARS)
        var builder: AnnotatedString.Builder? = null
        var index = length
        while (index > length - window) {
            var unitStart = index - 1
            if (unitStart > 0 && annotated[unitStart].isLowSurrogate() && annotated[unitStart - 1].isHighSurrogate()) {
                unitStart -= 1
            }
            val distance = length - unitStart
            val alpha = alphaAt(distance, nowMs)
            if (alpha < 1f) {
                val resolved = resolvedColorAt(annotated, unitStart, baseColor)
                val target = builder ?: AnnotatedString.Builder(annotated).also { builder = it }
                target.addStyle(
                    SpanStyle(color = resolved.copy(alpha = resolved.alpha * alpha)),
                    unitStart,
                    index,
                )
            }
            index = unitStart
        }
        return builder?.toAnnotatedString() ?: annotated
    }

    private fun intervalFor(added: Int): Float =
        if (added <= 1) 0f else minOf(STREAM_FADE_STAGGER_MS, STREAM_FADE_STAGGER_MAX_MS / (added - 1))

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
    return remember(animator, frameTick) { StreamTextFade(animator, frameTick) }
}
