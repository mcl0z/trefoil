/* Missing-workspace recovery adapted from T3 Code mobile `useThreadWorkspace` (`useMissingWorkspace`) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The last `filesystem.getMetadata` check of a missing workspace folder. */
enum class WorkspaceCheck {
    /** Not checked yet (no live connection so far). */
    Unchecked,
    Checking,
    /** The check ran and the folder is still gone. */
    Missing,
    /** The check could not run (no filesystem read, dropped connection, malformed reply): never blocks sending. */
    Failed,
}

/**
 * The selected thread's working directory [path] is gone: the server's `lastError` names it (T3 `missingWorkspacePath`) and no
 * check since has found it. [canChangeProject] mirrors T3: a thread on its own worktree cannot change project from here.
 */
data class WorkspaceMissing(
    val environmentId: String,
    val threadId: String,
    val path: String,
    val canChangeProject: Boolean,
    val check: WorkspaceCheck,
) {
    val checking: Boolean get() = check == WorkspaceCheck.Checking
    /** Whether the composer should hold sends; a failed check never does (T3: "must not block sending"). */
    val blocksSending: Boolean get() = check != WorkspaceCheck.Failed
}

/** One failure of one folder: a new run failing on the same path is a new key, so it is checked again. */
internal data class WorkspaceFailureKey(val environmentId: String, val threadId: String, val path: String, val failure: String)

/** The selected thread's missing folder from [state], before any check; null when the thread's cwd is not reported gone. */
internal fun missingWorkspaceCandidate(state: ClientState): Pair<WorkspaceFailureKey, Boolean>? {
    val environmentId = state.environment?.id ?: return null
    val thread = state.threads.firstOrNull { it.id == state.selectedThreadId } ?: return null
    val path = thread.missingWorkspace(state.projects.firstOrNull { it.id == thread.projectId }) ?: return null
    return WorkspaceFailureKey(environmentId, thread.id, path, thread.latestRunId ?: thread.id) to (thread.worktreePath == null)
}

/**
 * Per-thread missing-workspace state for the thread screen and composer (memory only). When the selected thread's cwd is reported
 * gone it checks the folder once per failure ([TrefoilClient.checkWorkspacePath], a read); [checkAgain] repeats it. The state clears
 * only when a check finds the folder, or when the server's error no longer names the cwd. Checks never send a mutation.
 */
class WorkspaceRecoveryController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
) {
    /** Check outcomes by failure. */
    private val results = MutableStateFlow<Map<WorkspaceFailureKey, Outcome>>(emptyMap())
    private val candidate = client.state.map(::missingWorkspaceCandidate).distinctUntilChanged()
    private val current: StateFlow<Pair<WorkspaceFailureKey, WorkspaceMissing>?> = combine(candidate, results) { found, checks ->
        val (key, canChangeProject) = found ?: return@combine null
        val result = checks[key]
        if (result == Outcome.Found) return@combine null
        key to WorkspaceMissing(key.environmentId, key.threadId, key.path, canChangeProject, result?.check ?: WorkspaceCheck.Unchecked)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** The selected thread's missing workspace, or null when there is none (or a check found the folder). */
    val state: StateFlow<WorkspaceMissing?> = current.map { it?.second }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            combine(candidate, client.state.map { it.connection == ConnectionStatus.Connected }.distinctUntilChanged()) { found, live -> found?.first?.takeIf { live } }
                .distinctUntilChanged().collect { key -> if (key != null && key !in results.value) check(key) }
        }
    }

    /** "Check again" for the selected thread's missing folder; ignored while a check of it runs or when nothing is missing. */
    fun checkAgain() {
        val key = current.value?.first ?: return
        if (results.value[key] == Outcome.Checking) return
        check(key)
    }

    private fun check(key: WorkspaceFailureKey) {
        results.update { it + (key to Outcome.Checking) }
        scope.launch {
            val outcome = try {
                if (client.checkWorkspacePath(key.environmentId, key.path)) Outcome.Found else Outcome.Missing
            } catch (cancelled: CancellationException) {
                results.update { if (it[key] == Outcome.Checking) it - key else it }
                throw cancelled
            } catch (_: Exception) {
                Outcome.Failed
            }
            results.update { it + (key to outcome) }
        }
    }

    private enum class Outcome(val check: WorkspaceCheck?) {
        Checking(WorkspaceCheck.Checking), Missing(WorkspaceCheck.Missing), Failed(WorkspaceCheck.Failed), Found(null)
    }
}
