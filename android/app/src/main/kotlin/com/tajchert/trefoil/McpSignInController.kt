/* MCP sign-in flow adapted from T3 Code mobile `McpSignInSheet` and `mcpSignedInAtom` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.McpSignInSheetUi
import com.tajchert.trefoil.ui.McpSignInStep
import com.tajchert.trefoil.ui.McpSignInUi
import com.tajchert.trefoil.ui.mcpSignInKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The sheet open for [target] of [environmentId]; [token] tells its replies from those of an earlier opening. */
data class McpSignInSheet(
    val token: Long, val environmentId: String, val target: McpSignInTarget,
    val step: McpSignInStep = McpSignInStep.Open, val busy: Boolean = false, val error: String? = null,
)

/** Remembered sign-ins by environment, then [mcpSignInKey] to `signedInAt` (memory only, like T3), and the open sheet. */
data class McpSignInControllerState(val signedIn: Map<String, Map<String, String>> = emptyMap(), val sheet: McpSignInSheet? = null)

/** T3 `mcpSignInStart.permissionAtom`: `providers:manage` on a live connection. */
internal fun canSignInToMcp(state: ClientState): Boolean =
    state.environment != null && state.connection == ConnectionStatus.Connected && state.canManageProviders

internal fun mcpSignInUi(state: McpSignInControllerState, client: ClientState, controller: McpSignInController): McpSignInUi {
    val environmentId = client.environment?.id
    val sheet = state.sheet?.takeIf { it.environmentId == environmentId }
    return McpSignInUi(
        canSignIn = canSignInToMcp(client),
        signedIn = environmentId?.let { state.signedIn[it] }.orEmpty(),
        sheet = sheet?.let { McpSignInSheetUi(it.token, it.target.server, it.step, it.busy, it.error) },
        onSignIn = { target, _ -> controller.open(target) }, onOpenPage = controller::openPage, onFinish = controller::finish, onClose = controller::close,
    )
}

/**
 * Signs the agent's MCP servers in (`provider.mcpSignIn.start` / `.complete`). Each step is sent once through [track] (a counted
 * mutation) and never replayed; a reply arriving after the sheet closed is dropped. An unknown outcome sends the sheet back to
 * "Open sign-in page": starting again reports a sign-in that landed. The authorization page's address goes only to [pageOpens],
 * and neither it nor the pasted address is logged or kept in state.
 */
class McpSignInController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
    private val track: suspend (suspend () -> Unit) -> Unit = { it() },
) {
    private val _state = MutableStateFlow(McpSignInControllerState())
    val state: StateFlow<McpSignInControllerState> = _state.asStateFlow()
    private val pages = Channel<String>(Channel.CONFLATED)
    /** Authorization pages to open in the browser; the activity reports a page it could not open with [pageOpenFailed]. */
    val pageOpens: Flow<String> = pages.receiveAsFlow()
    private var tokens = 0L

    init {
        scope.launch {
            // Another machine closes the sheet; a reconnect of the same one keeps it (the browser trip often backgrounds the app).
            client.state.map { it.environment?.id }.distinctUntilChanged().collect { environmentId ->
                _state.update { s -> if (s.sheet != null && s.sheet.environmentId != environmentId) s.copy(sheet = null) else s }
            }
        }
    }

    fun open(target: McpSignInTarget) {
        val current = client.state.value
        val environmentId = current.environment?.id ?: return
        if (!canSignInToMcp(current)) return
        _state.update { it.copy(sheet = McpSignInSheet(++tokens, environmentId, target)) }
    }

    fun close() = _state.update { it.copy(sheet = null) }

    /** "Open sign-in page": starts the sign-in; an already signed-in server closes the sheet, otherwise its page opens. */
    fun openPage() = step { sheet ->
        val start = client.startMcpSignIn(sheet.environmentId, sheet.target)
        val url = start.authorizationUrl
        if (url == null) { signedIn(sheet, start.signedInAt); null }
        else { pages.trySend(url); McpSignInStep.Paste }
    }

    /** "Finish sign-in" with the address the browser landed on. */
    fun finish(callbackUrl: String) {
        if (callbackUrl.isBlank()) return
        step { sheet -> signedIn(sheet, client.completeMcpSignIn(sheet.environmentId, sheet.target, callbackUrl)); null }
    }

    /** The browser could not show the page: the sheet stays on its first step. */
    fun pageOpenFailed() = _state.update { s ->
        s.sheet?.let { s.copy(sheet = it.copy(step = McpSignInStep.Open, error = "No browser could open the sign-in page.")) } ?: s
    }

    private fun signedIn(sheet: McpSignInSheet, signedInAt: String?) {
        val at = signedInAt ?: java.time.Instant.now().toString()
        _state.update { s ->
            val forEnvironment = s.signedIn[sheet.environmentId].orEmpty() + (mcpSignInKey(sheet.target) to at)
            s.copy(signedIn = s.signedIn + (sheet.environmentId to forEnvironment))
        }
    }

    /** Runs one step of the open sheet; [block] returns the next step, or null when the sign-in finished (the sheet closes). */
    private fun step(block: suspend (McpSignInSheet) -> McpSignInStep?) {
        val before = _state.value
        val sheet = before.sheet ?: return
        if (sheet.busy || client.state.value.environment?.id != sheet.environmentId) return
        if (!_state.compareAndSet(before, before.copy(sheet = sheet.copy(busy = true, error = null)))) return
        scope.launch {
            var next: McpSignInStep? = sheet.step
            val error = try { track { next = block(sheet) }; null }
            catch (e: CancellationException) { throw e }
            catch (_: UncertainOutcomeException) { next = McpSignInStep.Open; "The sign-in outcome is uncertain. Open the sign-in page again to check." }
            catch (e: McpSignInRefused) { e.message ?: "The sign-in failed." }
            catch (e: Exception) { e.message ?: "The sign-in failed." }
            _state.update { s ->
                val open = s.sheet?.takeIf { it.token == sheet.token } ?: return@update s
                val step = next
                when {
                    error == null && step == null -> s.copy(sheet = null)
                    else -> s.copy(sheet = open.copy(busy = false, error = error, step = step ?: open.step))
                }
            }
        }
    }
}
