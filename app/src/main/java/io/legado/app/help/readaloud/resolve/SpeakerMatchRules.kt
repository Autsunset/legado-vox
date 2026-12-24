package io.legado.app.help.readaloud.resolve

import com.google.gson.Gson
import com.google.gson.JsonParser
import io.legado.app.domain.model.settings.ReadAloudSettings

data class SpeakerMatchRule(
    val character: String = "",
    val pattern: String = "",
    val afterDialogue: Boolean = false,
    val enabled: Boolean = true,
    val notPattern: String? = null,
) {
    @Transient private var compiled: DialoguePattern? = null

    fun regex(): Regex = compiledPattern().regex

    internal fun compiledPattern(): DialoguePattern {
        require(!character.isNullOrBlank()) { "请填写目标角色 character" }
        require(!pattern.isNullOrBlank() && pattern.length <= 512) { "正则 pattern 需为 1–512 字符" }
        return compiled ?: DialoguePattern(pattern, notPattern).also { compiled = it }
    }
}

// An explicit empty list disables inherited rules for this book.
fun ReadAloudSettings.speakerRulesFor(bookUrl: String): String =
    runCatching {
        JsonParser.parseString(bookSpeakerRulesJson).asJsonObject.get(bookUrl)?.asString
    }.getOrNull() ?: speakerMatchRulesJson

fun ReadAloudSettings.withSpeakerRules(bookUrl: String, json: String): ReadAloudSettings {
    val books = JsonParser.parseString(bookSpeakerRulesJson).asJsonObject
    books.addProperty(bookUrl, json)
    return copy(bookSpeakerRulesJson = books.toString())
}

object SpeakerMatchRules {
    const val MAX_RULES = 1000
    private val gson = Gson()

    fun parse(json: String): List<SpeakerMatchRule> {
        require(json.length <= 1_000_000) { "规则文件过大" }
        val root = JsonParser.parseString(json)
        val array = if (root.isJsonArray) root.asJsonArray else {
            require(root.isJsonObject && root.asJsonObject.has("matchRules")) { "规则需为 JSON 数组或包含 matchRules 的对象" }
            root.asJsonObject.getAsJsonArray("matchRules")
        }
        require(array.size() <= MAX_RULES) { "规则最多 $MAX_RULES 条" }
        return array.map { element ->
            require(element.isJsonObject) { "规则必须是对象" }
            val rule = gson.fromJson(element, SpeakerMatchRule::class.java)
            rule.regex()
            rule
        }
    }

    fun parseOrEmpty(json: String): List<SpeakerMatchRule> = runCatching { parse(json) }.getOrDefault(emptyList())
    fun serialize(rules: List<SpeakerMatchRule>): String = gson.toJson(rules).also {
        require(it.toByteArray().size <= 1_000_000) { "规则文件过大" }
    }
}
