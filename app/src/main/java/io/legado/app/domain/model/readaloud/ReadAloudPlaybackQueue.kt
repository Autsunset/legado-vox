package io.legado.app.domain.model.readaloud

data class ReadAloudPlaybackCue(
    val text: String,
    val chapterStart: Int,
    val chapterEnd: Int,
    val paragraphIndex: Int,
    val voice: ReadAloudVoice?,
    val fallbackVoices: List<ReadAloudVoice>,
    val roleType: SpeechRoleType,
    val characterId: String?,
    val emotion: String = "",
    /** 这一段的变声器预设名（空 = 跟随角色全局），见 [ChapterSpeechSegment.voiceEffect]。 */
    val voiceEffect: String = "",
    /**
     * 这一单元起播时要并行放的音效串（正则角色里「命中不念、改放音效」那一种），
     * 由 [from] 从 SpeechPlanItem.soundEffect 原样带下，格式契约见
     * [io.legado.app.help.readaloud.cast.RegexCastSplitter]。
     * 解析端 BaseReadAloudService.takeCueSounds；消费方 HttpReadAloudService.scheduleCueSounds
     * （媒体时钟定位）与 TTSReadAloudService.playCueSounds（立即响），第三条音轨不抢焦点。
     * 空 = 不放。
     */
    val soundEffect: String = "",
    val characterPerformance: CharacterPerformanceProfile? = null,
    val context: String = "",
    val isChapterTitle: Boolean = false,
) {
    init {
        require(chapterStart >= 0)
        if (isChapterTitle) {
            require(chapterStart == 0 && chapterEnd == 0)
        } else {
            require(chapterEnd == chapterStart + text.length)
        }
    }
}

data class ReadAloudPlaybackCursor(
    val cueIndex: Int,
    val offset: Int,
)

data class ReadAloudPlaybackInfo(
    val chapterPosition: Int = 0,
    val chapterLength: Int = 0,
    val text: String = "",
    val engineName: String = "",
    val characterName: String = "",
    val roleType: SpeechRoleType = SpeechRoleType.Narrator,
    val chapterTitle: String = "",
    val chapterIndex: Int = -1,
)

/** Position-based playback queue independent from reader pagination. */
class ReadAloudPlaybackQueue private constructor(
    val cues: List<ReadAloudPlaybackCue>,
    private val narration: SpeechVoiceSelection = SpeechVoiceSelection(),
) {

    val isEmpty: Boolean get() = cues.isEmpty()
    val leadingTitleCueCount: Int
        get() = cues.indexOfFirst { !it.isChapterTitle }
            .let { if (it < 0) cues.size else it }

    fun cursorAt(chapterPosition: Int): ReadAloudPlaybackCursor? {
        val bodyStartIndex = leadingTitleCueCount
        if (bodyStartIndex >= cues.size) return null
        val position = chapterPosition.coerceAtLeast(0)
        val bodyCues = cues.subList(bodyStartIndex, cues.size)
        val containingIndex = bodyCues.binarySearch { cue ->
            when {
                cue.chapterEnd <= position -> -1
                cue.chapterStart > position -> 1
                else -> 0
            }
        }
        val index = if (containingIndex >= 0) {
            containingIndex
        } else {
            (-containingIndex - 1).coerceAtMost(bodyCues.lastIndex)
        }
        val cueIndex = bodyStartIndex + index
        val cue = cues[cueIndex]
        return ReadAloudPlaybackCursor(
            cueIndex = cueIndex,
            offset = (position - cue.chapterStart).coerceIn(0, cue.text.length),
        )
    }

    fun previous(cursor: ReadAloudPlaybackCursor): ReadAloudPlaybackCursor? =
        (cursor.cueIndex - 1).takeIf { it in cues.indices }
            ?.let { ReadAloudPlaybackCursor(it, 0) }

    fun next(cursor: ReadAloudPlaybackCursor): ReadAloudPlaybackCursor? =
        (cursor.cueIndex + 1).takeIf { it in cues.indices }
            ?.let { ReadAloudPlaybackCursor(it, 0) }

    fun withChapterTitle(title: String): ReadAloudPlaybackQueue {
        val normalizedTitle = title.trim()
        if (normalizedTitle.isEmpty() || isEmpty || cues.first().isChapterTitle) return this
        val titleCue = ReadAloudPlaybackCue(
            text = normalizedTitle,
            chapterStart = 0,
            chapterEnd = 0,
            paragraphIndex = -1,
            voice = narration.voice,
            fallbackVoices = narration.fallbackVoices,
            roleType = SpeechRoleType.Narrator,
            characterId = null,
            isChapterTitle = true,
        )
        return ReadAloudPlaybackQueue(listOf(titleCue) + cues, narration)
    }

    companion object {
        val Empty = ReadAloudPlaybackQueue(emptyList())

        fun from(
            plan: List<SpeechPlanItem>,
            maxChunkChars: Int = Int.MAX_VALUE,
            narration: SpeechVoiceSelection = SpeechVoiceSelection(),
        ): ReadAloudPlaybackQueue {
            if (plan.isEmpty()) return Empty
            val ordered = plan.sortedWith(compareBy({ it.segment.chapterPosition }, { it.segment.text.length }))
            val paragraphs = ordered.groupBy { it.segment.paragraphIndex }.entries.toList()
            val texts = paragraphs.map { entry -> entry.value.joinToString("") { it.segment.text } }
            val contexts = paragraphs.indices.associate { index ->
                paragraphs[index].key to listOfNotNull(
                    texts.getOrNull(index - 1)?.takeLast(350),
                    texts[index].take(500),
                    texts.getOrNull(index + 1)?.take(350),
                ).filter(String::isNotBlank).joinToString("\n")
            }
            val cues = ordered.map { item ->
                val segment = item.segment
                ReadAloudPlaybackCue(
                    text = segment.text,
                    chapterStart = segment.chapterPosition,
                    chapterEnd = segment.chapterPosition + segment.text.length,
                    paragraphIndex = segment.paragraphIndex,
                    voice = item.voice,
                    fallbackVoices = item.fallbackVoices,
                    roleType = segment.roleType,
                    characterId = segment.characterId,
                    emotion = segment.emotion,
                    voiceEffect = segment.voiceEffect,
                    soundEffect = item.soundEffect,
                    characterPerformance = item.characterPerformance,
                    context = contexts.getValue(segment.paragraphIndex),
                )
            }
            require(cues.zipWithNext().none { (left, right) -> left.chapterEnd > right.chapterStart }) {
                "Playback cues must not overlap"
            }
            val limit = maxChunkChars.coerceAtLeast(40)
            val boundedCues = cues.flatMap { cue ->
                if (cue.text.length <= limit) return@flatMap listOf(cue)
                val parts = mutableListOf<ReadAloudPlaybackCue>()
                var start = 0
                while (start < cue.text.length) {
                    var end = minOf(cue.text.length.toLong(), start.toLong() + limit).toInt()
                    if (end < cue.text.length) {
                        val sentence = (end - 1 downTo minOf(end - 1, start + limit / 2)).firstOrNull { cue.text[it] in "。！？；.!?;" }
                        if (sentence != null) end = sentence + 1
                        if (end > start && cue.text[end - 1].isHighSurrogate() && cue.text[end].isLowSurrogate()) end--
                    }
                    parts += cue.copy(
                        text = cue.text.substring(start, end),
                        chapterStart = cue.chapterStart + start,
                        chapterEnd = cue.chapterStart + end,
                        soundEffect = cue.chunkSounds(start, end),
                    )
                    start = end
                }
                parts
            }
            return ReadAloudPlaybackQueue(boundedCues, narration)
        }

        private fun ReadAloudPlaybackCue.chunkSounds(start: Int, end: Int): String {
            if (soundEffect.isBlank()) return ""
            return soundEffect.lines().mapNotNull { entry ->
                val path = entry.substringBefore('#')
                val offset = entry.substringAfter('#', "0").toIntOrNull()?.coerceIn(0, 1000) ?: 0
                val position = (text.length.toLong() * offset).coerceAtMost(text.length * 1000L - 1)
                if (position !in start * 1000L until end * 1000L) return@mapNotNull null
                val relative = (position - start * 1000L) / (end - start)
                if (relative == 0L) path else "$path#$relative"
            }.joinToString("\n")
        }
    }
}
