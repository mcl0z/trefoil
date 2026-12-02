/* Thread handoff flow adapted from T3 Code mobile `ThreadHandoffSheet` and `HandoffRequestCard` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.HandoffOptionsLoad
import com.tajchert.trefoil.ui.HandoffUi
import com.tajchert.trefoil.ui.ThreadAdoption
import com.tajchert.trefoil.ui.adoptBusyKey
import com.tajchert.trefoil.ui.handoffBusyKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** "Continue on another machine" open for [threadId] of [environmentId]; [error] is the last failed move from it. */
data class HandoffSheet(val environmentId: String, val threadId: String, val error: String? = null)

/**
 * Thread moves for one connection (memory only). [options] are `threadHandoff.options` reads of [environmentId] by thread id, dropped
 * when the connection changes. [busy] holds the [handoffBusyKey]s of moves and answers in flight; a key that is busy takes no second tap.
 * [adoptErrors] are the last refused take-overs by thread id and [adopted] the threads taken over on this connection, until its shell
 * shows it. Across connections: [moves] are threads this controller moved whose landing is not known yet, and [follows] are where
 * they landed, taken over once (`threadHandoff.adopt`) when this client connects there (T3 `threadHandoff.start` `onSuccess`).
 */
data class HandoffControllerState(
    val environmentId: String? = null,
    val options: Map<String, HandoffOptionsLoad> = emptyMap(),
    val busy: Set<String> = emptySet(),
    val sheet: HandoffSheet? = null,
    val adoptErrors: Map<String, String> = emptyMap(),
    val adopted: Set<String> = emptySet(),
    val moves: Set<FollowedMove> = emptySet(),
    val follows: Set<ThreadTarget> = emptySet(),
)

/** A move of [threadId] on [environmentId] being followed; [staleFailure] is the earlier failed move it retries, which does not end it. */
data class FollowedMove(val environmentId: String, val threadId: String, val staleFailure: String? = null)

/** Whether moves can be started or answered now: the server moves threads and thread writes are allowed on a live connection. */
internal fun canAnswerThreadHandoff(state: ClientState): Boolean =
    state.threadHandoffSupported && state.connection == ConnectionStatus.Connected && state.canWriteThreads

/**
 * Whether a moved thread can be taken over now: thread writes on a live, fresh connection. Adopting is local to this machine,
 * so unlike a move it does not need linked environments (T3 `ThreadHandoffCard`).
 */
internal fun canAdoptThread(state: ClientState): Boolean = state.connection == ConnectionStatus.Connected && state.canWriteThreads

/** Why a moved thread cannot be taken over now: a reconnect hint, or T3's wording when this session may not operate. */
internal fun adoptBlockedReason(state: ClientState): String? = when {
    state.connection != ConnectionStatus.Connected -> "Reconnect to take it over."
    !state.canWriteThreads -> "Only someone who can run agents on this machine can take it over."
    else -> null
}

/** [threadId]'s move: its projection's when it is the selected thread, else its shell row's. */
private fun handoffOf(state: ClientState, threadId: String): ThreadHandoff? =
    (if (state.selectedThreadId == threadId) state.selectedThreadHandoff else null) ?: state.threads.firstOrNull { it.id == threadId }?.handoff

/** The selected thread when it was moved here over a limited link and nobody has taken it over ([isAwaitingAdoption]). */
internal fun threadAdoption(state: HandoffControllerState, client: ClientState): ThreadAdoption? {
    val threadId = client.selectedThreadId ?: return null
    if (threadId in state.adopted || client.selectedHandoff != null) return null
    val thread = client.threads.firstOrNull { it.id == threadId }?.takeIf { it.isAwaitingAdoption } ?: return null
    return ThreadAdoption(threadId, thread.linkOrigin?.label.orEmpty(), state.adoptErrors[threadId])
}

/** Whether the selected thread can be moved from here now: [canAnswerThreadHandoff] and no move is under way. */
internal fun canStartThreadHandoff(state: ClientState): Boolean = canAnswerThreadHandoff(state) && state.selectedHandoff.canStartHandoff

/**
 * Why a move cannot be answered now, for the request card: nothing when the server cannot move threads or the view only reads,
 * T3's wording when this session may not operate, a reconnect hint when the connection is not live.
 */
internal fun handoffBlockedReason(state: ClientState): String? = when {
    !state.threadHandoffSupported -> null
    state.connection != ConnectionStatus.Connected -> "Reconnect to answer."
    !state.canWriteThreads -> "Only someone who can run agents on this machine can move it or decline."
    else -> null
}

/** The conversation's view of [state]; machines are named from the saved [environments] (names only, never their tokens). */
internal fun handoffUi(state: HandoffControllerState, environments: List<SavedEnvironment>, client: ClientState, controller: HandoffController,
    openThere: (environmentId: String, threadId: String) -> Unit): HandoffUi = HandoffUi(
    canMove = canAnswerThreadHandoff(client), blockedReason = handoffBlockedReason(client), options = state.options, busy = state.busy, machineNames = environments.associate { it.id to it.name },
    onLoadOptions = { controller.loadOptions(it) }, onStart = controller::start, onCancel = controller::cancel, onOpenThere = openThere,
    onContinueElsewhere = controller::openSheet, sheetThreadId = state.sheet?.threadId, sheetError = state.sheet?.error, onCloseSheet = controller::closeSheet,
    adoption = threadAdoption(state, client), canAdopt = canAdoptThread(client), adoptBlockedReason = adoptBlockedReason(client), onAdopt = controller::adopt,
)

/**
 * Starts and answers thread moves. Each `threadHandoff.start` or `.cancel` is sent once through [track] (counted as a mutation in
 * flight) and never replayed: an uncertain outcome is reported as such. Failures go to the open sheet, or else to [notify].
 */
class HandoffController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
    private val track: suspend (suspend () -> Unit) -> Unit = { it() },
    private val notify: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(HandoffControllerState())
    val state: StateFlow<HandoffControllerState> = _state.asStateFlow()

    init {
        scope.launch {
            client.state.map { it.environment?.id to (it.connection == ConnectionStatus.Connected) }.distinctUntilChanged().collect { (environmentId, _) ->
                // A new or dropped connection may reach other machines: earlier options and the open sheet no longer apply.
                _state.update { HandoffControllerState(environmentId = environmentId, busy = it.busy, moves = it.moves, follows = it.follows) }
            }
        }
        scope.launch { client.state.collect(::followMoves) }
    }

    /**
     * A move this controller started is followed to where it lands; once this client is connected there with thread writes and
     * the landed thread is listed, it is taken over once if it still awaits that. A failed move stops being followed.
     */
    private fun followMoves(client: ClientState) {
        val environmentId = client.environment?.id ?: return
        val held = _state.value
        val landed = held.moves.filter { it.environmentId == environmentId }.mapNotNull { move ->
            val handoff = handoffOf(client, move.threadId) ?: return@mapNotNull null
            when {
                handoff.state == HandoffState.Failed && handoff.handoffId != move.staleFailure -> move to null
                handoff.state == HandoffState.Departed && handoff.threadId != null -> move to ThreadTarget(handoff.environmentId, handoff.threadId!!)
                else -> null
            }
        }
        if (landed.isNotEmpty()) _state.update { s -> s.copy(moves = s.moves - landed.map { it.first }.toSet(), follows = s.follows + landed.mapNotNull { it.second }) }
        if (!canAdoptThread(client)) return
        for (target in _state.value.follows) {
            if (target.environmentId != environmentId) continue
            val thread = client.threads.firstOrNull { it.id == target.threadId } ?: continue
            // Each landing is followed once: removed before anything is sent, so no later state sends it again.
            var claimed = false
            _state.update { s -> claimed = target in s.follows; s.copy(follows = s.follows - target) }
            if (claimed && thread.isAwaitingAdoption) adoptOnce(environmentId, target.threadId, quiet = true)
        }
    }

    /** "Take over" on the selected thread, moved here over a limited link. Sent once; a refusal shows the server's reason on its card. */
    fun adopt(threadId: String) {
        val current = client.state.value
        val environmentId = current.environment?.id ?: return
        if (!canAdoptThread(current) || _state.value.environmentId != environmentId) return
        adoptOnce(environmentId, threadId, quiet = false)
    }

    /**
     * One `threadHandoff.adopt` through [track], never replayed. [quiet] (the automatic one after a move) reports nothing: the
     * thread's own card still offers it. An uncertain outcome reconciles from the shell after the reconnect, never by a retry.
     */
    private fun adoptOnce(environmentId: String, threadId: String, quiet: Boolean) {
        val key = adoptBusyKey(threadId)
        val before = _state.value
        if (key in before.busy || threadId in before.adopted ||
            !_state.compareAndSet(before, before.copy(busy = before.busy + key, adoptErrors = before.adoptErrors - threadId))) return
        scope.launch {
            var uncertain = false
            val message = try { track { client.adoptHandoff(environmentId, threadId) }; null }
            catch (e: CancellationException) { throw e }
            catch (_: UncertainOutcomeException) { uncertain = true; "The take-over outcome is uncertain. Reconnect and check the thread before trying again." }
            catch (e: ThreadHandoffRefused) { e.message ?: ADOPT_FAILED }
            catch (_: Exception) { ADOPT_FAILED }
            _state.update { s ->
                val here = s.environmentId == environmentId
                when {
                    !here -> s.copy(busy = s.busy - key)
                    message == null -> s.copy(busy = s.busy - key, adopted = s.adopted + threadId)
                    quiet || uncertain -> s.copy(busy = s.busy - key)
                    else -> s.copy(busy = s.busy - key, adoptErrors = s.adoptErrors + (threadId to message))
                }
            }
            if (uncertain && !quiet) notify(message!!)
        }
    }

    /** Reads the machines [threadId] can move to; [force] re-reads ones already loaded (the sheet opening). */
    fun loadOptions(threadId: String, force: Boolean = false) {
        val environmentId = client.state.value.environment?.id ?: return
        val current = _state.value
        if (current.environmentId != environmentId) return
        val held = current.options[threadId]
        if (held == HandoffOptionsLoad.Loading || (!force && held is HandoffOptionsLoad.Loaded)) return
        _state.update { it.copy(options = it.options + (threadId to HandoffOptionsLoad.Loading)) }
        scope.launch {
            val load = try { HandoffOptionsLoad.Loaded(client.handoffOptions(threadId)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { HandoffOptionsLoad.Failed(e.message ?: "Could not load linked machines.") }
            _state.update { if (it.environmentId == environmentId) it.copy(options = it.options + (threadId to load)) else it }
        }
    }

    /** "Continue on another machine…" for the selected thread. */
    fun openSheet() {
        val current = client.state.value
        val environmentId = current.environment?.id ?: return
        val threadId = current.selectedThreadId ?: return
        if (!canStartThreadHandoff(current)) return
        _state.update { it.copy(sheet = HandoffSheet(environmentId, threadId)) }
        loadOptions(threadId, force = true)
    }

    fun closeSheet() = _state.update { it.copy(sheet = null) }

    /** A start without [turnItemId] is the sheet's own: only it closes the sheet or shows its failure there. */
    /** A move that starts is followed to where it lands ([HandoffControllerState.moves]). */
    fun start(threadId: String, environmentId: String, projectId: String?, turnItemId: String?) {
        val retried = handoffOf(client.state.value, threadId)?.takeIf { it.state == HandoffState.Failed }?.handoffId
        send(threadId, turnItemId, "Could not move the thread.", fromSheet = turnItemId == null,
            onSent = { s, here -> s.copy(moves = s.moves.filterNot { it.environmentId == here && it.threadId == threadId }.toSet() + FollowedMove(here, threadId, retried)) }) {
            client.startHandoff(threadId, environmentId, projectId, turnItemId)
        }
    }

    /** Keeping a pending move here stops following it. */
    fun cancel(threadId: String, turnItemId: String?) =
        send(threadId, turnItemId, if (turnItemId == null) "Could not keep the thread here." else "Could not decline the move.", fromSheet = false,
            onSent = { s, here -> if (turnItemId == null) s.copy(moves = s.moves.filterNot { it.environmentId == here && it.threadId == threadId }.toSet()) else s }) { client.cancelHandoff(threadId, turnItemId) }

    private fun send(threadId: String, turnItemId: String?, failure: String, fromSheet: Boolean,
        onSent: (HandoffControllerState, environmentId: String) -> HandoffControllerState, block: suspend () -> Unit) {
        val key = handoffBusyKey(threadId, turnItemId)
        val environmentId = client.state.value.environment?.id ?: return
        val before = _state.value
        val cleared = if (fromSheet && before.sheet?.threadId == threadId) before.sheet.copy(error = null) else before.sheet
        if (key in before.busy || !_state.compareAndSet(before, before.copy(busy = before.busy + key, sheet = cleared))) return
        scope.launch {
            val message = try { track(block); null }
            catch (e: CancellationException) { throw e }
            catch (_: UncertainOutcomeException) { "The move outcome is uncertain. Reconnect and check the thread before trying again." }
            catch (e: ThreadHandoffRefused) { e.message ?: failure }
            catch (_: Exception) { failure }
            var shownInSheet = false
            _state.update { held ->
                val s = if (message == null) onSent(held, environmentId) else held
                val sheet = s.sheet?.takeIf { fromSheet && it.threadId == threadId }
                shownInSheet = sheet != null && message != null
                when {
                    sheet == null -> s.copy(busy = s.busy - key)
                    message == null -> s.copy(busy = s.busy - key, sheet = null)
                    else -> s.copy(busy = s.busy - key, sheet = sheet.copy(error = message))
                }
            }
            if (message != null && !shownInSheet) notify(message)
            // The stream may have shown where the move landed before its reply came back.
            else if (message == null) followMoves(client.state.value)
        }
    }
}

private const val ADOPT_FAILED = "Could not take over the thread."
