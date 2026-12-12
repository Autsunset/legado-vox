package io.legado.app.domain.model.readaloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadAloudPlaybackQueueTest {
    @Test
    fun `effects play once in the right chunk with relative timing`() {
        val segment = item("甲".repeat(100), 0, 0).copy(soundEffect = "open\nsteps#250\nbell#500\nclose#900")
        val chunks = ReadAloudPlaybackQueue.from(listOf(segment), maxChunkChars = 50).cues

        assertEquals(listOf("open\nsteps#500", "bell\nclose#800"), chunks.map { it.soundEffect })
    }

    @Test
    fun `long speech preserves emoji at chunk boundary and skips the title when seeking`() {
        val text = "甲".repeat(39) + "😀" + "乙".repeat(15)
        val queue = ReadAloudPlaybackQueue.from(listOf(item(text, 0, 0)), maxChunkChars = 40)
            .withChapterTitle("章节")

        assertEquals(listOf("章节", "甲".repeat(39), "😀" + "乙".repeat(15)), queue.cues.map { it.text })
        assertEquals(ReadAloudPlaybackCursor(2, 0), queue.cursorAt(39))
    }

    @Test
    fun `shuffled plan remains in chapter order after chunking with context separate from speech`() {
        val before = "他打开房门。"
        val dialogue = "“不要走。”".repeat(40)
        val after = "她转身离开。"
        val queue = ReadAloudPlaybackQueue.from(
            listOf(
                item(after, before.length + dialogue.length, 2),
                item(dialogue, before.length, 1, SpeechRoleType.Character),
                item(before, 0, 0),
            ),
            180,
        )

        assertEquals(before + dialogue + after, queue.cues.joinToString("") { it.text })
        queue.cues.zipWithNext().forEach { (left, right) ->
            assertEquals(left.chapterEnd, right.chapterStart)
        }
        assertEquals(listOf(0, 1, 1, 2), queue.cues.map { it.paragraphIndex })
    }

    @Test fun `long cues split without losing offsets roles or paragraph context`() {
        val text = "她说。".repeat(100) + "😀结尾。"
        val chunks = ReadAloudPlaybackQueue.from(listOf(item("她含泪。", 0, 0), item(text, 5, 1, SpeechRoleType.Character), item("他转身。", 5 + text.length, 2)), 180).cues
        val dialogue = chunks.filter { it.roleType == SpeechRoleType.Character }
        assertEquals(text, dialogue.joinToString("") { it.text })
        org.junit.Assert.assertTrue(dialogue.all { it.text.length <= 180 && it.context.contains("她含泪。") && it.context.contains("他转身。") })
        assertEquals(5, dialogue.first().chapterStart)
        assertEquals(5 + text.length, dialogue.last().chapterEnd)
    }


    private val queue = ReadAloudPlaybackQueue.from(
        listOf(
            item("旁白", 10, 0),
            item("“你好”", 12, 0, SpeechRoleType.Character),
            item("回答。", 30, 1),
        )
    )

    @Test
    fun `finds cue and offset by absolute chapter position`() {
        assertEquals(ReadAloudPlaybackCursor(0, 1), queue.cursorAt(11))
        assertEquals(ReadAloudPlaybackCursor(1, 2), queue.cursorAt(14))
    }

    @Test
    fun `moves gaps to next cue and clamps after chapter content`() {
        assertEquals(ReadAloudPlaybackCursor(2, 0), queue.cursorAt(20))
        assertEquals(ReadAloudPlaybackCursor(2, 3), queue.cursorAt(100))
    }

    @Test
    fun `navigates without paragraph assumptions`() {
        val middle = ReadAloudPlaybackCursor(1, 2)
        assertEquals(ReadAloudPlaybackCursor(0, 0), queue.previous(middle))
        assertEquals(ReadAloudPlaybackCursor(2, 0), queue.next(middle))
        assertNull(queue.previous(ReadAloudPlaybackCursor(0, 0)))
        assertNull(queue.next(ReadAloudPlaybackCursor(2, 0)))
    }

    @Test
    fun `chapter title is first playback cue but excluded from position lookup`() {
        val titledQueue = queue.withChapterTitle(" 第 1 章 ")

        assertEquals("第 1 章", titledQueue.cues.first().text)
        assertEquals(true, titledQueue.cues.first().isChapterTitle)
        assertEquals(1, titledQueue.leadingTitleCueCount)
        assertEquals(ReadAloudPlaybackCursor(1, 0), titledQueue.cursorAt(10))
        assertEquals(
            ReadAloudPlaybackCursor(1, 0),
            titledQueue.next(ReadAloudPlaybackCursor(0, 0)),
        )
    }

    @Test
    fun `empty playback queue does not become title-only queue`() {
        assertEquals(true, ReadAloudPlaybackQueue.Empty.withChapterTitle("标题").isEmpty)
    }

    /** 开多角色朗读时标题要跟旁白同一个人念（备用音色一起带上）；没给旁白音就还是引擎默认发音人。 */
    @Test
    fun `chapter title uses explicit narrator configuration including fallbacks`() {
        val narrator = ReadAloudVoice(
            id = "narrator",
            engineType = "http",
            engineId = "narrator",
            speakerId = "",
            displayName = "旁白",
        )
        val titled = ReadAloudPlaybackQueue
            .from(
                listOf(item("角色台词", 10, 0, role = SpeechRoleType.Character)),
                narration = SpeechVoiceSelection(narrator, listOf(narrator)),
            )
            .withChapterTitle("第 1 章")

        assertEquals(narrator, titled.cues.first().voice)
        assertEquals(listOf(narrator), titled.cues.first().fallbackVoices)
        assertNull(queue.withChapterTitle("第 1 章").cues.first().voice)
    }

    @Test
    fun `chapter title does not inherit a regex override on a narrator segment`() {
        val regexVoice = ReadAloudVoice("regex", "http", "engine", "", "正则角色")
        val titled = ReadAloudPlaybackQueue.from(
            listOf(
                item("正则命中", 0, 0, voice = regexVoice),
                item("正常旁白", 4, 0),
            ),
        ).withChapterTitle("第 1 章")

        assertNull(titled.cues.first().voice)
        assertEquals(regexVoice, titled.cues[1].voice)
    }

    private fun item(
        text: String,
        start: Int,
        paragraph: Int,
        role: SpeechRoleType = SpeechRoleType.Narrator,
        voice: ReadAloudVoice? = null,
        fallback: List<ReadAloudVoice> = emptyList(),
    ): SpeechPlanItem = SpeechPlanItem(
        segment = ChapterSpeechSegment(
            id = "$start",
            analysisId = "analysis",
            bookUrl = "book",
            chapterIndex = 1,
            paragraphIndex = paragraph,
            start = 0,
            end = text.length,
            chapterPosition = start,
            text = text,
            roleType = role,
            source = SpeechResolutionSource.Rule,
        ),
        voice = voice,
        fallbackVoices = fallback,
    )
}
