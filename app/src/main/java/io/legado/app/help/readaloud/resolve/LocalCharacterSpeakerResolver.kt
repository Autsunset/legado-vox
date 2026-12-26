package io.legado.app.help.readaloud.resolve

import io.legado.app.domain.model.readaloud.CanonicalSpeechParagraph
import io.legado.app.domain.model.readaloud.ChapterSpeechSegment
import io.legado.app.domain.model.readaloud.SpeakerCharacter
import io.legado.app.domain.model.readaloud.SpeechIdentity
import io.legado.app.domain.model.readaloud.SpeechResolutionSource
import io.legado.app.domain.model.readaloud.SpeechRoleType
import io.legado.app.help.readaloud.segment.RuleBasedSpeechSegmenter

object LocalCharacterSpeakerResolver {
    const val VERSION = "local-character-resolver-v5"

    private fun attribution(characters: List<SpeakerCharacter>, rules: List<SpeakerMatchRule>): DialogueAttribution {
        val byName = characters.groupBy { it.name }
        val aliases = linkedMapOf<String, MutableSet<String>>()
        characters.forEach { character ->
            (character.aliases + character.name).forEach { name ->
                val alias = name.trim().trim('“', '”', '‘', '’', '"', '\'', '《', '》', '，', ',', '。', '：', ':')
                    .filterNot(Char::isWhitespace)
                if (alias.isNotEmpty()) aliases.getOrPut(alias) { mutableSetOf() }.add(character.id)
            }
        }
        val active = rules.mapIndexedNotNull { index, rule ->
            if (!rule.enabled) return@mapIndexedNotNull null
            val owner = byName[rule.character]?.singleOrNull() ?: return@mapIndexedNotNull null
            val pattern = runCatching { rule.compiledPattern() }.getOrNull() ?: return@mapIndexedNotNull null
            DialogueRule(index, owner.id, pattern, rule.afterDialogue)
        }
        val unique = aliases.mapNotNull { (name, ids) -> ids.singleOrNull()?.let { name to it } }.toMap()
        return DialogueAttribution(unique, active, characters)
    }

    fun resolve(
        paragraphs: List<CanonicalSpeechParagraph>,
        segments: List<ChapterSpeechSegment>,
        characters: List<SpeakerCharacter>,
        rules: List<SpeakerMatchRule> = emptyList(),
    ): List<ChapterSpeechSegment> {
        if (segments.isEmpty()) return segments
        val byId = characters.associateBy { it.id }
        val positions = paragraphs.mapIndexed { i, p -> p.index to i }.toMap()
        val indexes = mutableListOf<Int>()
        val turns = segments.mapIndexedNotNull { i, segment ->
            if (!segment.roleType.isDialogue()) return@mapIndexedNotNull null
            val line = positions[segment.paragraphIndex] ?: return@mapIndexedNotNull null
            if (segment.start !in 0 until segment.end || segment.end > paragraphs[line].text.length) {
                return@mapIndexedNotNull null
            }
            indexes += i
            DialogueTurn(
                line, segment.start, segment.end, segment.text,
                thought = segment.roleType == SpeechRoleType.Thought,
                locked = segment.userLocked,
                sceneStart = paragraphs.hasBlankLineBefore(line),
            )
        }
        val resolved = segments.toMutableList()
        attribution(characters, rules).resolve(paragraphs.map { it.text }, turns).forEachIndexed { i, decision ->
            val segment = segments[indexes[i]]
            if (segment.userLocked || segment.characterId != null && decision.ruleIndex == null) return@forEachIndexed
            resolved[indexes[i]] = segment.withDecision(decision, byId)
        }
        return resolved
    }

    private fun SpeechRoleType.isDialogue() =
        this == SpeechRoleType.Character || this == SpeechRoleType.Thought || this == SpeechRoleType.Crowd

    internal fun roleOf(kind: DialogueKind) = when (kind) {
        DialogueKind.Thought -> SpeechRoleType.Thought
        DialogueKind.Crowd -> SpeechRoleType.Crowd
        DialogueKind.Ordinary -> SpeechRoleType.Character
    }

    private fun ChapterSpeechSegment.withDecision(
        decision: SpeakerDecision,
        byId: Map<String, SpeakerCharacter>,
    ): ChapterSpeechSegment {
        val owner = byId[decision.speaker] ?: return copy(roleType = roleOf(decision.kind))
        return copy(
            roleType = roleOf(decision.kind),
            characterId = owner.id,
            characterName = owner.name,
            confidence = if (decision.inferred || decision.vocalCue) 0.70f else maxOf(confidence, 0.94f),
            source = SpeechResolutionSource.Local,
        )
    }

    private fun List<CanonicalSpeechParagraph>.hasBlankLineBefore(line: Int): Boolean {
        val previous = getOrNull(line - 1) ?: return false
        return this[line].chapterPosition > previous.chapterPosition + previous.text.length + 1
    }

    private fun turns(paragraphs: List<CanonicalSpeechParagraph>): List<DialogueTurn> {
        val positions = paragraphs.mapIndexed { i, p -> p.index to i }.toMap()
        return RuleBasedSpeechSegmenter.segment(paragraphs).mapNotNull { draft ->
            if (!draft.roleType.isDialogue()) return@mapNotNull null
            val line = positions.getValue(draft.paragraphIndex)
            DialogueTurn(
                line, draft.start, draft.end, draft.text,
                thought = draft.roleType == SpeechRoleType.Thought,
                sceneStart = paragraphs.hasBlankLineBefore(line),
            )
        }
    }

    internal fun preview(
        text: String,
        characters: List<SpeakerCharacter>,
        rules: List<SpeakerMatchRule>,
        voiced: Set<String>,
    ): SpeakerPreview {
        val lines = text.lines()
        val turns = turns(lines.mapIndexed { i, line -> CanonicalSpeechParagraph(i, line, 0) })
        val decisions = attribution(characters, rules).resolve(lines, turns)
        return SpeakerPreview.summarize(turns.zip(decisions), rules.indices.filter { rules[it].enabled }, voiced)
    }

    // Split whole units only for a named speaker or an available fallback voice.
    // These transient slices must never replace the saved analysis or its user edits.
    internal fun wholeUnits(
        paragraphs: List<CanonicalSpeechParagraph>,
        segments: List<ChapterSpeechSegment>,
        characters: List<SpeakerCharacter>,
        rules: List<SpeakerMatchRule>,
        fallbackRoles: Set<SpeechRoleType> = emptySet(),
    ): List<ChapterSpeechSegment> {
        if (characters.isEmpty() && fallbackRoles.isEmpty()) return segments
        val byId = characters.associateBy { it.id }
        val turns = turns(paragraphs)
        val decisions = attribution(characters, rules).resolve(paragraphs.map { it.text }, turns)
        val matches = turns.indices.filter { decisions[it].speaker != null || roleOf(decisions[it].kind) in fallbackRoles }
            .groupBy { paragraphs[turns[it].line].index }
        return segments.flatMap { unit ->
            val indexes = matches[unit.paragraphIndex]
            if (indexes == null || unit.userLocked || unit.characterId != null ||
                unit.roleType != SpeechRoleType.Narrator) return@flatMap listOf(unit)
            fun slice(start: Int, end: Int) = unit.copy(
                id = SpeechIdentity.segmentId(unit.analysisId, unit.paragraphIndex, start, end),
                start = start,
                end = end,
                chapterPosition = unit.chapterPosition + start - unit.start,
                text = unit.text.substring(start - unit.start, end - unit.start),
            )
            buildList {
                var cursor = unit.start
                for (i in indexes) {
                    val turn = turns[i]
                    if (turn.start < cursor || turn.end > unit.end) continue
                    if (cursor < turn.start) add(slice(cursor, turn.start))
                    add(slice(turn.start, turn.end).withDecision(decisions[i], byId))
                    cursor = turn.end
                }
                if (cursor < unit.end) add(slice(cursor, unit.end))
            }
        }
    }
}
