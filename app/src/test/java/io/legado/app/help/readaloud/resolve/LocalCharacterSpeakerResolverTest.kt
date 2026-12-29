package io.legado.app.help.readaloud.resolve

import io.legado.app.domain.model.readaloud.CanonicalSpeechParagraph
import io.legado.app.domain.model.readaloud.ChapterSpeechSegment
import io.legado.app.domain.model.readaloud.SpeakerCharacter
import io.legado.app.domain.model.readaloud.SpeechResolutionSource
import io.legado.app.domain.model.readaloud.SpeechRoleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalCharacterSpeakerResolverTest {
    private val cast = listOf("秦轩", "石毅", "吴行之", "陈离", "魂明境长老", "三长老").map { character(it, it) }

    private fun speakers(text: String): List<String?> {
        var offset = 0
        val paragraphs = text.lines().mapIndexed { i, line ->
            CanonicalSpeechParagraph(i, line, offset).also { offset += line.length + 1 }
        }.filter { it.text.isNotBlank() }
        val segments = io.legado.app.help.readaloud.segment.RuleBasedSpeechSegmenter.segment(paragraphs)
            .filter { it.roleType == SpeechRoleType.Character || it.roleType == SpeechRoleType.Thought }
            .map { draft ->
                dialogue(paragraphs.first { it.index == draft.paragraphIndex }, draft.text)
                    .copy(start = draft.start, end = draft.end, roleType = draft.roleType)
            }
        return LocalCharacterSpeakerResolver.resolve(paragraphs, segments, cast).map { it.characterId }
    }

    @Test fun quantifiedSubjectsNeedAnImmediateSpeechVerb() {
        val cases = listOf(
            "一位魂明境长老笑道：“开始吧。”" to "魂明境长老",
            "这时一位秦轩说道：“出发。”" to "秦轩",
            "对面那位石毅答道：“等一下。”" to "石毅",
            "那边的几位魂明境长老问道：“何时？”" to "魂明境长老",
            "“好。”另一名石毅答道。" to "石毅",
            "那位秦轩，石毅说道：“人来了。”" to "石毅",
            "那位秦轩，他问道：“来吗？”" to null,
            "秦轩对那位石毅说：“走吧。”" to "秦轩",
            "说起那位秦轩说道：“走吧。”" to null,
            "关于一位秦轩说道：“走吧。”" to null,
            "提到另一位秦轩说道：“走吧。”" to null,
            "一位十三长老说道：“走吧。”" to null,
            "那位秦轩点头：“好。”" to null,
            "那位秦轩心想：“还早。”" to null,
        )
        for ((source, expected) in cases) assertEquals(source, listOf(expected), speakers(source))
    }

    @Test fun usesBookLocalAliasesAcrossGenresAndRejectsQuantifiedListeners() {
        for (alias in listOf("值班护士", "边关守将", "列车长", "领航员", "执勤警员")) {
            val role = character("local", "本书人物", aliases = listOf(alias))
            fun speaker(text: String) = LocalCharacterSpeakerResolver.preview(
                text, listOf(role), emptyList(), emptySet(),
            ).rows.single().second.speaker
            for (prefix in listOf("一位", "另一名", "那边的几位", "这时一名", "那位")) {
                val subject = prefix + alias
                assertEquals("local", speaker("${subject}问道：“准备好了吗？”"))
                assertNull(speaker("他对${subject}说道：“到了。”"))
                assertNull(speaker("说起$subject，他说道：“到了。”"))
            }
        }
    }

    @Test fun inscriptionsAndInlineEmphasisKeepUnmarkedRepliesIntact() {
        val references = listOf(
            "他看见了牌位。\n「高天上圣大慈仁者明光大天尊玄穹高启明仙帝」",
            "灵位上的“高天上圣大慈仁者明光大天尊玄穹高启明仙帝”已经褪色。",
            "他看着牌位，心里默念：「高天，上圣，大慈，仁者，明光大天尊，玄穹高」",
            "他对“以退为进”的说法深信不疑。",
            "文中将「登高望远之意」单独标出。",
            "车站的告示牌。\n“本次列车将改由东站台出发”",
            "她走近那块纪念碑。\n她默读：“江河，星辰，山川，四季”",
            "他用“供需平衡”概括市场变化。",
        )
        for (source in references) assertEquals(source, emptyList<String>(), speakers(source))
        for (source in listOf("“嗯。”", "“好！”", "“参见仙帝！”", "牌位。\n“别动！”", "“走吧”他说道。", "他对着碑文说道：“参见仙帝！”")) {
            assertEquals(source, 1, speakers(source).size)
        }
        assertEquals(2, speakers("“嗯。”“好！”").size)
        assertEquals(1, speakers("他望着纪念碑。\n“我以后一定会回来的。”").size)
        assertEquals(1, speakers("他看着告示牌说：“今天我们一起去听音乐会”").size)
        assertEquals(1, speakers("他望着纪念碑。\n“我以后一定会回来这里看你”他说道。").size)
    }

    @Test fun chapterAttribution() {
        val cases = listOf(
            "秦轩说：“走吧！”石毅答道：“好。”“砰！”" to listOf("秦轩", "石毅", null),
            "秦轩对众人说：“稍等！”" to listOf("秦轩"),
            "大家看向秦轩，秦轩开口道：“出发！”" to listOf("秦轩"),
            "众人齐声答道：“遵命！”" to listOf(null),
            "“原来如此。”秦轩心中暗道。" to listOf("秦轩"),
            "“别出声。”石毅在心里想道。" to listOf("石毅"),
            "秦轩和石毅异口同声道：“好！”" to listOf(null),
            "秦轩问道：“去哪？”石毅答道：“城里。”陈离问道：“几时？”“明早。”" to
                listOf("秦轩", "石毅", "陈离", null),
            "秦轩问道：“去哪？”\n石毅答道：“城里。”\n\n“何时？”" to listOf("秦轩", "石毅", null),
            "秦轩说：“第一句。\n第二句。\n第三句。”" to listOf("秦轩", "秦轩", "秦轩"),
            "秦轩说：“第一句。\n第二句。”" to listOf("秦轩", "秦轩"),
            "秦轩说道：“我看见石毅。”\n“秦轩，你好。”" to listOf("秦轩", null),
            "“走吧。”秦轩说道。石毅问道：“去哪？”" to listOf("秦轩", "石毅"),
            "听到陈离的话语，秦轩苦笑：“走吧。”" to listOf("秦轩"),
            "秦轩看着吴行之，吴行之说道：“走吧。”" to listOf("吴行之"),
            "“好”石毅答道。" to listOf("石毅"),
            "秦轩问道：“去哪？”\n石毅心想：“不好。”\n“真的吗？”" to listOf("秦轩", "石毅", null),
            "秦轩对着吴行之问道：“到了吗？”" to listOf("秦轩"),
            "对着吴行之问道：“到了吗？”" to listOf(null),
            "听到陈离的话语，秦轩苦笑道：“走吧。”" to listOf("秦轩"),
            "“秦轩，你来了！”“怎么了？”" to listOf(null, null),
            "“走吧。”过了好一会儿，石毅才抬眸，缓缓开口道。" to listOf("石毅"),
            "“走吧。”\n石毅低声道。" to listOf("石毅"),
            "“走吧。”这时，秦轩的声音从房门响起。" to listOf("秦轩"),
            "秦轩问道：  「走吗？」" to listOf("秦轩"),
            "秦轩问道：\n「走吗？」" to listOf("秦轩"),
            "秦轩问道：“去哪？”石毅答道：“城里。”『何时？』“明早。”" to
                listOf("秦轩", "石毅", "秦轩", "石毅"),
            "秦轩问道：“去哪？”\n石毅答道：“城里。”\n“何时？”\n“明早。”\n“还有谁？”" to
                listOf("秦轩", "石毅", "秦轩", "石毅", null),
            "秦轩问道：“去哪？”\n石毅答道：“城里。”\n***\n“何时？”" to listOf("秦轩", "石毅", null),
            "秦轩说道：“走吧。”众人齐声喊道：“好！”" to listOf("秦轩", null),
            "“冷吗？”\n秦轩答道：“还好。”" to listOf(null, "秦轩"),
            "“其实。”石毅清了下嗓子，开口说道：“我要下山。”" to listOf("石毅", "石毅"),
            "“不过，”秦轩接着说：“先等一等。”" to listOf("秦轩", "秦轩"),
            "“不服气？”秦轩笑道：“你宗？呸！”" to listOf(null, "秦轩"),
            "“说完了。”说完，她看向秦轩：“走吧。”" to listOf(null, null),
            "秦轩说：“走！”石毅说：“好！”“轰隆隆！！！”" to listOf("秦轩", "石毅", null),
        )
        cases.forEach { (text, expected) -> assertEquals(text, expected, speakers(text)) }
    }

    @Test fun onlyLongUninterruptedMonologuesContinue() {
        val line = "“${"这一段是关于山中往事的讲解。".repeat(6)}”"
        val lecture = "石毅说道：" + List(32) { line }.joinToString("\n")
        assertEquals(List(32) { "石毅" }, speakers(lecture))
        assertEquals(listOf("石毅", null), speakers("石毅说道：$line\n“真的吗？”"))
        assertEquals(listOf("石毅", null), speakers("石毅说道：$line\n\n$line"))
    }

    @Test fun voiceCueNeedsUniqueMatchingGenderAndAge() {
        val people = listOf(
            character("石毅", "石毅").copy(voiceAgeBand = "男性老年"),
            character("秦轩", "秦轩").copy(voiceGender = "male", voiceAgeBand = "young_adult"),
        )
        fun speaker(text: String, cast: List<SpeakerCharacter> = people) =
            LocalCharacterSpeakerResolver.preview(text, cast, emptyList(), emptySet()).rows.single().second.speaker
        assertEquals("石毅", speaker("苍老的男声响起：“走吧。”"))
        assertEquals("秦轩", speaker("“等等。”年轻的男声响起。"))
        assertNull(speaker("男声响起：“等等。”"))
        assertNull(speaker("年轻的男声响起：“等等。”", people + people.last().copy(id = "第三人")))
    }

    @Test fun exclusionsSurviveImportAndContinueToTheNextRule() {
        val json = """{"matchRules":[{"character":"陈离","pattern":"陈离","notPattern":"听到陈离|对着陈离"},{"character":"秦轩","pattern":"秦轩"}]}"""
        val rules = SpeakerMatchRules.parse(json)
        assertEquals(rules, SpeakerMatchRules.parse(SpeakerMatchRules.serialize(rules)))
        val report = LocalCharacterSpeakerResolver.preview(
            "听到陈离的话，秦轩说：“好！”\n陈离点头：“走吧！”", cast, rules, emptySet()
        )
        assertEquals(listOf("秦轩", "陈离"), report.rows.map { it.second.speaker })
        assertEquals(listOf(1, 0), report.rows.map { it.second.ruleIndex })
        assertEquals(true, runCatching { SpeakerMatchRules.parse(json.replace("听到陈离|对着陈离", "[")) }.isFailure)
    }

    @Test fun specialVoicesWorkWithoutCharactersAndPreserveWholeUnitOffsets() {
        val text = "众人齐声答道：“遵命！”他心想：“不妙。”“谁？”"
        val p = CanonicalSpeechParagraph(4, text, 50)
        val unit = dialogue(p, text).copy(roleType = SpeechRoleType.Narrator, chapterPosition = 50)
        val roles = setOf(SpeechRoleType.Character, SpeechRoleType.Crowd, SpeechRoleType.Thought)
        val result = LocalCharacterSpeakerResolver.wholeUnits(listOf(p), listOf(unit), emptyList(), emptyList(), roles)
        assertEquals(text, result.joinToString("") { it.text })
        assertEquals(listOf(SpeechRoleType.Crowd, SpeechRoleType.Thought, SpeechRoleType.Character),
            result.filter { it.roleType != SpeechRoleType.Narrator }.map { it.roleType })
        result.forEach { assertEquals(50 + it.start, it.chapterPosition) }
        assertEquals(listOf(unit), LocalCharacterSpeakerResolver.wholeUnits(
            listOf(p), listOf(unit), emptyList(), emptyList()
        ))
    }

    @Test fun groupAndThoughtAreRecognizedFromFollowingNarration() {
        val p = paragraph("“等等！”众人齐声喊道。“走错了。”他暗道。")
        val turns = listOf(dialogue(p, "“等等！”"), dialogue(p, "“走错了。”"))
        val result = LocalCharacterSpeakerResolver.resolve(listOf(p), turns, emptyList())
        assertEquals(listOf(SpeechRoleType.Crowd, SpeechRoleType.Thought), result.map { it.roleType })
        assertEquals(listOf(null, null), result.map { it.characterId })
    }

    @Test fun rulesCannotChangeLockedSpeakersOrUseDialogueAsNarration() {
        val p = paragraph("秦轩说道：“石毅，你好！”“你好！”")
        val locked = dialogue(p, "“石毅，你好！”").copy(userLocked = true, characterId = "陈离")
        val second = dialogue(p, "“你好！”")
        val rules = listOf(SpeakerMatchRule("吴行之", "秦轩|石毅"))
        assertEquals(
            listOf(locked, second),
            LocalCharacterSpeakerResolver.resolve(listOf(p), listOf(locked, second), cast, rules)
        )
    }

    @Test fun wholeParagraphSlicesKeepOffsetsAndManualAssignments() {
        val text = "秦轩对吴行之问道：“往哪走？”天色渐暗。"
        val p = CanonicalSpeechParagraph(7, text, 123)
        val unit = dialogue(p, text).copy(roleType = SpeechRoleType.Narrator, chapterPosition = 123)
        val result = LocalCharacterSpeakerResolver.wholeUnits(listOf(p), listOf(unit), cast, emptyList())
        assertEquals(text, result.joinToString("") { it.text })
        assertEquals(listOf(null, "秦轩", null), result.map { it.characterId })
        result.forEach {
            assertEquals(123 + it.start, it.chapterPosition)
            assertEquals(text.substring(it.start, it.end), it.text)
        }
        val locked = unit.copy(userLocked = true, characterId = "吴行之")
        assertEquals(listOf(locked), LocalCharacterSpeakerResolver.wholeUnits(
            listOf(p), listOf(locked), cast, emptyList()
        ))
        assertEquals(listOf(unit), LocalCharacterSpeakerResolver.wholeUnits(
            listOf(p), listOf(unit), listOf(character("吴行之", "吴行之")), emptyList()
        ))
    }

    @Test fun previewUsesOrderedRulesAndExcludesQuotedNames() {
        val rules = listOf(
            SpeakerMatchRule("陈离", "石毅", enabled = false),
            SpeakerMatchRule("秦轩", "石毅"),
            SpeakerMatchRule("吴行之", "石毅"),
            SpeakerMatchRule("陈离", "转身", afterDialogue = true),
        )
        val result = LocalCharacterSpeakerResolver.preview(
            "石毅说道：“石毅来了。”\n“知道了。”\n他转身离开。", cast, rules, setOf("秦轩")
        )
        assertEquals(listOf("秦轩", "陈离"), result.rows.map { it.second.speaker })
        assertEquals(mapOf(1 to 1, 2 to 0, 3 to 1), result.ruleHits)
        assertEquals(listOf("石毅", "转身"), result.rows.map { it.second.evidence })
        assertEquals(1, result.voiced)
        assertEquals(2, result.assigned)
    }

    @Test fun bookOverridesPreserveLegacyDefaultsAndExplicitEmptyLists() {
        val settings = io.legado.app.domain.model.settings.ReadAloudSettings(
            speakerMatchRulesJson = """[{"character":"张三","pattern":"小张"}]"""
        )
        val rules = List(501) { SpeakerMatchRule("李四", "小李$it") }
        val json = SpeakerMatchRules.serialize(rules)
        val saved = settings.withSpeakerRules("A", json).withSpeakerRules("B", "[]")
        assertEquals(json, saved.speakerRulesFor("A"))
        assertEquals("[]", saved.speakerRulesFor("B"))
        assertEquals(settings.speakerMatchRulesJson, saved.speakerRulesFor("C"))
        assertEquals(rules, SpeakerMatchRules.parse("""{"characters":{},"matchRules":$json}"""))
    }

    @Test fun `custom rules match actions and aliases and survive JSON export`() {
        val p = paragraph("小张握紧拳头：“不答应！”")
        val rules = SpeakerMatchRules.parse("[{\"character\":\"张三\",\"pattern\":\"小张.*\"}]")
        assertEquals(rules, SpeakerMatchRules.parse(SpeakerMatchRules.serialize(rules)))
        val result = LocalCharacterSpeakerResolver.resolve(listOf(p), listOf(dialogue(p, "“不答应！”")), listOf(character("zhang", "张三")), rules)
        assertEquals("zhang", result.single().characterId)
        val disabled = LocalCharacterSpeakerResolver.resolve(listOf(p), listOf(dialogue(p, "“不答应！”")), listOf(character("zhang", "张三")), rules.map { it.copy(enabled = false) })
        assertNull(disabled.single().characterId)
    }

    @Test fun `invalid imports cannot overwrite saved rules`() {
        for (json in listOf("{}", "[null]", "[{\"character\":\"张三\",\"pattern\":\"[\"}]")) {
            org.junit.Assert.assertTrue(runCatching { SpeakerMatchRules.parse(json) }.isFailure)
        }
    }

    @Test
    fun `resolves explicit speaker before quote`() {
        val paragraph = paragraph("张三说：“你好！”")
        val result = resolve(
            paragraph = paragraph,
            segment = dialogue(paragraph, "“你好！”"),
            characters = listOf(character("zhang", "张三")),
        )

        assertEquals("zhang", result.characterId)
        assertEquals("张三", result.characterName)
        assertEquals(SpeechResolutionSource.Local, result.source)
    }

    @Test
    fun `resolves alias after quote`() {
        val paragraph = paragraph("“别动！”老李喝道。")
        val result = resolve(
            paragraph = paragraph,
            segment = dialogue(paragraph, "“别动！”"),
            characters = listOf(character("li", "李四", listOf("老李"))),
        )

        assertEquals("li", result.characterId)
    }

    @Test
    fun `keeps ambiguous alias unresolved`() {
        val paragraph = paragraph("阿青说：“走吧！”")
        val result = resolve(
            paragraph = paragraph,
            segment = dialogue(paragraph, "“走吧！”"),
            characters = listOf(
                character("a", "张青", listOf("阿青")),
                character("b", "李青", listOf("阿青")),
            ),
        )

        assertNull(result.characterId)
    }

    @Test
    fun `does not match alias embedded in longer name`() {
        val paragraph = paragraph("王小明说：“你好！”")
        val result = resolve(
            paragraph = paragraph,
            segment = dialogue(paragraph, "“你好！”"),
            characters = listOf(character("ming", "小明")),
        )

        assertNull(result.characterId)
    }

    private fun resolve(
        paragraph: CanonicalSpeechParagraph,
        segment: ChapterSpeechSegment,
        characters: List<SpeakerCharacter>,
    ): ChapterSpeechSegment = LocalCharacterSpeakerResolver.resolve(
        paragraphs = listOf(paragraph),
        segments = listOf(segment),
        characters = characters,
    ).single()

    private fun paragraph(text: String) = CanonicalSpeechParagraph(0, text, 0)

    private fun dialogue(
        paragraph: CanonicalSpeechParagraph,
        text: String,
    ): ChapterSpeechSegment {
        val start = paragraph.text.indexOf(text)
        return ChapterSpeechSegment(
            id = "segment",
            analysisId = "analysis",
            bookUrl = "book",
            chapterIndex = 0,
            paragraphIndex = paragraph.index,
            start = start,
            end = start + text.length,
            chapterPosition = start,
            text = text,
            roleType = SpeechRoleType.Character,
            source = SpeechResolutionSource.Rule,
        )
    }

    private fun character(
        id: String,
        name: String,
        aliases: List<String> = emptyList(),
    ) = SpeakerCharacter(id = id, name = name, aliases = aliases)
}
