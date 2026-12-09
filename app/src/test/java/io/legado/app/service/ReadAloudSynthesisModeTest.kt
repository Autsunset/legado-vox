package io.legado.app.service

import io.legado.app.domain.model.readaloud.ReadAloudVoice
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudSynthesisModeTest {

    @Test
    fun `empty queue uses the selected engine to choose playback mode`() {
        assertTrue(needsFileSynthesis(emptySequence(), ReadAloudVoice.ENGINE_CLOUD))
        assertTrue(needsFileSynthesis(emptySequence(), ReadAloudVoice.ENGINE_SYSTEM))
        assertFalse(needsFileSynthesis(emptySequence(), ReadAloudVoice.ENGINE_HTTP))
    }

    @Test
    fun `nonempty queue uses resolved cues to choose playback mode`() {
        val http = ReadAloudVoice.ENGINE_HTTP
        val cloud = ReadAloudVoice.ENGINE_CLOUD
        assertTrue(needsFileSynthesis(sequenceOf(http, cloud), http))
        assertFalse(needsFileSynthesis(sequenceOf(http), cloud))
    }
}
