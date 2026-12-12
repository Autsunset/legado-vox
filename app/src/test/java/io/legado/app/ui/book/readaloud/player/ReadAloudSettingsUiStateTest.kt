package io.legado.app.ui.book.readaloud.player

import io.legado.app.domain.model.settings.ReadAloudSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ReadAloudSettingsUiStateTest {
    @Test
    fun `player shows the synthesis and preload settings used by playback`() {
        val settings = ReadAloudSettings(
            audioPreDownloadNum = 0,
            ttsPreSynthesisConcurrency = 6,
            ttsParagraphInterval = 0,
            ttsContextEnabled = false,
            ttsBufferPages = 7,
            ttsChunkChars = 900,
        )

        val state = toReadAloudSettingsUiState(settings)

        assertEquals(0, state.preDownloadNum)
        assertEquals(6, state.preSynthesisConcurrency)
        assertEquals(0, state.readAloudParagraphInterval)
        assertFalse(state.ttsContextEnabled)
        assertEquals(7, state.ttsBufferPages)
        assertEquals(900, state.ttsChunkChars)
    }
}
