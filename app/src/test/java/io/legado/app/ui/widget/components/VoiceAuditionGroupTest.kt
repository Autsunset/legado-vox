package io.legado.app.ui.widget.components

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceAuditionGroupTest {
    @Test
    fun switchingRowsStopsPreviousAndLateDisposalDoesNotForgetCurrent() {
        val group = VoiceAuditionGroup()
        val stopped = mutableListOf<String>()
        val first = { stopped += "first" }
        val second = { stopped += "second" }
        group.activate(first)
        group.activate(second)
        group.forget(first)
        group.activate { stopped += "third" }
        assertEquals(listOf("first", "second"), stopped)
    }
}
