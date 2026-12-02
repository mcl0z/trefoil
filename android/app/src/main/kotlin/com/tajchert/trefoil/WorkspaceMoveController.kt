/* Thread workspace moves adapted from T3 Code mobile `ThreadWorkspaceSheet` and `useCanMoveThreadWorkspace` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the sheet offers: pick a project (or scratch), or confirm continuing without a project (scratch only). */
enum class WorkspaceMoveMode { Project, Scratch }

/**
 * "Change project" open for [threadId] of [environmentId]. [error] is the last failure; when [settled] the move may have happened
 * (partial move, unknown outcome), so the sheet offers no retry and the shell is left to reconcile.
 */
data class WorkspaceMoveSheet(
    val environmentId: String,
    val threadId: String,
    val mode: WorkspaceMoveMode,
    val error: String? = null,
    val settled: Boolean = false,
)

/** [busy] holds the thread ids whose `threads.moveWorkspace` is in flight; a busy thread takes no second move. */
data class WorkspaceMoveState(val sheet: WorkspaceMoveSheet? = null, val busy: Set<String> = emptySet())

/** T3 eligibility for a move: not deleted or archived, not a subagent, and no thread handoff waiting or under way. */
internal fun ThreadSummary.workspaceMoveEligible(handoff: ThreadHandoff?): Boolean =
    deletedAt == null && !archived && archivedAt == null && relationshipToParent != "subagent" && handoff.canStartHandoff

/**
 * Whether [threadId] can change project now: the server supports `threads.moveWorkspace`, thread writes are allowed on a live,
 * synchronized shell (not a stale cache), and the thread is [eligible][workspaceMoveEligible].
 */
internal fun canMoveThreadWorkspace(state: ClientState, threadId: String? = state.selectedThreadId): Boolean {
    if (!state.threadWorkspaceMovesSupported || state.connection != ConnectionStatus.Connected || !state.canWriteThreads || !state.shellLive) return false
    val thread = state.threads.firstOrNull { it.id == threadId } ?: return false
    val handoff = if (thread.id == state.selectedThreadId) state.selectedHandoff else thread.handoff
    return thread.workspaceMoveEligible(handoff)
}

internal const val WORKSPACE_MOVE_UNKNOWN = "The project change may or may not have happened. Check the thread's project before trying again."
internal const val WORKSPACE_MOVE_FAILED = "Could not change the project."
internal const val WORKSPACE_MOVE_UNAVAILABLE = "Changing the project is unavailable right now. Reconnect and try again."

/**
 * Changes the selected thread's workspace (T3 `threads.moveWorkspace`, `project` and `scratch` targets only). Each move is sent
 * once through [track] (counted as a mutation in flight) and never replayed: a refusal shows the server's reason and may be retried;
 * a partial move or an unknown outcome is final in the sheet and reconciles from the next shell snapshot. Results that arrive after
 * the sheet closed go to [notify].
 */
class WorkspaceMoveController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
    private val track: suspend (suspend () -> Unit) -> Unit = { it() },
    private val notify: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(WorkspaceMoveState())
    val state: StateFlow<WorkspaceMoveState> = _state.asStateFlow()

    init {
        scope.launch {
            client.state.map { it.environment?.id to (it.connection == ConnectionStatus.Connected) }.distinctUntilChanged().collect { (environmentId, connected) ->
                // Another machine or a dropped connection: the open sheet's choices no longer apply. Moves in flight keep their busy key.
                _state.update { s -> if (s.sheet != null && (!connected || s.sheet.environmentId != environmentId)) s.copy(sheet = null) else s }
            }
        }
    }

    /** "Change project…" ([WorkspaceMoveMode.Project]) or "Continue without project" ([WorkspaceMoveMode.Scratch]) for the selected thread. */
    fun openSheet(mode: WorkspaceMoveMode) {
        val current = client.state.value
        val environmentId = current.environment?.id ?: return
        val threadId = current.selectedThreadId ?: return
        if (!canMoveThreadWorkspace(current, threadId)) return
        _state.update { it.copy(sheet = WorkspaceMoveSheet(environmentId, threadId, mode)) }
    }

    fun closeSheet() = _state.update { it.copy(sheet = null) }

    /** Sends one move of [threadId] to [target] from its open sheet; revalidated against the latest snapshot first. */
    fun move(threadId: String, target: ThreadWorkspaceTarget) {
        require(target is ThreadWorkspaceTarget.Project || target == ThreadWorkspaceTarget.Scratch) { "Only project and scratch moves" }
        val before = _state.value
        val sheet = before.sheet?.takeIf { it.threadId == threadId && !it.settled } ?: return
        if (threadId in before.busy) return
        val snapshot = client.state.value
        val refusal = when {
            snapshot.environment?.id != sheet.environmentId || !canMoveThreadWorkspace(snapshot, threadId) -> WORKSPACE_MOVE_UNAVAILABLE
            target is ThreadWorkspaceTarget.Project && snapshot.projects.none { it.id == target.projectId && !it.isScratch } -> "That project is no longer available."
            else -> null
        }
        if (refusal != null) { _state.update { s -> s.copy(sheet = s.sheet?.takeIf { it == sheet }?.copy(error = refusal) ?: s.sheet) }; return }
        if (!_state.compareAndSet(before, before.copy(busy = before.busy + threadId, sheet = sheet.copy(error = null)))) return
        scope.launch {
            val failure: Pair<String, Boolean>? = try { track { client.moveThreadWorkspace(sheet.environmentId, threadId, target) }; null }
            catch (e: CancellationException) { throw e }
            catch (e: ThreadWorkspaceRefused) { (e.message ?: WORKSPACE_MOVE_FAILED) to false }
            catch (e: ThreadWorkspacePartiallyMoved) { (e.message ?: WORKSPACE_MOVE_UNKNOWN) to true }
            catch (_: UncertainOutcomeException) { WORKSPACE_MOVE_UNKNOWN to true }
            // Anything else failed before the command was sent (not connected, not writable): safe to try again.
            catch (_: Exception) { WORKSPACE_MOVE_FAILED to false }
            var shown = false
            _state.update { s ->
                val open = s.sheet?.takeIf { it.threadId == threadId && it.environmentId == sheet.environmentId }
                shown = open != null && failure != null
                when {
                    open == null -> s.copy(busy = s.busy - threadId)
                    failure == null -> s.copy(busy = s.busy - threadId, sheet = null)
                    else -> s.copy(busy = s.busy - threadId, sheet = open.copy(error = failure.first, settled = failure.second))
                }
            }
            if (failure != null && !shown) notify(failure.first)
        }
    }
}
