package io.legado.app.help.readaloud.cast

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.legado.app.data.entities.ChapterRoleAssignment
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.SpeechVoiceSelection
import io.legado.app.feature.reader.core.cast.CastMarkers
import io.legado.app.help.readaloud.segment.DialogueCues

/** An assignment to a pool has no character record. Keep its identity separate from real names. */
internal enum class ExtraCast(val id: String, val label: String) {
    Passerby("cast:extra:passerby", "路人"),
    Crowd("cast:extra:crowd", "群杂");

    companion object {
        fun fromId(value: String): ExtraCast? = entries.firstOrNull { it.id == value }
    }
}

/** Use one stable enabled member per pool throughout a chapter, without creating character rows. */
internal fun extraVoiceSelections(
    assignments: List<ChapterRoleAssignment>,
    voices: Map<String, ReadAloudVoice>,
    membership: Map<String, Set<String>>,
    unknown: ReadAloudVoice?,
    crowd: ReadAloudVoice?,
    narrator: ReadAloudVoice?,
): Map<Int, SpeechVoiceSelection> {
    val byPool = mutableMapOf<String, ReadAloudVoice>()
    for (voice in voices.values) {
        for (pool in membership[voice.id].orEmpty()) byPool.putIfAbsent(pool, voice)
    }
    return buildMap {
        for (row in assignments) {
            val extra = ExtraCast.fromId(row.characterId) ?: continue
            val order = listOfNotNull(
                byPool[row.voicePoolLabel], crowd.takeIf { extra == ExtraCast.Crowd }, unknown, narrator,
            ).distinctBy { it.id }
            put(row.quoteOrdinal, SpeechVoiceSelection(order.firstOrNull(), order.drop(1)))
        }
    }
}

internal data class CastAnswer(
    val i: Int,
    val name: String,
    val pool: String,
    val extra: ExtraCast? = null,
)

/** Conflicting rows for a single quote cannot turn a rejected named guess into a group. */
internal fun parseCastAnswers(
    items: JsonArray,
    pools: List<String>,
    knownNames: Set<String> = emptySet(),
): List<CastAnswer> {
    val answers = mutableMapOf<Int, CastAnswer?>()
    for (element in items) {
        val item = element.asJsonObject
        val index = item.get("i")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.asString?.toIntOrNull()?.takeIf { it >= 0 } ?: continue
        answers[index] = if (index in answers) null else parseCastAnswer(item, index, pools)
    }
    return answers.values.filterNotNull().map { answer ->
        if (answer.extra != null || answer.name in knownNames) return@map answer
        when (DialogueCues.describeSpeaker(answer.name)) {
            DialogueCues.Description.Collective -> CastAnswer(answer.i, "", "", ExtraCast.Crowd)
            DialogueCues.Description.Individual ->
                CastAnswer(answer.i, "", answer.pool.takeIf { it in pools }.orEmpty(), ExtraCast.Passerby)
            null -> answer
        }
    }
}

/** Validate named confidence before handling descriptive labels or explicit groups. */
private fun parseCastAnswer(item: JsonObject, index: Int, pools: List<String>): CastAnswer? {
    val score = item.get("confidence")?.let {
        if (!it.isJsonPrimitive || !it.asJsonPrimitive.isNumber || it.asDouble !in 0.0..1.0) return null
        it.asDouble
    }
    val name = item.get("name")?.takeUnless { it.isJsonNull }?.let {
        if (!it.isJsonPrimitive || !it.asJsonPrimitive.isString) return null
        it.asString.trim()
    }.orEmpty()
    val pool = item.get("pool")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
    if (name.isNotBlank()) {
        if (score != null && score < 0.6) return null
        return CastAnswer(index, name, pool)
    }
    if (item.get("name")?.isJsonNull != true) return null
    val group = item.get("group")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
        ?.asString ?: return null
    if (score == null || score < 0.4) return null
    return when (group) {
        "crowd" -> CastAnswer(index, "", "", ExtraCast.Crowd)
        "passerby_unknown" -> CastAnswer(index, "", "", ExtraCast.Passerby)
        in pools -> CastAnswer(index, "", group, ExtraCast.Passerby)
        else -> null
    }
}

/** Filter after counting the original anchors so existing capsules and manual edits stay aligned. */
internal fun castDialogueAnchors(
    paragraphs: List<String>,
    assigned: Set<Int>,
    thoughts: MutableSet<Int>,
): List<List<Pair<Int, Int>>> {
    val tracker = CastMarkers.CastQuoteTracker()
    return paragraphs.mapIndexed { index, paragraph ->
        val base = tracker.fedCharacters
        val hits = mutableListOf<Pair<Int, Int>>()
        for ((pos, ch) in paragraph.withIndex()) {
            if (tracker.feed(ch) && tracker.lastCastOrdinal !in assigned) {
                val ordinal = tracker.lastCastOrdinal
                hits += ordinal to pos
                if (ch in CastMarkers.SingleQuoteOpens) thoughts += ordinal
            }
            val span = tracker.lastClosedSpan ?: continue
            val start = span.start - base
            if (start < 0 || hits.lastOrNull()?.first != span.ordinal) continue
            val quote = paragraph.substring(start, pos + 1)
            val reference = DialogueCues.isReference(
                paragraph, start, pos + 1, paragraphs.getOrNull(index - 1), paragraphs.getOrNull(index + 1),
            )
            if (DialogueCues.isSound(quote) || reference) {
                hits.removeAt(hits.lastIndex)
                thoughts.remove(span.ordinal)
            } else if (DialogueCues.isThought(quote) ||
                DialogueCues.thoughtCue.containsMatchIn(paragraph.substring(maxOf(0, start - 32), start))) {
                thoughts += span.ordinal
            }
        }
        hits
    }
}
