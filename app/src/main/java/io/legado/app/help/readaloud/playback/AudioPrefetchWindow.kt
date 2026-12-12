package io.legado.app.help.readaloud.playback

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive

/** A page budget keeps short dialogue fragments from exhausting a fixed cue-count buffer. */
object AudioPrefetchWindow {
    suspend fun <Item> process(
        texts: List<String>,
        start: Int,
        characterBudget: Int,
        concurrency: Int,
        prepare: suspend (Int) -> Item,
        consume: suspend (Int, Item) -> Unit,
    ) = coroutineScope {
        val pending = ArrayDeque<Deferred<Result<Item>>>()
        for (index in start until texts.size) {
            ensureActive()
            val window = indices(texts, index, characterBudget)
            while (pending.size < minOf(concurrency.coerceAtLeast(1), window.last - index + 1)) {
                val next = index + pending.size
                pending.addLast(async { runCatching { prepare(next) } })
            }
            consume(index, pending.removeFirst().await().getOrThrow())
        }
    }

    fun indices(texts: List<String>, start: Int, characterBudget: Int): IntRange {
        if (start !in texts.indices) return IntRange.EMPTY
        var characters = 0
        var end = start
        while (end < texts.size && end - start < 64) {
            characters += texts[end].length
            end++
            if (characters >= characterBudget.coerceAtLeast(1)) break
        }
        return start until end
    }
}
