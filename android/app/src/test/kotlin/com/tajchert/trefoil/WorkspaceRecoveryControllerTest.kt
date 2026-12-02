package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class WorkspaceRecoveryControllerTest {
    private val gone = "This thread's workspace folder no longer exists or is not a directory: /work/app"

    private class Fake(thread: ThreadSummary, connection: ConnectionStatus = ConnectionStatus.Connected) : TrefoilClient {
        override val state = MutableStateFlow(ClientState(environment = SavedEnvironment("env", "Here", "https://here.example", "unused"), connection = connection,
            projects = listOf(Project("p", "App", "/work/app")), selectedThreadId = thread.id, threads = listOf(thread)))
        val checks = mutableListOf<Pair<String, String>>()
        val answers = ArrayDeque<suspend () -> Boolean>()
        override suspend fun checkWorkspacePath(environmentId: String, path: String): Boolean {
            checks += environmentId to path
            return (answers.removeFirstOrNull() ?: { false })()
        }
        override suspend fun pair(pairingUrl: String, name: String, allowInsecureHttp: Boolean): SavedEnvironment = error("unused")
        override suspend fun connect(environment: SavedEnvironment) {}
        override suspend fun disconnect() {}
        override suspend fun selectThread(threadId: String) {}
        override suspend fun sendMessage(text: String) {}
        override suspend fun respond(requestId: String, decision: String, answers: Map<String, List<String>>) {}
        override suspend fun reconnect() {}
        override fun close() {}
    }

    /** [answers] are queued before the controller starts, so its first check reads them. */
    private fun run(fake: Fake, vararg answers: suspend () -> Boolean, block: suspend CoroutineScope.(Fake, WorkspaceRecoveryController) -> Unit) = runBlocking {
        fake.answers += answers
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try { withTimeout(5000) { block(fake, WorkspaceRecoveryController(scope, fake)) } } finally { scope.cancel() }
    }

    @Test fun aMissingCwdIsCheckedOnceAndStaysWhileStillGone() = run(Fake(ThreadSummary("t", "p", "T", lastError = gone, latestRunId = "r1"))) { fake, controller ->
        val missing = controller.state.first { it?.check == WorkspaceCheck.Missing }!!
        assertEquals(WorkspaceMissing("env", "t", "/work/app", canChangeProject = true, check = WorkspaceCheck.Missing), missing)
        assertTrue(missing.blocksSending)
        assertEquals(listOf("env" to "/work/app"), fake.checks)
    }

    @Test fun checkAgainClearsOnlyWhenTheFolderExists() = run(Fake(ThreadSummary("t", "p", "T", lastError = gone, latestRunId = "r1"))) { fake, controller ->
        controller.state.first { it?.check == WorkspaceCheck.Missing }
        fake.answers += { false }
        controller.checkAgain()
        controller.state.first { it?.check == WorkspaceCheck.Missing && fake.checks.size == 2 }
        fake.answers += { true }
        controller.checkAgain()
        controller.state.first { it == null }
        assertEquals(3, fake.checks.size)
        // The same failure stays cleared; a new run failing on the folder is checked again.
        fake.state.value = fake.state.value.copy(threads = listOf(ThreadSummary("t", "p", "T", lastError = gone, latestRunId = "r2")))
        controller.state.first { it?.check == WorkspaceCheck.Missing }
        assertEquals(4, fake.checks.size)
    }

    @Test fun aFailedCheckKeepsTheStateButNeverBlocksSending() = run(Fake(ThreadSummary("t", "p", "T", lastError = gone)), { error("no filesystem read") }) { _, controller ->
        val failed = controller.state.first { it?.check == WorkspaceCheck.Failed }!!
        assertFalse(failed.blocksSending)
        assertEquals("/work/app", failed.path)
    }

    private val gate = CompletableDeferred<Boolean>()
    @Test fun aSecondTapWhileCheckingSendsNothing() = run(Fake(ThreadSummary("t", "p", "T", lastError = gone)), { gate.await() }) { fake, controller ->
        controller.state.first { it?.checking == true }
        controller.checkAgain(); controller.checkAgain()
        assertEquals(1, fake.checks.size)
        gate.complete(true)
        controller.state.first { it == null }
    }

    @Test fun otherErrorsAndOtherPathsAreNotMissing() {
        fun state(thread: ThreadSummary) = ClientState(environment = SavedEnvironment("env", "Here", "https://here.example", "unused"),
            projects = listOf(Project("p", "App", "/work/app")), selectedThreadId = thread.id, threads = listOf(thread))
        assertNull(missingWorkspaceCandidate(state(ThreadSummary("t", "p", "T", lastError = "boom"))))
        assertNull("An earlier workspace", missingWorkspaceCandidate(state(ThreadSummary("t", "p", "T", lastError = gone, worktreePath = "/work/wt"))))
        val worktree = missingWorkspaceCandidate(state(ThreadSummary("t", "p", "T", worktreePath = "/work/wt",
            lastError = "This thread's workspace folder no longer exists or is not a directory: /work/wt. Restore the folder at this path before retrying.")))!!
        assertEquals("/work/wt", worktree.first.path)
        assertFalse("A worktree thread cannot change project", worktree.second)
    }

    @Test fun nothingIsCheckedOffline() = run(Fake(ThreadSummary("t", "p", "T", lastError = gone), ConnectionStatus.Disconnected)) { fake, controller ->
        assertEquals(WorkspaceCheck.Unchecked, controller.state.first { it != null }!!.check)
        assertTrue(fake.checks.isEmpty())
        fake.state.value = fake.state.value.copy(connection = ConnectionStatus.Connected)
        controller.state.first { it?.check == WorkspaceCheck.Missing }
        assertEquals(1, fake.checks.size)
    }
}
