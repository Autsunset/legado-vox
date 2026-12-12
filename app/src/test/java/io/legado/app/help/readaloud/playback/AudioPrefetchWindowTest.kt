package io.legado.app.help.readaloud.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class AudioPrefetchWindowTest {
    @Test fun laterCuesMayFinishFirstButAreConsumedInOrder() = runBlocking {
        val started = mutableListOf<Int>()
        val consumed = mutableListOf<Int>()
        val secondReady = CompletableDeferred<Unit>()
        withTimeout(5_000) {
            AudioPrefetchWindow.process(List(5) { "abc" }, 1, 6, 4, prepare = { index ->
                started += index
                if (index == 1) secondReady.await()
                if (index == 2) secondReady.complete(Unit)
                index
            }) { index, value ->
                if (index == 1) assertEquals(listOf(1, 2), started)
                consumed += value
            }
        }
        assertEquals(listOf(1, 2, 3, 4), consumed)
        assertEquals(consumed, started)
    }

    @Test fun cancellingChapterAlsoCancelsPendingSynthesis() = runBlocking {
        val inFlight = CompletableDeferred<Unit>()
        val stopped = mutableSetOf<Int>()
        val task = launch {
            AudioPrefetchWindow.process<Unit>(List(5) { "a" }, 0, 100, 2, prepare = { index ->
                if (index == 1) inFlight.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    stopped += index
                }
            }) { _, _ -> fail("Cancelled chapter should not publish audio") }
        }
        withTimeout(5_000) { inFlight.await() }
        task.cancelAndJoin()
        assertEquals(setOf(0, 1), stopped)
    }

    @Test fun smallDialogueCuesUseCharacterBudgetInsteadOfThreeRequests() {
        val texts = List(100) { "你好。" }
        assertEquals(0..19, AudioPrefetchWindow.indices(texts, 0, 60))
        assertEquals(5..24, AudioPrefetchWindow.indices(texts, 5, 60))
    }

    @Test fun windowIsBoundedAtBookEndAndForLargePageBudgets() {
        assertEquals(98..99, AudioPrefetchWindow.indices(List(100) { "甲" }, 98, 60))
        assertEquals(0..63, AudioPrefetchWindow.indices(List(100) { "甲" }, 0, 1000))
        assertTrue(AudioPrefetchWindow.indices(emptyList(), 0, 20).isEmpty())
    }
}
