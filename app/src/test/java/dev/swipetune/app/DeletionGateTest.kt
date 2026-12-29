package dev.swipetune.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeletionGateTest {
    private val a = SongRef("content://media/external/audio/media/1", "A.mp3")
    private val b = SongRef("content://media/external/audio/media/2", "B.mp3")

    private class Harness(scope: TestScope, saved: String?, current: suspend () -> String?) {
        val state = MutableStateFlow(AppUiState(mediaStoreVersion = saved))
        val started = mutableListOf<List<SongRef>>()
        var rescans = 0
        val gate = DeletionGate(CoroutineScope(StandardTestDispatcher(scope.testScheduler) + SupervisorJob()), state, current) { rescans++ }
    }

    @Test fun twoRequestsInOneTurnStartOnlyTheFirst() = runTest {
        val lookup = CompletableDeferred<String?>()
        val h = Harness(this, "v1") { lookup.await() }
        // The deletion awaits Android's consent, so it keeps its claim after returning.
        h.gate.start(listOf(a)) { h.started += it }
        h.gate.start(listOf(b)) { h.started += it }
        assertTrue(h.state.value.isDeleting)
        lookup.complete("v1")
        advanceUntilIdle()
        assertEquals(listOf(listOf(a)), h.started)
        assertTrue(h.state.value.isDeleting)
        h.gate.start(listOf(b)) { h.started += it }
        advanceUntilIdle()
        assertEquals(listOf(listOf(a)), h.started)
    }

    @Test fun unknownVersionsNeverStartADeletion() = runTest {
        val h = Harness(this, null) { null }
        h.gate.start(listOf(a)) { h.started += it }
        advanceUntilIdle()
        assertTrue(h.started.isEmpty())
        assertFalse(h.state.value.isDeleting)
        assertNotNull(h.state.value.errorMessage)
        assertEquals(1, h.rescans)
    }

    @Test fun failedLookupOrMismatchReleasesTheClaim() = runTest {
        for (current in listOf(null, "v2")) {
            val h = Harness(this, "v1") { current }
            h.gate.start(listOf(a)) { h.started += it }
            advanceUntilIdle()
            assertTrue(h.started.isEmpty())
            assertFalse(h.state.value.isDeleting)
            assertEquals(1, h.rescans)
        }
    }

    @Test fun versionChangedDuringLookupIsRejected() = runTest {
        val lookup = CompletableDeferred<String?>()
        val h = Harness(this, "v1") { lookup.await() }
        h.gate.start(listOf(a)) { h.started += it }
        h.state.update { it.copy(mediaStoreVersion = "v2") }
        lookup.complete("v1")
        advanceUntilIdle()
        assertTrue(h.started.isEmpty())
        assertFalse(h.state.value.isDeleting)
    }

    @Test fun failureOrCancellationReleasesTheClaim() = runTest {
        val failures = mutableListOf<Throwable>()
        val owner = CoroutineScope(
            StandardTestDispatcher(testScheduler) + SupervisorJob() + CoroutineExceptionHandler { _, e -> failures += e },
        )
        val state = MutableStateFlow(AppUiState(mediaStoreVersion = "v1"))
        DeletionGate(owner, state, { "v1" }) {}.start(listOf(a)) { error("boom") }
        advanceUntilIdle()
        assertEquals(1, failures.size)
        assertFalse(state.value.isDeleting)

        val started = mutableListOf<List<SongRef>>()
        DeletionGate(owner, state, { awaitCancellation() }) {}.start(listOf(b)) { started += it }
        advanceUntilIdle()
        assertTrue(state.value.isDeleting)
        owner.cancel()
        advanceUntilIdle()
        assertFalse(state.value.isDeleting)
        assertTrue(started.isEmpty())
    }
}
