package com.tajchert.trefoil

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.HandoffOptionsLoad
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class HandoffControllerTest {
    private class Fake : TrefoilClient {
        override val state = MutableStateFlow(ClientState(environment = SavedEnvironment("env", "Here", "https://here.example", "unused"), connection = ConnectionStatus.Connected,
            canWrite = true, canWriteThreads = true, threadHandoffSupported = true, selectedThreadId = "t", threads = listOf(ThreadSummary("t", "p", "T"))))
        val starts = mutableListOf<List<String?>>()
        val cancels = mutableListOf<Pair<String, String?>>()
        val reads = mutableListOf<String>()
        var gate = CompletableDeferred<Unit>().apply { complete(Unit) }
        var failure: Exception? = null
        override suspend fun handoffOptions(threadId: String): List<ThreadHandoffOption> { reads += threadId; return listOf(ThreadHandoffOption("b", "B")) }
        override suspend fun startHandoff(threadId: String, environmentId: String, projectId: String?, turnItemId: String?) {
            starts += listOf(threadId, environmentId, projectId, turnItemId); gate.await(); failure?.let { throw it }
        }
        override suspend fun cancelHandoff(threadId: String, turnItemId: String?) { cancels += threadId to turnItemId; gate.await(); failure?.let { throw it } }
        override suspend fun pair(pairingUrl: String, name: String, allowInsecureHttp: Boolean): SavedEnvironment = error("unused")
        override suspend fun connect(environment: SavedEnvironment) {}
        override suspend fun disconnect() {}
        override suspend fun selectThread(threadId: String) {}
        override suspend fun sendMessage(text: String) {}
        override suspend fun respond(requestId: String, decision: String, answers: Map<String, List<String>>) {}
        override suspend fun reconnect() {}
        override fun close() {}
    }

    private fun <T> run(block: suspend CoroutineScope.(Fake, HandoffController, MutableList<String>) -> T) = runBlocking {
        val fake = Fake()
        val notices = mutableListOf<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = HandoffController(scope, fake, notify = { notices += it })
        controller.state.first { it.environmentId == "env" }
        try { block(fake, controller, notices) } finally { scope.cancel() }
    }

    @Test fun theSheetOpensOnlyForAMovableThreadAndReadsOptions() = run { fake, controller, _ ->
        controller.openSheet()
        assertEquals("t", controller.state.value.sheet?.threadId)
        val loaded = controller.state.first { it.options["t"] is HandoffOptionsLoad.Loaded }
        assertEquals(listOf("t"), fake.reads)
        assertEquals(listOf(ThreadHandoffOption("b", "B")), (loaded.options["t"] as HandoffOptionsLoad.Loaded).options)
        controller.closeSheet()
        fake.state.value = fake.state.value.copy(selectedThreadHandoff = ThreadHandoff(HandoffState.Pending, "h", "b", "B"))
        controller.openSheet()
        assertNull("A move under way takes no second one", controller.state.value.sheet)
    }

    @Test fun aSecondTapWhileInFlightSendsNothing() = run { fake, controller, _ ->
        fake.gate = CompletableDeferred()
        controller.openSheet()
        controller.start("t", "b", null, null)
        controller.start("t", "b", null, null)
        controller.state.first { it.busy.isNotEmpty() }
        fake.gate.complete(Unit)
        val done = controller.state.first { it.busy.isEmpty() }
        assertEquals(1, fake.starts.size)
        assertNull("A successful move closes the sheet", done.sheet)
    }

    @Test fun aFailedMoveStaysInTheSheetAndAnswersReportElsewhere() = run { fake, controller, notices ->
        fake.failure = IllegalStateException("rejected")
        controller.openSheet()
        controller.start("t", "b", null, null)
        assertEquals("Could not move the thread.", controller.state.first { it.sheet?.error != null }.sheet?.error)
        controller.closeSheet()
        fake.failure = UncertainOutcomeException("lost")
        controller.cancel("t", "i")
        controller.state.first { it.busy.isEmpty() && fake.cancels.isNotEmpty() }
        withTimeout(2000) { while (notices.isEmpty()) delay(10) }
        assertTrue(notices.single().contains("uncertain"))
        assertEquals(listOf("t" to "i"), fake.cancels)
    }

    @Test fun theServersReasonIsShownAndOnlyTheSheetsOwnMoveTouchesTheSheet() = run { fake, controller, notices ->
        fake.failure = ThreadHandoffRefused("The thread is running a turn. Stop it, then move it.")
        controller.openSheet()
        controller.start("t", "b", null, null)
        assertEquals("The thread is running a turn. Stop it, then move it.", controller.state.first { it.sheet?.error != null }.sheet?.error)
        // An answer to the agent's request leaves the open sheet and its error alone, and reports elsewhere.
        fake.failure = null
        controller.start("t", "b", null, "i")
        controller.state.first { it.busy.isEmpty() && fake.starts.size == 2 }
        assertEquals("t", controller.state.value.sheet?.threadId)
        assertNotNull(controller.state.value.sheet?.error)
        fake.failure = IllegalStateException("rejected")
        controller.cancel("t", "i")
        withTimeout(2000) { while (notices.isEmpty()) delay(10) }
        assertEquals(listOf("Could not decline the move."), notices)
        assertEquals("The thread is running a turn. Stop it, then move it.", controller.state.value.sheet?.error)
    }

    @Test fun movesNameWhyTheyCannotBeAnswered() {
        val ready = ClientState(connection = ConnectionStatus.Connected, canWriteThreads = true, threadHandoffSupported = true)
        assertNull(handoffBlockedReason(ready))
        assertNull("Servers that cannot move threads say nothing", handoffBlockedReason(ready.copy(threadHandoffSupported = false, canWriteThreads = false)))
        assertEquals("Reconnect to answer.", handoffBlockedReason(ready.copy(connection = ConnectionStatus.Reconnecting)))
        assertTrue(handoffBlockedReason(ready.copy(canWriteThreads = false))!!.startsWith("Only someone who can run agents"))
    }

    @Test fun aNewConnectionDropsOptionsAndTheSheet() = run { fake, controller, _ ->
        controller.openSheet()
        controller.state.first { it.options["t"] is HandoffOptionsLoad.Loaded }
        fake.state.value = fake.state.value.copy(connection = ConnectionStatus.Reconnecting)
        val reset = controller.state.first { it.options.isEmpty() }
        assertNull(reset.sheet)
    }

    @Test fun movesAreOfferedOnlyWhenTheServerAndConnectionAllow() {
        val ready = ClientState(connection = ConnectionStatus.Connected, canWriteThreads = true, threadHandoffSupported = true, selectedThreadId = "t")
        assertTrue(canStartThreadHandoff(ready))
        assertFalse(canStartThreadHandoff(ready.copy(threadHandoffSupported = false)))
        assertFalse(canStartThreadHandoff(ready.copy(canWriteThreads = false)))
        assertFalse(canStartThreadHandoff(ready.copy(connection = ConnectionStatus.Reconnecting)))
        assertTrue("A failed move can be tried again", canStartThreadHandoff(ready.copy(selectedThreadHandoff = ThreadHandoff(HandoffState.Failed, "h", "b", "B"))))
        assertFalse(canStartThreadHandoff(ready.copy(selectedThreadHandoff = ThreadHandoff(HandoffState.Departed, "h", "b", "B"))))
        assertTrue(canAnswerThreadHandoff(ready.copy(selectedThreadHandoff = ThreadHandoff(HandoffState.Departed, "h", "b", "B"))))
    }
}
