package com.tajchert.trefoil.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import kotlin.math.roundToInt

/** Destinations hosted outside the thread list and conversation. */
internal enum class SecondaryRoute { Usage, Machines, DevServers, Issues, Screens }

/** Top-level shell layout states switched inside [TrefoilApp]'s main content area. */
internal sealed interface ShellRoute {
    data object ThreadList : ShellRoute
    data object Conversation : ShellRoute
    data object Changes : ShellRoute
    data object TwoPane : ShellRoute
    data object IssuesTwoPane : ShellRoute
    data class Secondary(val route: SecondaryRoute) : ShellRoute
    data class SecondarySplit(val route: SecondaryRoute) : ShellRoute
}

/** Motion style chosen between two routes. */
internal enum class TransitionMotion { None, Push, Pop, Lateral }

private const val PUSH_SLIDE_MS = 240
private const val PUSH_FADE_IN_MS = 200
private const val PUSH_FADE_OUT_MS = 150
private const val POP_SLIDE_MS = 220
private const val POP_FADE_IN_MS = 190
private const val POP_FADE_OUT_MS = 150
private const val LATERAL_FADE_IN_MS = 190
private const val LATERAL_FADE_IN_DELAY_MS = 35
private const val LATERAL_SCALE_IN_MS = 210
private const val LATERAL_FADE_OUT_MS = 120
private const val TAB_FADE_IN_MS = 150
private const val TAB_FADE_OUT_MS = 100
private const val FORWARD_SLIDE_FRACTION = 0.16f
private const val BACKGROUND_SLIDE_FRACTION = 0.08f

/** Resolves which secondary destination is active, matching the priority order in [TrefoilApp]. */
internal fun resolveSecondaryRoute(
    showUsage: Boolean,
    machines: Boolean,
    showDevServers: Boolean,
    showIssues: Boolean,
    showScreens: Boolean,
): SecondaryRoute? = when {
    showUsage -> SecondaryRoute.Usage
    machines -> SecondaryRoute.Machines
    showDevServers -> SecondaryRoute.DevServers
    showIssues -> SecondaryRoute.Issues
    showScreens -> SecondaryRoute.Screens
    else -> null
}

/** Resolves the top-level shell route for [TrefoilApp]'s content slot. */
internal fun resolveShellRoute(
    issuesTwoPane: Boolean,
    secondaryRoute: SecondaryRoute?,
    split: Boolean,
    fullscreenViewer: Boolean,
    changesRoute: Boolean,
    twoPane: Boolean,
    showConversation: Boolean,
): ShellRoute = when {
    issuesTwoPane -> ShellRoute.IssuesTwoPane
    secondaryRoute != null && split && !fullscreenViewer -> ShellRoute.SecondarySplit(secondaryRoute)
    secondaryRoute != null -> ShellRoute.Secondary(secondaryRoute)
    changesRoute -> ShellRoute.Changes
    twoPane -> ShellRoute.TwoPane
    showConversation -> ShellRoute.Conversation
    else -> ShellRoute.ThreadList
}

private fun ShellRoute.secondaryRouteOrNull(): SecondaryRoute? = when (this) {
    is ShellRoute.Secondary -> route
    is ShellRoute.SecondarySplit -> route
    else -> null
}

private fun SecondaryRoute.isMovableSurface(): Boolean =
    this == SecondaryRoute.Screens || this == SecondaryRoute.DevServers

/**
 * True when [from] and [to] can both mount the same [rememberMovableSurface] (`devServersSurface` or `screensSurface`).
 * Those transitions must swap instantaneously without overlapping frames so Compose transfers the WebView/viewer cleanly.
 */
internal fun sharesMovableSurface(from: ShellRoute, to: ShellRoute): Boolean {
    if (from == to) return false
    val fromSecondary = from.secondaryRouteOrNull()
    val toSecondary = to.secondaryRouteOrNull()
    if (fromSecondary != null && fromSecondary == toSecondary && fromSecondary.isMovableSurface()) return true
    if (from == ShellRoute.TwoPane && toSecondary?.isMovableSurface() == true) return true
    if (to == ShellRoute.TwoPane && fromSecondary?.isMovableSurface() == true) return true
    return false
}

/** Classifies the transition direction between two shell routes. */
internal fun shellTransitionMotion(from: ShellRoute, to: ShellRoute, besideRail: Boolean): TransitionMotion {
    if (from == to || sharesMovableSurface(from, to)) return TransitionMotion.None
    // Hierarchical push/pop inside the phone thread flow.
    if (from == ShellRoute.ThreadList && (to == ShellRoute.Conversation || to == ShellRoute.Changes)) return TransitionMotion.Push
    if ((from == ShellRoute.Conversation || from == ShellRoute.Changes) && to == ShellRoute.ThreadList) return TransitionMotion.Pop
    if (from == ShellRoute.Conversation && to == ShellRoute.Changes) return TransitionMotion.Push
    if (from == ShellRoute.Changes && to == ShellRoute.Conversation) return TransitionMotion.Pop
    // Without a navigation rail, entering a secondary screen from Threads feels like a push; returning feels like a pop.
    if (!besideRail) {
        val fromThreads = from == ShellRoute.ThreadList || from == ShellRoute.Conversation
        val toThreads = to == ShellRoute.ThreadList || to == ShellRoute.Conversation
        if (fromThreads && to.secondaryRouteOrNull() != null) return TransitionMotion.Push
        if (from.secondaryRouteOrNull() != null && toThreads) return TransitionMotion.Pop
    }
    return TransitionMotion.Lateral
}

/** Builds the Compose [ContentTransform] for [motion], collapsing to an instant swap when [animationsOff] is true. */
internal fun contentTransformFor(motion: TransitionMotion, animationsOff: Boolean): ContentTransform {
    if (animationsOff || motion == TransitionMotion.None) {
        return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    }
    return when (motion) {
        TransitionMotion.None -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
        TransitionMotion.Push -> ContentTransform(
            targetContentEnter = slideInHorizontally(tween(PUSH_SLIDE_MS, easing = FastOutSlowInEasing)) { (it * FORWARD_SLIDE_FRACTION).roundToInt() } +
                fadeIn(tween(PUSH_FADE_IN_MS, easing = FastOutSlowInEasing)),
            initialContentExit = slideOutHorizontally(tween(PUSH_SLIDE_MS, easing = FastOutSlowInEasing)) { -(it * BACKGROUND_SLIDE_FRACTION).roundToInt() } +
                fadeOut(tween(PUSH_FADE_OUT_MS, easing = FastOutLinearInEasing)),
            targetContentZIndex = 1f,
            sizeTransform = null,
        )
        TransitionMotion.Pop -> ContentTransform(
            targetContentEnter = slideInHorizontally(tween(POP_SLIDE_MS, easing = FastOutSlowInEasing)) { -(it * BACKGROUND_SLIDE_FRACTION).roundToInt() } +
                fadeIn(tween(POP_FADE_IN_MS, easing = FastOutSlowInEasing)),
            initialContentExit = slideOutHorizontally(tween(POP_SLIDE_MS, easing = FastOutSlowInEasing)) { (it * FORWARD_SLIDE_FRACTION).roundToInt() } +
                fadeOut(tween(POP_FADE_OUT_MS, easing = FastOutLinearInEasing)),
            targetContentZIndex = 0f,
            sizeTransform = null,
        )
        TransitionMotion.Lateral -> ContentTransform(
            targetContentEnter = fadeIn(tween(LATERAL_FADE_IN_MS, delayMillis = LATERAL_FADE_IN_DELAY_MS, easing = FastOutSlowInEasing)) +
                scaleIn(tween(LATERAL_SCALE_IN_MS, easing = FastOutSlowInEasing), initialScale = 0.985f),
            initialContentExit = fadeOut(tween(LATERAL_FADE_OUT_MS, easing = FastOutLinearInEasing)),
            targetContentZIndex = 0f,
            sizeTransform = null,
        )
    }
}

/** Lightweight crossfade for switching tabs inside the docked side panel. */
internal fun sidePanelTabTransform(animationsOff: Boolean): ContentTransform {
    if (animationsOff) return EnterTransition.None togetherWith ExitTransition.None
    return ContentTransform(
        targetContentEnter = fadeIn(tween(TAB_FADE_IN_MS, easing = FastOutSlowInEasing)),
        initialContentExit = fadeOut(tween(TAB_FADE_OUT_MS, easing = FastOutLinearInEasing)),
        sizeTransform = null,
    )
}
