package com.tajchert.trefoil.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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

// Material 3 emphasized decelerate / accelerate curves for responsive start and silkier settle.
internal val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
internal val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

private const val PUSH_DURATION_MS = 300
private const val PUSH_FADE_IN_MS = 130
private const val PUSH_FADE_OUT_MS = 180
private const val POP_DURATION_MS = 260
private const val POP_FADE_IN_MS = 200
private const val POP_FADE_OUT_MS = 170
private const val LATERAL_FADE_IN_MS = 220
private const val LATERAL_FADE_IN_DELAY_MS = 30
private const val LATERAL_SCALE_IN_MS = 260
private const val LATERAL_FADE_OUT_MS = 120
private const val TAB_FADE_IN_MS = 180
private const val TAB_FADE_OUT_MS = 100
private const val FOREGROUND_SLIDE_FRACTION = 0.28f
private const val BACKGROUND_SLIDE_FRACTION = 0.10f
private const val BACKGROUND_DEPTH_SCALE = 0.97f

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
            targetContentEnter = slideInHorizontally(tween(PUSH_DURATION_MS, easing = EmphasizedDecelerate)) { (it * FOREGROUND_SLIDE_FRACTION).roundToInt() } +
                fadeIn(tween(PUSH_FADE_IN_MS, easing = EmphasizedDecelerate)),
            initialContentExit = slideOutHorizontally(tween(PUSH_DURATION_MS, easing = EmphasizedDecelerate)) { -(it * BACKGROUND_SLIDE_FRACTION).roundToInt() } +
                scaleOut(tween(PUSH_DURATION_MS, easing = EmphasizedDecelerate), targetScale = BACKGROUND_DEPTH_SCALE) +
                fadeOut(tween(PUSH_FADE_OUT_MS, easing = FastOutLinearInEasing)),
            targetContentZIndex = 1f,
            sizeTransform = null,
        )
        TransitionMotion.Pop -> ContentTransform(
            targetContentEnter = slideInHorizontally(tween(POP_DURATION_MS, easing = EmphasizedDecelerate)) { -(it * BACKGROUND_SLIDE_FRACTION).roundToInt() } +
                scaleIn(tween(POP_DURATION_MS, easing = EmphasizedDecelerate), initialScale = BACKGROUND_DEPTH_SCALE) +
                fadeIn(tween(POP_FADE_IN_MS, easing = EmphasizedDecelerate)),
            initialContentExit = slideOutHorizontally(tween(POP_DURATION_MS, easing = EmphasizedDecelerate)) { (it * FOREGROUND_SLIDE_FRACTION).roundToInt() } +
                fadeOut(tween(POP_FADE_OUT_MS, easing = EmphasizedAccelerate)),
            targetContentZIndex = 0f,
            sizeTransform = null,
        )
        TransitionMotion.Lateral -> ContentTransform(
            targetContentEnter = fadeIn(tween(LATERAL_FADE_IN_MS, delayMillis = LATERAL_FADE_IN_DELAY_MS, easing = EmphasizedDecelerate)) +
                scaleIn(tween(LATERAL_SCALE_IN_MS, easing = EmphasizedDecelerate), initialScale = 0.975f),
            initialContentExit = fadeOut(tween(LATERAL_FADE_OUT_MS, easing = EmphasizedAccelerate)),
            targetContentZIndex = 0f,
            sizeTransform = null,
        )
    }
}

/** Lightweight crossfade with subtle lift for switching tabs inside the docked side panel. */
internal fun sidePanelTabTransform(animationsOff: Boolean): ContentTransform {
    if (animationsOff) return EnterTransition.None togetherWith ExitTransition.None
    return ContentTransform(
        targetContentEnter = fadeIn(tween(TAB_FADE_IN_MS, easing = EmphasizedDecelerate)) +
            scaleIn(tween(TAB_FADE_IN_MS, easing = EmphasizedDecelerate), initialScale = 0.985f),
        initialContentExit = fadeOut(tween(TAB_FADE_OUT_MS, easing = EmphasizedAccelerate)),
        sizeTransform = null,
    )
}
