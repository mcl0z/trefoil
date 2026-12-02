package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.ThreadWorkspaceUi
import com.tajchert.trefoil.ui.workspaceBlocksSending
import com.tajchert.trefoil.ui.workspaceOffersScratch
import com.tajchert.trefoil.ui.workspaceProjectChoices
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class WorkspaceMoveControllerTest {
    private val app = Project("p", "App", "/work/app")
    private val web = Project("w", "Web", "/work/web")
    private val scratch = Project("s", "Scratch", "/scratch", isScratch = true)

    private class Fake(thread: ThreadSummary, projects: List<Project>) : TrefoilClient {
        override val state = MutableStateFlow(ClientState(environment = SavedEnvironment("env", "Here", "https://here.example", "unused"),
            connection = ConnectionStatus.Connected, canWriteThreads = true, shellLive = true, threadWorkspaceMovesSupported = true,
            projects = projects, selectedThreadId = thread.id, threads = listOf(thread)))
        val moves = java.util.Collections.synchronizedList(mutableListOf<Triple<String, String, ThreadWorkspaceTarget>>())
        var answer: suspend () -> ThreadWorkspaceMove? = { ThreadWorkspaceMove("w", "/work/web") }
        override suspend fun moveThreadWorkspace(environmentId: String, threadId: String, target: ThreadWorkspaceTarget): ThreadWorkspaceMove? {
            moves += Triple(environmentId, threadId, target)
            return answer()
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

    private fun run(thread: ThreadSummary = ThreadSummary("t", "p", "T"), projects: List<Project> = listOf(app, web, scratch),
        block: suspend CoroutineScope.(Fake, WorkspaceMoveController, MutableList<String>) -> Unit) = runBlocking {
        val fake = Fake(thread, projects)
        val notices = java.util.Collections.synchronizedList(mutableListOf<String>())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try { withTimeout(5000) { block(fake, WorkspaceMoveController(scope, fake, notify = { notices += it }), notices) } } finally { scope.cancel() }
    }

    @Test fun moveIsOfferedOnlyWhenSupportedWritableLiveAndEligible() {
        val base = Fake(ThreadSummary("t", "p", "T"), listOf(app)).state.value
        assertTrue(canMoveThreadWorkspace(base))
        assertFalse(canMoveThreadWorkspace(base.copy(threadWorkspaceMovesSupported = false)))
        assertFalse(canMoveThreadWorkspace(base.copy(connection = ConnectionStatus.Reconnecting)))
        assertFalse(canMoveThreadWorkspace(base.copy(canWriteThreads = false)))
        assertFalse("a stale (cached) shell", canMoveThreadWorkspace(base.copy(shellLive = false)))
        fun with(thread: ThreadSummary) = canMoveThreadWorkspace(base.copy(threads = listOf(thread)))
        assertFalse(with(ThreadSummary("t", "p", "T", archivedAt = "2026-01-01T00:00:00Z")))
        assertFalse(with(ThreadSummary("t", "p", "T", relationshipToParent = "subagent", parentThreadId = "x")))
        assertFalse(with(ThreadSummary("t", "p", "T", deletedAt = "2026-01-01T00:00:00Z")))
        assertFalse("a move is waiting", canMoveThreadWorkspace(base.copy(selectedThreadHandoff = ThreadHandoff(HandoffState.Pending, "h", "e2", "Mini"))))
        assertTrue("a failed move does not block", canMoveThreadWorkspace(base.copy(selectedThreadHandoff = ThreadHandoff(HandoffState.Failed, "h", "e2", "Mini"))))
    }

    @Test fun sheetListsProjectsWithTheCurrentOneMarkedAndScratch() {
        val choices = workspaceProjectChoices(listOf(web, scratch, app), ThreadSummary("t", "p", "T"))
        assertEquals(listOf("p", "w"), choices.map { it.project.id })
        assertTrue(choices[0].current); assertFalse("same folder: nothing to move", choices[0].selectable)
        assertTrue(choices[1].selectable)
        // On its own worktree the thread can move back to its project's root.
        assertTrue(workspaceProjectChoices(listOf(app), ThreadSummary("t", "p", "T", worktreePath = "/wt/t")).single().selectable)
        assertTrue(workspaceOffersScratch(listOf(app, scratch), ThreadSummary("t", "p", "T")))
        assertFalse(workspaceOffersScratch(listOf(app, scratch), ThreadSummary("t", "s", "T")))
    }

    @Test fun aSuccessfulMoveIsSentOnceAndClosesTheSheet() = run { fake, controller, notices ->
        controller.openSheet(WorkspaceMoveMode.Project)
        assertEquals(WorkspaceMoveSheet("env", "t", WorkspaceMoveMode.Project), controller.state.value.sheet)
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        controller.state.first { it.sheet == null && it.busy.isEmpty() }
        assertEquals(listOf(Triple("env", "t", ThreadWorkspaceTarget.Project("w") as ThreadWorkspaceTarget)), fake.moves)
        assertTrue(notices.isEmpty())
    }

    @Test fun aRefusalShowsTheServerReasonAndAllowsAnotherTry() = run { fake, controller, _ ->
        fake.answer = { throw ThreadWorkspaceRefused("Thread has unfinished work") }
        controller.openSheet(WorkspaceMoveMode.Scratch)
        controller.move("t", ThreadWorkspaceTarget.Scratch)
        val sheet = controller.state.first { it.sheet?.error != null }.sheet!!
        assertEquals("Thread has unfinished work", sheet.error)
        assertFalse(sheet.settled)
        fake.answer = { null }
        controller.move("t", ThreadWorkspaceTarget.Scratch)
        controller.state.first { it.sheet == null }
        assertEquals(2, fake.moves.size)
    }

    @Test fun aPartialMoveIsFinalAndNeverRetried() = run { fake, controller, _ ->
        fake.answer = { throw ThreadWorkspacePartiallyMoved("Moved, but scheduled tasks were not updated.") }
        controller.openSheet(WorkspaceMoveMode.Project)
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        val sheet = controller.state.first { it.sheet?.error != null }.sheet!!
        assertEquals("Moved, but scheduled tasks were not updated.", sheet.error)
        assertTrue(sheet.settled)
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        delay(50)
        assertEquals(1, fake.moves.size)
    }

    @Test fun anUnknownOutcomeSaysSoAndIsNotRetried() = run { fake, controller, _ ->
        fake.answer = { throw UncertainOutcomeException("lost") }
        controller.openSheet(WorkspaceMoveMode.Project)
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        val sheet = controller.state.first { it.sheet?.error != null }.sheet!!
        assertEquals(WORKSPACE_MOVE_UNKNOWN, sheet.error)
        assertTrue(sheet.settled)
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        delay(50)
        assertEquals(1, fake.moves.size)
    }

    @Test fun nothingIsSentWhenTheStateNoLongerAllowsIt() = run { fake, controller, _ ->
        controller.openSheet(WorkspaceMoveMode.Project)
        fake.state.value = fake.state.value.copy(shellLive = false)
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        assertEquals(WORKSPACE_MOVE_UNAVAILABLE, controller.state.value.sheet?.error)
        fake.state.value = fake.state.value.copy(shellLive = true, projects = listOf(app))
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        assertEquals("That project is no longer available.", controller.state.value.sheet?.error)
        assertTrue(fake.moves.isEmpty())
    }

    @Test fun aSheetIsNotOpenedForAnIneligibleThread() = run(ThreadSummary("t", "p", "T", archivedAt = "2026-01-01T00:00:00Z")) { fake, controller, _ ->
        controller.openSheet(WorkspaceMoveMode.Project)
        assertNull(controller.state.value.sheet)
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        assertTrue(fake.moves.isEmpty())
    }

    @Test fun aResultAfterTheSheetClosedIsNotified() = run { fake, controller, notices ->
        val held = CompletableDeferred<Unit>()
        fake.answer = { held.await(); throw ThreadWorkspaceRefused("Thread is archived") }
        controller.openSheet(WorkspaceMoveMode.Project)
        controller.move("t", ThreadWorkspaceTarget.Project("w"))
        controller.closeSheet()
        held.complete(Unit)
        controller.state.first { it.busy.isEmpty() }
        assertEquals(listOf("Thread is archived"), notices.toList())
    }

    @Test fun aDroppedConnectionClosesTheSheet() = run { fake, controller, _ ->
        controller.openSheet(WorkspaceMoveMode.Project)
        controller.state.first { it.sheet != null }
        fake.state.value = fake.state.value.copy(connection = ConnectionStatus.Reconnecting)
        controller.state.first { it.sheet == null }
    }

    @Test fun onlyTheSelectedThreadsBlockingStateHoldsSends() {
        val missing = WorkspaceMissing("env", "t", "/work/app", canChangeProject = true, check = WorkspaceCheck.Missing)
        assertTrue(workspaceBlocksSending(ThreadWorkspaceUi(missing = missing), "t"))
        assertFalse(workspaceBlocksSending(ThreadWorkspaceUi(missing = missing), "u"))
        assertFalse("a failed check never blocks", workspaceBlocksSending(ThreadWorkspaceUi(missing = missing.copy(check = WorkspaceCheck.Failed)), "t"))
        assertFalse(workspaceBlocksSending(ThreadWorkspaceUi(), "t"))
    }
}
