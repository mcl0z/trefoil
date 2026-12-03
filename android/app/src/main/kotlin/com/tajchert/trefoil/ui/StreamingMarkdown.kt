package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle

private val StreamingEaseOut = CubicBezierEasing(0f, 0f, 0.2f, 1f)
private const val STREAMING_BLOCK_REVEAL_MS = 600
private const val STREAMING_TAIL_FADE_MS = 260

/**
 * Tracks streaming reply IDs that have already mounted, so remounting after scroll recycling
 * or thread switches does not replay the entrance fade unless new text keeps arriving.
 * Mirrors T3 Code `ChatMarkdown.tsx` `shownStreamingIds` with a bounded LRU-like cap.
 */
internal object ShownStreamingIds {
    private const val MAX_ENTRIES = 256
    private val lock = Any()
    private val ids = LinkedHashSet<String>()

    fun has(id: String): Boolean = synchronized(lock) { id in ids }

    fun mark(id: String) {
        synchronized(lock) {
            if (id in ids) {
                ids.remove(id)
            } else if (ids.size >= MAX_ENTRIES) {
                val oldest = ids.iterator().next()
                ids.remove(oldest)
            }
            ids.add(id)
        }
    }

    fun clearForTest() {
        synchronized(lock) { ids.clear() }
    }
}

/**
 * Mirrors `ChatMarkdown.tsx` `data-streaming` activation:
 * `streaming && !reducedMotion && (!remounted || text != textAtMount)`.
 */
internal fun shouldAnimateStreaming(
    streaming: Boolean,
    reducedMotion: Boolean,
    remounted: Boolean,
    text: String,
    textAtMount: String,
): Boolean = streaming && !reducedMotion && (!remounted || text != textAtMount)

/**
 * Returns the newly appended suffix range `[previous.length, current.length)` when [current]
 * strictly grows by appending to [previous], or `null` on equal, shorter, or non-prefix changes.
 */
internal fun streamingAppendedRange(previous: String, current: String): IntRange? =
    if (current.length > previous.length && current.startsWith(previous)) {
        previous.length until current.length
    } else {
        null
    }

/**
 * One-shot `opacity: 0f -> 1f` (`600ms ease-out`) block entrance reveal matching CSS `@starting-style`.
 * Reads animation progress only inside `graphicsLayer` to avoid recomposition or relayout.
 */
@Composable
internal fun StreamingBlockReveal(
    animate: Boolean,
    content: @Composable () -> Unit,
) {
    val shouldAnimate = remember { animate }
    val alpha = remember { if (shouldAnimate) Animatable(0f) else null }

    LaunchedEffect(animate) {
        if (alpha == null) return@LaunchedEffect
        if (!animate) {
            if (alpha.value != 1f) alpha.snapTo(1f)
        } else if (alpha.value < 1f) {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = STREAMING_BLOCK_REVEAL_MS, easing = StreamingEaseOut),
            )
        }
    }

    if (alpha != null) {
        Box(Modifier.graphicsLayer { this.alpha = alpha.value }) {
            content()
        }
    } else {
        content()
    }
}

/**
 * Softly fades in newly appended tail characters of the active trailing block while preserving
 * all existing inline spans and link annotations on [base].
 */
@Composable
internal fun rememberStreamingAnnotatedString(
    base: AnnotatedString,
    active: Boolean,
    textColor: Color = Tf.colors.text,
): AnnotatedString {
    val currentText = base.text
    var settledText by remember { mutableStateOf(currentText) }
    var animatingText by remember { mutableStateOf(currentText) }
    val tailAlpha = remember { Animatable(1f) }

    LaunchedEffect(active, currentText) {
        if (!active) {
            settledText = currentText
            animatingText = currentText
            if (tailAlpha.value != 1f) tailAlpha.snapTo(1f)
            return@LaunchedEffect
        }
        if (currentText == animatingText) return@LaunchedEffect
        if (streamingAppendedRange(animatingText, currentText) != null) {
            settledText = animatingText
            animatingText = currentText
            tailAlpha.snapTo(0f)
            tailAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = STREAMING_TAIL_FADE_MS, easing = StreamingEaseOut),
            )
            settledText = currentText
        } else {
            settledText = currentText
            animatingText = currentText
            if (tailAlpha.value != 1f) tailAlpha.snapTo(1f)
        }
    }

    if (!active) return base
    if (currentText != animatingText && !currentText.startsWith(animatingText)) return base

    val animatingRange = streamingAppendedRange(settledText, animatingText)
    val pendingRange = if (currentText != animatingText) {
        streamingAppendedRange(animatingText, currentText)
    } else {
        null
    }

    if (animatingRange == null && pendingRange == null) return base

    val currentAlpha = tailAlpha.value.coerceIn(0f, 1f)
    return remember(base, animatingRange, pendingRange, currentAlpha, textColor) {
        AnnotatedString.Builder(base).apply {
            if (animatingRange != null && animatingRange.first >= 0 && animatingRange.last < base.length) {
                addStyle(
                    style = SpanStyle(color = textColor.copy(alpha = currentAlpha)),
                    start = animatingRange.first,
                    end = animatingRange.last + 1,
                )
            }
            if (pendingRange != null && pendingRange.first >= 0 && pendingRange.last < base.length) {
                addStyle(
                    style = SpanStyle(color = textColor.copy(alpha = 0f)),
                    start = pendingRange.first,
                    end = pendingRange.last + 1,
                )
            }
        }.toAnnotatedString()
    }
}
