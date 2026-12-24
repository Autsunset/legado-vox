package io.legado.app.domain.usecase

import io.legado.app.domain.gateway.ReadAloudVoiceGateway
import io.legado.app.domain.model.readaloud.BookVoiceBinding
import io.legado.app.domain.model.readaloud.ChapterSpeechSegment
import io.legado.app.domain.model.readaloud.CharacterPerformanceProfile
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.SpeechPlanItem
import io.legado.app.domain.model.readaloud.SpeechRoleType
import io.legado.app.domain.model.readaloud.SpeechVoiceSelection

class BuildSpeechPlanUseCase(
    private val voiceGateway: ReadAloudVoiceGateway,
) {

    /** 标题不经过正文的正则角色覆盖，也不要求正文中必须存在旁白片段。 */
    suspend fun narrationVoice(
        bookUrl: String,
        preferredDefaultVoiceId: String? = null,
        useMultiSpeaker: Boolean = true,
    ): SpeechVoiceSelection {
        val book = voicesFor(bookUrl)
        return narrationVoice(book.narrator, preferredDefaultVoiceId?.let(book.voices::get), useMultiSpeaker)
    }

    internal class BookVoices(
        val voices: Map<String, ReadAloudVoice>,
        private val bindings: Map<Pair<String, String>, BookVoiceBinding>,
    ) {
        fun voice(subject: String, id: String = subject): ReadAloudVoice? =
            bindings[subject to id]?.voiceId?.let(voices::get)

        val narrator = voice(BookVoiceBinding.SUBJECT_NARRATOR)
        val unknown = voice(BookVoiceBinding.SUBJECT_UNKNOWN)
        val crowd = voice(BookVoiceBinding.SUBJECT_CROWD)
        val thought = voice(BookVoiceBinding.SUBJECT_THOUGHT)

        val fallbackRoles = buildSet {
            if (unknown != null) add(SpeechRoleType.Character)
            if (crowd != null || unknown != null) add(SpeechRoleType.Crowd)
            if (thought != null || unknown != null) add(SpeechRoleType.Thought)
        }

        fun dialogueSelection(
            type: SpeechRoleType,
            characterId: String?,
            performance: CharacterPerformanceProfile?,
            defaultVoice: ReadAloudVoice? = null,
        ): SpeechVoiceSelection {
            val character = characterId?.let { voice(BookVoiceBinding.SUBJECT_CHARACTER, it) }
            val special = when (type) {
                SpeechRoleType.Crowd -> crowd
                SpeechRoleType.Thought -> thought
                else -> null
            }
            val gender = when (performance?.resolvedGender()) {
                "male" -> voice(BookVoiceBinding.SUBJECT_UNKNOWN_MALE)
                "female" -> voice(BookVoiceBinding.SUBJECT_UNKNOWN_FEMALE)
                else -> null
            }
            val role = performance?.roleSubject()?.let { voice(it) }
            val order = if (type == SpeechRoleType.Unknown) {
                listOfNotNull(unknown, narrator, defaultVoice)
            } else {
                listOfNotNull(character, special, role, gender, unknown, narrator, defaultVoice)
            }.distinctBy(ReadAloudVoice::id)
            return SpeechVoiceSelection(order.firstOrNull(), order.drop(1))
        }

        /** 只有已知的角色标识才对应绑定主体，避免任意角色文本参与查询 */
        private fun CharacterPerformanceProfile.roleSubject(): String? = when (role) {
            BookVoiceBinding.SUBJECT_MALE_LEAD,
            BookVoiceBinding.SUBJECT_FEMALE_LEAD,
            BookVoiceBinding.SUBJECT_MALE_SUPPORTING,
            BookVoiceBinding.SUBJECT_FEMALE_SUPPORTING -> role

            else -> null
        }

        private fun CharacterPerformanceProfile.resolvedGender(): String? = when (voiceGender) {
            "male", "female" -> voiceGender
            else -> when (role) {
                BookVoiceBinding.SUBJECT_MALE_LEAD,
                BookVoiceBinding.SUBJECT_MALE_SUPPORTING -> "male"

                BookVoiceBinding.SUBJECT_FEMALE_LEAD,
                BookVoiceBinding.SUBJECT_FEMALE_SUPPORTING -> "female"

                else -> null
            }
        }
    }

    internal suspend fun voicesFor(bookUrl: String) = BookVoices(
        voiceGateway.getEnabledVoices().associateBy(ReadAloudVoice::id),
        voiceGateway.getBindings(bookUrl).associateBy { it.subjectType to it.subjectId },
    )

    private fun narrationVoice(
        narrator: ReadAloudVoice?,
        defaultVoice: ReadAloudVoice?,
        useMultiSpeaker: Boolean,
    ): SpeechVoiceSelection {
        val primary = if (useMultiSpeaker) narrator ?: defaultVoice else defaultVoice
        val fallback = if (useMultiSpeaker) {
            listOfNotNull(narrator, defaultVoice).distinctBy(ReadAloudVoice::id)
                .filterNot { it.id == primary?.id }
        } else {
            emptyList()
        }
        return SpeechVoiceSelection(primary, fallback)
    }

    suspend operator fun invoke(
        bookUrl: String,
        segments: List<ChapterSpeechSegment>,
        preferredDefaultVoiceId: String? = null,
        characterPerformances: Map<String, CharacterPerformanceProfile> = emptyMap(),
        useMultiSpeaker: Boolean = true,
    ): List<SpeechPlanItem> = build(
        voicesFor(bookUrl), segments, preferredDefaultVoiceId, characterPerformances, useMultiSpeaker,
    )

    internal fun build(
        book: BookVoices,
        segments: List<ChapterSpeechSegment>,
        preferredDefaultVoiceId: String?,
        characterPerformances: Map<String, CharacterPerformanceProfile>,
        useMultiSpeaker: Boolean,
    ): List<SpeechPlanItem> {
        val defaultVoice = preferredDefaultVoiceId?.let(book.voices::get)
        val narration = narrationVoice(book.narrator, defaultVoice, useMultiSpeaker)
        return segments.map { segment ->
            val performance = segment.characterId?.let(characterPerformances::get)
            val selection = if (!useMultiSpeaker || segment.roleType == SpeechRoleType.Narrator) {
                narration
            } else {
                book.dialogueSelection(segment.roleType, segment.characterId, performance, defaultVoice)
            }
            SpeechPlanItem(segment, selection.voice, selection.fallbackVoices, performance)
        }
    }
}
