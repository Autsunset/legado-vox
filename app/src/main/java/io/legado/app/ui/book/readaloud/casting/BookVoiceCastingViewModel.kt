package io.legado.app.ui.book.readaloud.casting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.R
import io.legado.app.data.entities.BookCharacterProfile
import io.legado.app.domain.gateway.BookKnowledgeGateway
import io.legado.app.domain.gateway.ReadAloudVoiceGateway
import io.legado.app.domain.gateway.ReadStyleGateway
import io.legado.app.domain.model.readaloud.BookVoiceBinding
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.CharacterPerformanceProfile
import io.legado.app.domain.usecase.BuildSpeechPlanUseCase
import io.legado.app.domain.usecase.toPerformanceProfile
import io.legado.app.domain.usecase.toSpeakerCharacter
import io.legado.app.help.readaloud.cast.BookCastStore
import io.legado.app.help.readaloud.cast.VoicePoolStore
import io.legado.app.help.readaloud.resolve.DialogueKind
import io.legado.app.help.readaloud.resolve.LocalCharacterSpeakerResolver
import io.legado.app.help.readaloud.resolve.SpeakerMatchRules
import io.legado.app.help.readaloud.resolve.SpeakerPreview
import io.legado.app.help.readaloud.resolve.speakerRulesFor
import io.legado.app.help.readaloud.resolve.withSpeakerRules
import io.legado.app.ui.book.knowledge.deleteCharacterAvatar
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx

class BookVoiceCastingViewModel(
    private val bookUrl: String,
    private val bookKnowledgeGateway: BookKnowledgeGateway,
    private val voiceGateway: ReadAloudVoiceGateway,
    private val settingsGateway: io.legado.app.domain.gateway.ReadAloudSettingsGateway,
    /** 只为拿排版配置名列表：角色气泡弹层里「应用排版」那一节与高亮规则用同一份候选。 */
    private val styleGateway: ReadStyleGateway,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BookVoiceCastingUiState(bookUrl = bookUrl))
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<BookVoiceCastingEffect>(extraBufferCapacity = 8)
    val effects = _effects.asSharedFlow()

    private var profiles: List<BookCharacterProfile> = emptyList()
    private var castRows: Map<String, BookCastStore.BookCharacterRow> = emptyMap()
    /** 只有角色行、没有可用档案的那批：见 [castingSources]。 */
    private var orphanRows: List<BookCastStore.BookCharacterRow> = emptyList()
    private var voices: List<ReadAloudVoice> = emptyList()
    private var bindings: List<BookVoiceBinding> = emptyList()

    /** 音色 → 引擎显示名，进页面/刷新时取一次，给旁白的音色候选当副标题。 */
    private var engineNames: Map<String, String> = emptyMap()
    private var loadJob: Job? = null

    init {
        load()
    }

    fun onIntent(intent: BookVoiceCastingIntent) {
        when (intent) {
            is BookVoiceCastingIntent.SearchCharacters -> _uiState.update { it.copy(characterQuery = intent.query) }
            BookVoiceCastingIntent.ToggleCharacters -> _uiState.update { it.copy(charactersExpanded = !it.charactersExpanded) }
            BookVoiceCastingIntent.OpenRules -> openRules(settingsGateway.currentSettings.speakerRulesFor(bookUrl))
            BookVoiceCastingIntent.ToggleJson -> editRules { editor ->
                if (editor.raw == null) editor.copy(raw = SpeakerMatchRules.serialize(editor.rules))
                else RulesEditorUi(SpeakerMatchRules.parse(editor.raw).toImmutableList())
            }
            BookVoiceCastingIntent.PreviewRules -> previewRules()
            BookVoiceCastingIntent.ApplyRule -> applyRule(delete = false)
            BookVoiceCastingIntent.DeleteRule -> applyRule(delete = true)
            BookVoiceCastingIntent.DismissRules -> _uiState.update { it.copy(rulesEditor = null) }
            is BookVoiceCastingIntent.EditRuleList -> _uiState.update { it.copy(rulesEditor = intent.editor, rulesError = "") }
            BookVoiceCastingIntent.SaveRules -> saveRules()
            BookVoiceCastingIntent.ImportRules -> _effects.tryEmit(BookVoiceCastingEffect.OpenRulesImportPicker)
            BookVoiceCastingIntent.ExportRules -> _effects.tryEmit(BookVoiceCastingEffect.OpenRulesExportPicker)
            is BookVoiceCastingIntent.ImportRulesFile -> importRules(intent.uri)
            is BookVoiceCastingIntent.ExportRulesFile -> exportRules(intent.uri)
            BookVoiceCastingIntent.Refresh -> load()
            is BookVoiceCastingIntent.SetSpecialVoice -> setSpecialVoice(intent.subject, intent.voiceId)
            is BookVoiceCastingIntent.SaveCharacterOrder -> saveCharacterOrder(intent.characterIds)
            is BookVoiceCastingIntent.SetAvatar -> setAvatar(intent.characterId, intent.avatarUri)
        }
    }

    private fun openRules(json: String) {
        val editor = runCatching { RulesEditorUi(SpeakerMatchRules.parse(json).toImmutableList()) }
            .getOrElse { RulesEditorUi(raw = json) }
        _uiState.update { it.copy(rulesEditor = editor, rulesError = "") }
    }

    private fun editRules(transform: (RulesEditorUi) -> RulesEditorUi) {
        val editor = _uiState.value.rulesEditor ?: return
        try {
            val next = transform(editor)
            _uiState.update { it.copy(rulesEditor = next, rulesError = "") }
        } catch (e: Exception) {
            _uiState.update { it.copy(rulesError = e.message ?: "规则无效") }
        }
    }

    private fun applyRule(delete: Boolean) = editRules { editor ->
        val index = editor.editing ?: return@editRules editor
        val rules = editor.rules.toMutableList()
        if (delete) {
            rules.removeAt(index)
        } else {
            val rule = editor.draft.copy(character = editor.draft.character.trim())
            rule.regex()
            if (index == rules.size) rules.add(rule) else rules[index] = rule
        }
        editor.copy(rules = rules.toImmutableList(), editing = null)
    }

    private fun previewRules() = viewModelScope.launch {
        val state = _uiState.value
        val editor = state.rulesEditor ?: return@launch
        val text = editor.sample ?: return@launch
        if (editor.previewRunning || text.isBlank()) return@launch
        val running = editor.copy(previewRunning = true, preview = "")
        _uiState.update { it.copy(rulesEditor = running, rulesError = "") }
        val cast = profiles
        val currentVoices = voices
        val currentBindings = bindings
        try {
            val report = withContext(Dispatchers.Default) {
                val rules = editor.raw?.let(SpeakerMatchRules::parse) ?: editor.rules
                val characters = cast.map { it.toSpeakerCharacter() }
                val book = BuildSpeechPlanUseCase.BookVoices(
                    currentVoices.filter { it.available && it.enabled && !it.excluded }.associateBy { it.id },
                    currentBindings.associateBy { it.subjectType to it.subjectId },
                )
                val voiced = characters.filter { book.voice(BookVoiceBinding.SUBJECT_CHARACTER, it.id) != null }
                    .mapTo(mutableSetOf()) { it.id }
                LocalCharacterSpeakerResolver.preview(text, characters, rules, voiced).display(
                    characters.associate { it.id to it.name }, cast.associate { it.id to it.toPerformanceProfile() }, book,
                )
            }
            _uiState.update {
                if (it.rulesEditor === running) it.copy(rulesEditor = editor.copy(preview = report)) else it
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update {
                if (it.rulesEditor === running) it.copy(rulesEditor = editor, rulesError = e.message.orEmpty()) else it
            }
        }
    }

    private fun SpeakerPreview.display(
        names: Map<String, String>,
        performances: Map<String, CharacterPerformanceProfile>,
        book: BuildSpeechPlanUseCase.BookVoices,
    ): String = buildString {
        if (rows.isEmpty()) return appCtx.getString(R.string.speaker_preview_empty)
        appendLine(appCtx.getString(R.string.speaker_preview_summary, assigned, rows.size, rows.size - assigned, voiced, coverage))
        if (ruleHits.isNotEmpty()) {
            appendLine(appCtx.getString(R.string.speaker_preview_hits))
            appendLine(ruleHits.entries.joinToString("  ") { (i, count) -> "#${i + 1} × $count" })
        }
        for ((turn, match) in rows) {
            appendLine()
            appendLine(turn.text)
            append(names[match.speaker] ?: appCtx.getString(R.string.speaker_preview_unknown))
            when (match.kind) {
                DialogueKind.Crowd -> append(" · " + appCtx.getString(R.string.casting_crowd))
                DialogueKind.Thought -> append(" · " + appCtx.getString(R.string.casting_thought))
                DialogueKind.Ordinary -> Unit
            }
            val voice = book.dialogueSelection(
                LocalCharacterSpeakerResolver.roleOf(match.kind), match.speaker, performances[match.speaker],
            ).voice
            if (voice != null) append(" → " + voice.displayName)
            val source = when {
                match.ruleIndex != null -> "#${match.ruleIndex + 1}"
                match.inferred -> appCtx.getString(R.string.speaker_preview_alternating)
                match.continuation -> appCtx.getString(R.string.speaker_preview_continuation)
                match.speaker != null -> appCtx.getString(R.string.speaker_preview_cue)
                else -> ""
            }
            if (source.isNotEmpty()) append(" · $source")
            if (match.evidence.isNotBlank()) append(" · ${match.evidence}")
            appendLine()
        }
    }

    private fun saveRules() = viewModelScope.launch {
        val editor = _uiState.value.rulesEditor ?: return@launch
        try {
            val json = withContext(Dispatchers.Default) {
                SpeakerMatchRules.serialize(editor.raw?.let(SpeakerMatchRules::parse) ?: editor.rules)
            }
            if (_uiState.value.rulesEditor !== editor) return@launch
            settingsGateway.update { it.withSpeakerRules(bookUrl, json) }
            _uiState.update {
                if (it.rulesEditor === editor) it.copy(rulesEditor = null, rulesError = "") else it
            }
            _effects.tryEmit(BookVoiceCastingEffect.ShowToast("规则已保存，重新开始听书后生效"))
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { _uiState.update { it.copy(rulesError = e.message ?: "规则无效") } }
    }

    private fun importRules(uri: android.net.Uri) = viewModelScope.launch {
        try {
            val editor = _uiState.value.rulesEditor ?: return@launch
            val imported = withContext(Dispatchers.IO) {
                val text = appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = java.io.ByteArrayOutputStream()
                    val block = ByteArray(8192)
                    while (bytes.size() <= 1_000_000) {
                        val n = input.read(block, 0, minOf(block.size, 1_000_001 - bytes.size()))
                        if (n < 0) break
                        bytes.write(block, 0, n)
                    }
                    require(bytes.size() <= 1_000_000) { "规则文件过大" }
                    bytes.toString("UTF-8")
                } ?: error("无法读取文件")
                RulesEditorUi(SpeakerMatchRules.parse(text).toImmutableList())
            }
            // Show imported rules for review; Save is the only operation that replaces preferences.
            _uiState.update {
                if (it.rulesEditor === editor) it.copy(rulesEditor = imported, rulesError = "") else it
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { _effects.tryEmit(BookVoiceCastingEffect.ShowToast("导入失败：${e.message}")) }
    }

    private fun exportRules(uri: android.net.Uri) = viewModelScope.launch {
        try {
            val json = settingsGateway.currentSettings.speakerRulesFor(bookUrl)
            withContext(Dispatchers.IO) {
                appCtx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) } ?: error("无法写入文件")
            }
            _effects.tryEmit(BookVoiceCastingEffect.ShowToast("规则已导出"))
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { _effects.tryEmit(BookVoiceCastingEffect.ShowToast("导出失败：${e.message}")) }
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val (liveProfiles, castRowsById) = withContext(Dispatchers.IO) {
                    // 人物档案与配音角色是同一批人：rowsForBook 会双向补齐缺的那一边
                    // （只有档案的补成角色、只有角色的补出档案），所以先跑它再读列表，
                    // 否则老角色会在这页显示成「还没有人物档案」。
                    val rows = BookCastStore.rowsForBook(bookUrl).associateBy { it.id }
                    engineNames = VoicePoolStore.voiceEngineNames()
                    // 取满 500（与 prune/ensure 那几处同一口径）：DAO 是 `order by updatedAt desc
                    // limit :limit`，要的少了就把最久没动过的角色静默截掉，而每分配一章都可能多建几条。
                    bookKnowledgeGateway.getCharacterProfiles(bookUrl, 500)
                        .filter { it.status == BookCharacterProfile.STATUS_ACTIVE } to rows
                }
                profiles = liveProfiles
                castRows = castRowsById
                orphanRows = castingSources(liveProfiles, castRowsById).second
                combine(
                    voiceGateway.observeVoices(),
                    voiceGateway.observeBindings(bookUrl),
                ) { latestVoices, latestBindings -> latestVoices to latestBindings }
                    .collect { (latestVoices, latestBindings) ->
                        voices = latestVoices
                        bindings = latestBindings
                        publishState()
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update { it.copy(isLoading = false) }
                _effects.tryEmit(
                    BookVoiceCastingEffect.ShowToast(
                        e.localizedMessage ?: appCtx.getString(R.string.load_failed)
                    )
                )
            }
        }
    }

    private fun publishState() {
        val voicesById = voices.associateBy(ReadAloudVoice::id)
        val bindingsBySubject = bindings.associateBy { it.subjectType to it.subjectId }
        val specialItems = listOf(
            specialItem(BookVoiceBinding.SUBJECT_NARRATOR, CastingSubjectKind.Narrator),
            specialItem(BookVoiceBinding.SUBJECT_UNKNOWN, CastingSubjectKind.Unknown),
            specialItem(BookVoiceBinding.SUBJECT_CROWD, CastingSubjectKind.Crowd),
            specialItem(BookVoiceBinding.SUBJECT_THOUGHT, CastingSubjectKind.Thought),
        )
        val characterItems = (
            profiles.map { profile -> castingItem(profile, castRows[profile.id]) } +
                orphanRows.map { row -> castingItem(null, row) }
            ).sortedWith(
            // 拖过排序的（sortOrder > 0）就按用户排的那份走；没排过的排在后面，
            // 其中男女主 / 男女配默认置顶（角色档次 ordinal 小的在前），再按台词数、名字。
            compareBy<VoiceCastingItemUi> { if (it.sortOrder > 0) it.sortOrder else Int.MAX_VALUE }
                .thenBy { castRoleTierOf(it.role).ordinal }
                .thenByDescending { it.lineCount }
                .thenBy { it.name }
        )
        val items = (specialItems + characterItems).map { item ->
            val binding = bindingsBySubject[item.subjectType to item.subjectId]
            val voiceId = if (item.kind == CastingSubjectKind.Character) {
                castRows[item.subjectId]?.voiceId?.ifBlank { null } ?: binding?.voiceId
            } else binding?.voiceId
            val voice = voicesById[voiceId]
            item.copy(
                hasBinding = !voiceId.isNullOrBlank(),
                voiceId = voiceId.orEmpty(),
                voiceName = voice?.displayName.orEmpty(),
                voiceAvailable = voice?.let { it.available && it.enabled && !it.excluded } == true,
            )
        }
        val usedVoices = items.mapTo(mutableSetOf()) { it.voiceId }
        val voiceOptions = voices.map { voice ->
            VoiceOptionUi(
                id = voice.id,
                name = voice.displayName,
                engineType = voice.engineType,
                engineName = engineNames[voice.id] ?: voice.engineId,
                usedInBook = voice.id in usedVoices,
                selectable = voice.available && voice.enabled && !voice.excluded,
            )
        }.sortedWith(
            compareByDescending<VoiceOptionUi> { it.selectable }
                .thenBy { it.engineType }
                .thenBy { it.name.lowercase() }
        )
        _uiState.update {
            it.copy(
                isLoading = false,
                items = items.toImmutableList(),
                voices = voiceOptions.toImmutableList(),
                configNames = styleGateway.currentState.items
                    .map { config -> config.name }
                    .filter { it.isNotBlank() }
                    .toImmutableList(),
            )
        }
    }

    private fun specialItem(subject: String, kind: CastingSubjectKind) = VoiceCastingItemUi(
        subjectType = subject,
        subjectId = subject,
        kind = kind,
        name = "",
    )

    /**
     * 一张角色卡。[profile] 为空 = 这个人只有配音角色行（档案被停用/删掉，或两套 id 对不上），
     * 池、音色、变声、气泡都以角色行为准——那本来就是配音侧的权威值。
     */
    private fun castingItem(
        profile: BookCharacterProfile?,
        row: BookCastStore.BookCharacterRow?,
    ): VoiceCastingItemUi {
        val role = profile?.role.orEmpty()
        return VoiceCastingItemUi(
            subjectType = BookVoiceBinding.SUBJECT_CHARACTER,
            subjectId = profile?.id ?: row?.id.orEmpty(),
            kind = CastingSubjectKind.Character,
            name = row?.name ?: profile?.name.orEmpty(),
            // 档案的 role 存的是 male_lead 这类英文键，直接显示就成了英文；
            // 这里翻成中文名，未知值原样保留以便暴露新增取值
            description = castRoleLabelRes(role)?.let(appCtx::getString) ?: role,
            role = role,
            avatarUri = profile?.avatarUri,
            poolLabel = row?.poolLabel ?: VoicePoolStore.poolNameOrEmpty(profile?.voiceAgeBand),
            voiceEffect = row?.voiceEffect.orEmpty(),
            chapterCount = row?.chapterCount ?: 0,
            lineCount = row?.lineCount ?: 0,
            sortOrder = row?.sortOrder ?: 0,
            bubbleRuleJson = row?.bubbleRuleJson.orEmpty(),
        )
    }

    private fun setSpecialVoice(subject: String, voiceId: String) {
        val binding = bindings.firstOrNull {
            it.subjectType == subject && it.subjectId == subject
        }
        if (voiceId.isBlank()) {
            val doomed = binding ?: return
            viewModelScope.launch {
                try {
                    voiceGateway.deleteBinding(doomed)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    showSaveError(e)
                }
            }
            return
        }
        val voice = voices.firstOrNull { it.id == voiceId && it.available && it.enabled && !it.excluded } ?: return
        viewModelScope.launch {
            try {
                voiceGateway.upsertBinding(
                    BookVoiceBinding(
                        bookUrl = bookUrl,
                        subjectType = subject,
                        subjectId = subject,
                        voiceId = voice.id,
                        locked = true,
                        source = BookVoiceBinding.SOURCE_USER,
                        confidence = 1f,
                        createdAt = binding?.createdAt ?: System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showSaveError(e)
            }
        }
    }

    private fun saveCharacterOrder(characterIds: List<String>) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    BookCastStore.saveCharacterOrder(bookUrl, characterIds)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showSaveError(e)
            }
        }
    }

    /**
     * 卡片菜单里换头像：只改档案上那一列，其余字段原样写回。
     *
     * 换下来的那份是本地图就删掉（已经没人引用它了）；正文胶囊上那张图是分页时
     * 定下来的地址，不重排一次就还是旧头像。
     */
    private fun setAvatar(characterId: String, avatarUri: String) {
        val profile = profiles.firstOrNull { it.id == characterId } ?: return
        val updated = profile.copy(avatarUri = avatarUri.trim().takeIf { it.isNotBlank() })
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    bookKnowledgeGateway.upsertCharacterProfile(updated)
                    if (profile.avatarUri != updated.avatarUri) {
                        deleteCharacterAvatar(appCtx, profile.avatarUri)
                    }
                    BookCastStore.reloadReaderChapter(bookUrl)
                }
                profiles = profiles.map { if (it.id == updated.id) updated else it }
                publishState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showSaveError(e)
            }
        }
    }

    private fun showSaveError(error: Throwable) {
        _effects.tryEmit(
            BookVoiceCastingEffect.ShowToast(
                error.localizedMessage ?: appCtx.getString(R.string.save_error)
            )
        )
    }
}

/**
 * 这一页列的是谁：档案与配音角色是同一批人，但列表**只按档案**长出来的话，
 * 角色行还活着、档案却不在（被自动清理停用、被删、两套 id 对不上、读档案被条数截断）
 * 就会让人从配音页凭空消失，而正文胶囊列表照旧找他得到。
 * 所以补一遍只有角色行的那批：以角色行为准列出来，池与音色本来就存在那一侧。
 */
internal fun castingSources(
    activeProfiles: List<BookCharacterProfile>,
    rowsById: Map<String, BookCastStore.BookCharacterRow>,
): Pair<List<BookCharacterProfile>, List<BookCastStore.BookCharacterRow>> {
    val profileIds = activeProfiles.mapTo(HashSet()) { it.id }
    return activeProfiles to rowsById.values.filterNot { it.id in profileIds }
}
