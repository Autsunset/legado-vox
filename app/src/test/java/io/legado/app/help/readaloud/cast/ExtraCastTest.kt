package io.legado.app.help.readaloud.cast

import com.google.gson.JsonParser
import io.legado.app.data.entities.ChapterRoleAssignment
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import org.junit.Assert.*
import org.junit.Test

class ExtraCastTest {
    private fun answer(json: String) = parseCastAnswers(
        JsonParser.parseString("[$json]").asJsonArray, listOf("男中年"),
    ).singleOrNull()

    @Test fun explicitGroupsUseEnabledPoolNamesAndNeverRescueWeakNamedGuesses() {
        assertEquals("石毅", answer("""{"i":1,"name":"石毅","group":"男中年","confidence":0.6}""")?.name)
        assertNull(answer("""{"i":1,"name":"石毅","group":"男中年","confidence":0.55}"""))
        assertEquals("石毅", answer("""{"i":1,"name":"石毅","pool":"男中年"}""")?.name)
        assertEquals(CastAnswer(2, "", "男中年", ExtraCast.Passerby),
            answer("""{"i":2,"name":null,"group":"男中年","confidence":0.4}"""))
        assertEquals(ExtraCast.Crowd, answer("""{"i":3,"name":null,"group":"crowd","confidence":0.8}""")?.extra)
        assertEquals(ExtraCast.Passerby, answer("""{"i":3,"name":null,"group":"passerby_unknown","confidence":0.8}""")?.extra)
        assertNull(answer("""{"i":4,"name":null,"group":"非法池","confidence":0.9}"""))
        assertNull(answer("""{"i":4,"name":null,"group":"男中年","confidence":0.39}"""))
        assertNull(answer("""{"i":4,"name":null,"confidence":0.72}"""))
        assertNull(answer("""{"i":4,"group":"男中年","confidence":0.9}"""))
        assertNull(answer("""{"i":1,"name":"石毅","confidence":0.5},{"i":1,"name":null,"group":"男中年","confidence":0.7}"""))
    }

    @Test fun skippingReferencesEffectsAndSavedQuotesPreservesCapsuleOrdinals() {
        val paragraphs = listOf(
            "“铮！”“轰隆隆！”“叮叮当当。”",
            "此书名为“道经”。",
            "“别走。”他喊道。",
            "“已经有人了。”",
            "“不，我在瞎想什么呢！”",
            "“还有一句。\n没有结束。”",
        )
        val thoughts = mutableSetOf<Int>()
        val anchors = castDialogueAnchors(paragraphs, setOf(5), thoughts)
        assertEquals(listOf(4, 6, 7), anchors.flatten().map { it.first })
        assertEquals(setOf(6), thoughts)
    }

    @Test fun ordinaryRepliesAndWordsIntroducedAsSpeechAreStillAssigned() {
        val paragraphs = listOf("“站住”", "“师父”", "“再等等”", "“Stop”", "秦轩说：", "“池水”")
        val anchors = castDialogueAnchors(paragraphs, emptySet(), mutableSetOf())
        assertEquals((0..4).toList(), anchors.flatten().map { it.first })
    }

    @Test fun onlyAnonymousAssignmentsUseEnabledPoolMembersAndBookFallbacks() {
        fun voice(id: String) = ReadAloudVoice(id, "cloud_tts", "mimo", id, id)
        val narrator = voice("旁白")
        val crowd = voice("群声")
        val unknown = voice("未知")
        val extra = voice("男声")
        val rows = listOf(
            ChapterRoleAssignment("book", 0, 0, ExtraCast.Passerby.id, "路人", "男中年"),
            ChapterRoleAssignment("book", 0, 1, ExtraCast.Passerby.id, "路人", "停用池"),
            ChapterRoleAssignment("book", 0, 2, ExtraCast.Crowd.id, "群杂"),
            ChapterRoleAssignment("book", 0, 3, "real-id", "路人", "男中年"),
        )
        val options = extraVoiceSelections(
            rows, listOf(extra, unknown, crowd, narrator).associateBy { it.id },
            mapOf(extra.id to setOf("男中年"), "已删" to setOf("停用池")), unknown, crowd, narrator,
        )
        assertEquals(extra, options[0]?.voice)
        assertEquals(listOf(unknown, narrator), options[0]?.fallbackVoices)
        assertEquals(unknown, options[1]?.voice)
        assertEquals(crowd, options[2]?.voice)
        assertNull(options[3])
    }
}
