package com.tajchert.trefoil.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Distance the user must scroll upward into history before the composer auto-collapses. */
internal val COMPOSER_AUTO_HIDE_COLLAPSE_DP = 36.dp

/** Distance the user must scroll downward toward newer messages before the composer auto-expands. */
internal val COMPOSER_AUTO_HIDE_EXPAND_DP = 28.dp

/** Scroll-driven visibility state for the conversation composer. */
internal data class ComposerAutoHideState(
    val collapsed: Boolean = false,
    val accumulatedDeltaPx: Float = 0f,
)

/**
 * Auto-hiding is only offered when there is scrollable history and no active blocking prompt or queue
 * that needs the user's immediate attention at the bottom of the screen.
 */
internal fun canAutoHideComposer(
    isDraft: Boolean,
    hasEntries: Boolean,
    hasRequests: Boolean,
    hasQueued: Boolean,
    waiting: Boolean,
    readOnly: Boolean,
    handoffClosesComposer: Boolean,
): Boolean = !isDraft && hasEntries && !hasRequests && !hasQueued && !waiting && !readOnly && !handoffClosesComposer

/**
 * Pure state transition driven by vertical scroll deltas from user input:
 * - Positive [consumedY] means the user dragged down to scroll upward into older history.
 * - Negative [totalDownwardY] (consumed + overscroll) means the user dragged up to scroll back toward newer messages.
 */
internal fun stepComposerAutoHide(
    state: ComposerAutoHideState,
    consumedY: Float,
    totalDownwardY: Float,
    collapseThresholdPx: Float,
    expandThresholdPx: Float,
    canCollapse: Boolean,
): ComposerAutoHideState {
    if (!canCollapse) return ComposerAutoHideState(collapsed = false, accumulatedDeltaPx = 0f)
    val delta = when {
        consumedY > 0f -> consumedY
        totalDownwardY < 0f -> totalDownwardY
        else -> return state
    }
    val accumulated = if ((state.accumulatedDeltaPx > 0f) == (delta > 0f)) state.accumulatedDeltaPx + delta else delta
    return when {
        !state.collapsed && accumulated >= collapseThresholdPx -> ComposerAutoHideState(collapsed = true, accumulatedDeltaPx = 0f)
        state.collapsed && accumulated <= -expandThresholdPx -> ComposerAutoHideState(collapsed = false, accumulatedDeltaPx = 0f)
        else -> state.copy(accumulatedDeltaPx = accumulated)
    }
}

/**
 * Observes user scroll gestures on the conversation list without consuming any scroll offset.
 * Programmatic scrolls (pagination anchor restores, auto-follow, keyboard resizes) are ignored.
 */
internal class ComposerAutoHideConnection(
    private val collapseThresholdPx: Float,
    private val expandThresholdPx: Float,
    private val canCollapse: () -> Boolean,
    private val getState: () -> ComposerAutoHideState,
    private val onStateChange: (ComposerAutoHideState) -> Unit,
) : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        val current = getState()
        val next = stepComposerAutoHide(
            state = current,
            consumedY = consumed.y,
            totalDownwardY = consumed.y + available.y,
            collapseThresholdPx = collapseThresholdPx,
            expandThresholdPx = expandThresholdPx,
            canCollapse = canCollapse(),
        )
        if (next != current) onStateChange(next)
        return Offset.Zero
    }
}

/**
 * Returns keys of newly appended user messages near the tail of [entries] that should play the send
 * reveal animation. Initial thread loads and prepended earlier history are excluded.
 */
internal fun newlySentUserMessageKeys(
    previousKeys: Set<String>,
    entries: List<ConversationEntry>,
    hadInitialSnapshot: Boolean,
    expectingSend: Boolean,
): Set<String> {
    if (!hadInitialSnapshot && !expectingSend) return emptySet()
    if (entries.isEmpty()) return emptySet()
    val tailStart = (entries.size - 2).coerceAtLeast(0)
    return buildSet {
        for (i in tailStart until entries.size) {
            val entry = entries[i]
            if (entry is ConversationEntry.Message && entry.message.role == "user" && entry.key !in previousKeys) {
                add(entry.key)
            }
        }
    }
}

private val SEND_REVEAL_OFFSET_DP = 22.dp
private const val SEND_REVEAL_START_SCALE = 0.94f
private const val SEND_REVEAL_FADE_MS = 180

/**
 * Subtle GPU-layer entrance for a freshly sent user bubble: rises slightly from the composer side
 * with a gentle scale and fade-in, without disturbing LazyColumn measurement or layout bounds.
 */
@Composable
internal fun SentMessageReveal(
    animate: Boolean,
    reducedMotion: Boolean,
    content: @Composable () -> Unit,
) {
    if (!animate || reducedMotion) {
        content()
        return
    }
    val offsetPx = with(LocalDensity.current) { SEND_REVEAL_OFFSET_DP.toPx() }
    val progress = remember { Animatable(0f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
            )
        }
        launch {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(SEND_REVEAL_FADE_MS, easing = FastOutSlowInEasing),
            )
        }
    }
    Box(
        Modifier.graphicsLayer {
            val p = progress.value
            translationY = (1f - p) * offsetPx
            val s = SEND_REVEAL_START_SCALE + (1f - SEND_REVEAL_START_SCALE) * p
            scaleX = s
            scaleY = s
            transformOrigin = TransformOrigin(1f, 1f)
            this.alpha = alpha.value
        }
    ) {
        content()
    }
}
