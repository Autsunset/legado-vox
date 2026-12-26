package io.legado.app.help.readaloud.playback

import io.legado.app.domain.gateway.CloudTtsEngineGateway
import io.legado.app.domain.model.readaloud.CloudTtsAudio
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsSynthesisRequest
import io.legado.app.domain.model.readaloud.CloudTtsVoiceConfig
import io.legado.app.domain.model.readaloud.CloudTtsVoiceDescriptor
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.CharacterPerformanceProfile
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.MimoTtsCatalog
import io.legado.app.domain.model.readaloud.SpeechRoleType
import io.legado.app.utils.GSON
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class CloudTtsAudioSynthesizer internal constructor(
    private val engineGateway: CloudTtsEngineGateway,
    private val registry: CloudTtsProviderRegistry,
) {
    constructor(engineGateway: CloudTtsEngineGateway) : this(engineGateway, CloudTtsProviderRegistry())

    suspend fun fetchVoices(engineId: String): List<CloudTtsVoiceDescriptor> =
        withContext(Dispatchers.IO) {
            val engine = engineGateway.get(engineId) ?: error("云 TTS 引擎不存在")
            require(engine.enabled) { "云 TTS 引擎已停用" }
            registry.get(engine.provider).fetchVoices(engine)
        }

    suspend fun fetchVoices(engine: CloudTtsEngine): List<CloudTtsVoiceDescriptor> =
        withContext(Dispatchers.IO) {
            registry.get(engine.provider).fetchVoices(engine)
        }

    suspend fun searchVoices(
        engine: CloudTtsEngine,
        query: String,
    ): List<CloudTtsVoiceDescriptor> =
        withContext(Dispatchers.IO) {
            registry.get(engine.provider).searchVoices(engine, query)
        }

    internal suspend fun resolveCustomVoices(
        engine: CloudTtsEngine,
        entries: List<BreezeCustomVoiceEntry>,
    ): List<CloudTtsVoiceDescriptor> =
        withContext(Dispatchers.IO) {
            registry.get(engine.provider).resolveCustomVoices(engine, entries)
        }

    suspend fun synthesize(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
        output: File,
    ): Boolean = withContext(Dispatchers.IO) {
        synthesizeToFile(engine, request, output)
    }

    suspend fun synthesize(
        voice: ReadAloudVoice,
        text: String,
        output: File,
        styleOverride: String = "",
        characterPerformance: CharacterPerformanceProfile? = null,
        roleType: SpeechRoleType = SpeechRoleType.Unknown,
        globalSpeed: Float = 1f,
        context: String = "",
    ): Boolean = withContext(Dispatchers.IO) {
        val engine = engineGateway.get(voice.engineId) ?: return@withContext false
        if (!engine.enabled) return@withContext false
        val config = voice.cloudConfig()
        val supportedStyles = runCatching {
            GSON.fromJson(voice.emotionCatalogJson, Array<String>::class.java).toSet()
        }.getOrDefault(emptySet())
        val clone = engine.isMimoClone()
        val automaticEmotion = if (clone) {
            config.automaticEmotion == true && config.style.isBlank()
        } else {
            config.automaticEmotion != false
        }
        val emotionControl = if (automaticEmotion) {
            CloudTtsEmotionMapper.map(engine.provider, styleOverride)
        } else {
            CloudTtsEmotionControl()
        }
        val mappedStyle = emotionControl.style.takeIf { it in supportedStyles }
        val dialect = if (engine.provider == CloudTtsProviderType.Mimo) {
            MimoTtsRequestFactory.dialectTag(config.style, engine.model)
        } else null
        val characterInstruction = if (config.characterPersonality != false) {
            CharacterPerformanceInstructionBuilder.build(engine.provider, characterPerformance)
        } else ""
        val roleInstruction = if (config.thoughtPerformance != false) {
            CloudTtsRoleInstructionMapper.map(engine.provider, roleType)
        } else ""
        val instructions = listOfNotNull(
            config.instructions.takeIf(String::isNotBlank),
            characterInstruction.takeIf(String::isNotBlank),
            roleInstruction.takeIf(String::isNotBlank),
            emotionControl.instruction.takeIf(String::isNotBlank),
            mappedStyle?.takeIf { dialect != null },
        ).joinToString(" ")
        synthesizeToFile(
            engine = engine,
            request = CloudTtsSynthesisRequest(
                text = text,
                context = context.takeIf { automaticEmotion && !clone }.orEmpty(),
                voiceId = voice.speakerId,
                locale = config.locale,
                style = dialect ?: mappedStyle ?: config.style,
                role = config.role,
                instructions = instructions,
                speed = if (engine.provider == CloudTtsProviderType.Mimo) {
                    (config.speed * globalSpeed).coerceIn(0.5f, 4f)
                } else {
                    config.speed
                },
                pitch = config.pitch,
                volume = config.volume,
                format = config.format,
                sampleRate = config.sampleRate,
            ),
            output = output,
        )
    }

    private suspend fun synthesizeToFile(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
        output: File,
    ): Boolean {
        val audio = synthesizeWithProvider(engine, request)
        val outputAudio = if (engine.provider == CloudTtsProviderType.Mimo) {
            WavAudioSpeedProcessor.process(audio, request.speed)
        } else {
            audio
        }
        output.parentFile?.mkdirs()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val temporary = File.createTempFile("tts-", ".tmp", output.parentFile)
        try {
            temporary.writeBytes(outputAudio.bytes)
            require(temporary.length() > 0) { "语音服务返回空音频" }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!temporary.renameTo(output)) error("无法保存音频缓存")
        } finally { temporary.delete() }
        return output.length() > 0
    }

    companion object {
        internal fun cacheKeySuffix(voice: ReadAloudVoice): String =
            when {
                voice.speakerId.startsWith("data:audio/", ignoreCase = true) -> ":mimo-clone-v2"
                MimoTtsRequestFactory.dialectTag(voice.cloudConfig().style) != null -> ":mimo-dialect-v1"
                else -> ""
            }

        private fun ReadAloudVoice.cloudConfig(): CloudTtsVoiceConfig = runCatching {
            GSON.fromJson(traitsJson, CloudTtsVoiceConfig::class.java)
        }.getOrNull() ?: CloudTtsVoiceConfig()
    }

    private suspend fun synthesizeWithProvider(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
    ): CloudTtsAudio {
        return try {
            registry.get(engine.provider).synthesizeSuspend(engine, request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            val raw = e.message ?: e.javaClass.simpleName
            val sanitized = CloudTtsErrorSanitizer.sanitize(raw).ifBlank { e.javaClass.simpleName }
            if (sanitized == e.message) throw e
            throw IllegalArgumentException(sanitized, e)
        } catch (t: Exception) {
            val raw = t.message ?: t.javaClass.simpleName
            val sanitized = CloudTtsErrorSanitizer.sanitize(raw).ifBlank { t.javaClass.simpleName }
            if (t is IOException && sanitized == t.message) throw t
            throw IOException(sanitized, t)
        }
    }
}

internal fun CloudTtsEngine.isMimoClone() =
    provider == CloudTtsProviderType.Mimo && model.trim() == MimoTtsCatalog.MODEL_CLONE
