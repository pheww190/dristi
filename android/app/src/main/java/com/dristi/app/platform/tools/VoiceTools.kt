package com.dristi.app.platform.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.settings.SettingsRepository
import com.dristi.app.data.settings.VoiceSettings
import com.dristi.app.data.voice.SarvamVoiceConfig
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.currentConversationId
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.domain.voice.VoiceController
import com.dristi.app.domain.voice.VoiceSettingsResolver
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Persistence adapter for voice tools so they can persist per-chat overrides and optional
 * global defaults cleanly (and remain trivially unit-testable without Room/DataStore).
 */
interface VoiceToolStore {
    suspend fun resolveSettings(conversationId: String?): VoiceSettings
    suspend fun saveLanguageOverride(conversationId: String?, languageCode: String?, lock: Boolean?)
    suspend fun saveModelOverride(
        conversationId: String?,
        modelId: String,
        speakerId: String,
        saveAsDefault: Boolean,
    )
    suspend fun saveSpeakerOverride(conversationId: String?, speakerId: String)
}

class RepositoryVoiceToolStore(
    private val settingsRepository: SettingsRepository,
    private val chatRepository: ChatRepository,
    private val resolver: VoiceSettingsResolver,
) : VoiceToolStore {

    override suspend fun resolveSettings(conversationId: String?): VoiceSettings =
        resolver.resolve(conversationId)

    override suspend fun saveLanguageOverride(
        conversationId: String?,
        languageCode: String?,
        lock: Boolean?,
    ) {
        val canonical = languageCode?.let { SarvamVoiceConfig.normalizeLanguageCode(it) }
        if (conversationId.isNullOrBlank()) {
            if (canonical != null && SarvamVoiceConfig.isSupportedLanguageCode(canonical)) {
                settingsRepository.setLanguage(canonical)
            }
            if (lock != null) {
                settingsRepository.setLanguageLocked(lock)
            }
            return
        }
        chatRepository.updateVoiceSettings(conversationId) { current ->
            current.copy(
                languageCode = canonical ?: current.languageCode,
                languageLocked = lock ?: current.languageLocked,
            )
        }
    }

    override suspend fun saveModelOverride(
        conversationId: String?,
        modelId: String,
        speakerId: String,
        saveAsDefault: Boolean,
    ) {
        if (saveAsDefault || conversationId.isNullOrBlank()) {
            settingsRepository.setTtsModel(modelId)
            settingsRepository.setTtsSpeaker(speakerId)
        }
        if (!conversationId.isNullOrBlank()) {
            chatRepository.updateVoiceSettings(conversationId) { current ->
                current.copy(
                    ttsModel = modelId,
                    ttsSpeaker = speakerId,
                )
            }
        }
    }

    override suspend fun saveSpeakerOverride(conversationId: String?, speakerId: String) {
        if (conversationId.isNullOrBlank()) {
            settingsRepository.setTtsSpeaker(speakerId)
            return
        }
        chatRepository.updateVoiceSettings(conversationId) { current ->
            current.copy(ttsSpeaker = speakerId)
        }
    }
}

private fun VoiceController.shouldApplyTo(conversationId: String?): Boolean {
    val state = voiceState()
    if (!state.sessionActive) return false
    if (conversationId.isNullOrBlank()) return true
    val activeConv = state.activeConversationId
    return activeConv.isNullOrBlank() || activeConv == conversationId
}

class SetVoiceLanguageTool(
    private val store: VoiceToolStore,
    private val controller: VoiceController,
) : Tool {
    override val name = "set_voice_language"
    override val permissionId = ToolPermissions.VOICE_CONTROL
    override val description = "Changes the voice assistant's spoken language for this chat and optionally locks or unlocks language auto-detection. Call ONLY when the user explicitly asks to switch, set, lock, or unlock the language."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "language_code" to JsonSchema.enumStringProp(
                "Target language code (e.g. 'en-IN', 'hi-IN', 'ta-IN', 'te-IN', 'bn-IN', 'mr-IN', 'gu-IN', 'kn-IN', 'ml-IN', 'pa-IN', 'or-IN'), or 'auto' to unlock auto-detection.",
                SarvamVoiceConfig.ALL_SUPPORTED_LANGUAGES + listOf("od-IN", "auto"),
            ),
            "lock" to JsonSchema.boolProp(
                "Optional. true to lock to this language and disable auto-detection; false to unlock auto-detection.",
            ),
        ),
        required = listOf("language_code"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val rawCode = (args["language_code"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val explicitLock = (args["lock"] as? JsonPrimitive)?.booleanOrNull
        val conversationId = currentConversationId()

        if (rawCode.equals(SarvamVoiceConfig.STT_LANGUAGE_AUTO, ignoreCase = true)) {
            val resolved = store.resolveSettings(conversationId)
            val fallbackLang = SarvamVoiceConfig.normalizeLanguageCode(resolved.languageCode)
            store.saveLanguageOverride(conversationId, languageCode = null, lock = false)
            if (controller.shouldApplyTo(conversationId)) {
                controller.setLanguage(code = fallbackLang, lock = false)
            }
            val payload = buildJsonObject {
                put("language", fallbackLang)
                put("language_name", SarvamVoiceConfig.languageDisplayName(fallbackLang))
                put("locked", false)
                put("note", "Auto-detect enabled. You can also change or lock the language from the Lively screen.")
            }
            return ToolResult.Success(payload.toString())
        }

        val canonical = SarvamVoiceConfig.normalizeLanguageCode(rawCode)
        if (!SarvamVoiceConfig.isSupportedLanguageCode(canonical)) {
            return ToolResult.Failure(
                AppError.InvalidArguments(
                    name,
                    "Unsupported language '$rawCode'. Supported: ${SarvamVoiceConfig.ALL_SUPPORTED_LANGUAGES.joinToString(", ")}",
                ),
            )
        }

        val effectiveLock = explicitLock ?: true
        store.saveLanguageOverride(conversationId, languageCode = canonical, lock = effectiveLock)
        if (controller.shouldApplyTo(conversationId)) {
            controller.setLanguage(code = canonical, lock = effectiveLock)
        }
        val currentSettings = store.resolveSettings(conversationId)
        val pickedSpeaker = SarvamVoiceConfig.pickSpeakerForLanguage(
            modelId = currentSettings.ttsModel,
            languageCode = canonical,
            currentSpeakerId = currentSettings.ttsSpeaker,
        )
        if (pickedSpeaker.id != currentSettings.ttsSpeaker) {
            store.saveSpeakerOverride(conversationId, pickedSpeaker.id)
            if (controller.shouldApplyTo(conversationId)) {
                controller.setSpeaker(pickedSpeaker.id)
            }
        }

        val payload = buildJsonObject {
            put("language", canonical)
            put("language_name", SarvamVoiceConfig.languageDisplayName(canonical))
            put("native_name", SarvamVoiceConfig.languageNativeName(canonical))
            put("locked", effectiveLock)
            put("tts_speaker", pickedSpeaker.id)
            put("note", "Language updated. You can also change it from the Lively screen.")
        }
        return ToolResult.Success(payload.toString())
    }
}

class GetVoiceStateTool(
    private val store: VoiceToolStore,
    private val controller: VoiceController,
) : Tool {
    override val name = "get_voice_state"
    override val permissionId = ToolPermissions.VOICE_CONTROL
    override val description =
        "Returns the current voice/TTS/language settings for this chat. ONLY call when the user explicitly " +
            "asks about their voice, TTS, or lock settings — NEVER call to detect what language the user is speaking."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val conversationId = currentConversationId()
        val live = controller.voiceState()
        val payload = if (controller.shouldApplyTo(conversationId)) {
            buildJsonObject {
                put("language", live.language)
                put("language_name", live.languageName)
                put("locked", live.locked)
                put("ttsModel", live.ttsModel)
                put("ttsSpeaker", live.ttsSpeaker)
                put("sttMode", live.sttMode)
                put("outputMode", live.outputMode)
                put("sessionActive", true)
            }
        } else {
            val resolved = store.resolveSettings(conversationId)
            val lang = SarvamVoiceConfig.normalizeLanguageCode(resolved.languageCode)
            buildJsonObject {
                put("language", lang)
                put("language_name", SarvamVoiceConfig.languageDisplayName(lang))
                put("locked", resolved.languageLocked)
                put("ttsModel", resolved.ttsModel)
                put("ttsSpeaker", resolved.ttsSpeaker)
                put("sttMode", resolved.sttMode.wireValue)
                put("outputMode", resolved.outputMode.name)
                put("sessionActive", false)
            }
        }
        return ToolResult.Success(payload.toString())
    }
}

class ListVoiceModelsTool : Tool {
    override val name = "list_voice_models"
    override val permissionId = ToolPermissions.VOICE_CONTROL
    override val description = "Lists all available TTS voice models with their supported languages and verified speakers."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val modelsArray = buildJsonArray {
            for (model in SarvamVoiceConfig.SUPPORTED_TTS_MODELS) {
                val speakers = SarvamVoiceConfig.speakersForModel(model.id)
                add(
                    buildJsonObject {
                        put("id", model.id)
                        put("display_name", model.displayName)
                        put("subtitle", model.subtitle)
                        put("default_speaker", model.defaultSpeakerId)
                        put(
                            "languages",
                            JsonArray(model.supportedLanguages.map { JsonPrimitive(it) }),
                        )
                        put(
                            "speakers",
                            buildJsonArray {
                                for (speaker in speakers) {
                                    add(
                                        buildJsonObject {
                                            put("id", speaker.id)
                                            put("name", speaker.displayName)
                                            put("gender", speaker.gender)
                                            put("languageHint", speaker.languageHint)
                                        },
                                    )
                                }
                            },
                        )
                    },
                )
            }
        }
        val payload = buildJsonObject {
            put("models", modelsArray)
        }
        return ToolResult.Success(payload.toString())
    }
}

class SetVoiceModelTool(
    private val store: VoiceToolStore,
    private val controller: VoiceController,
) : Tool {
    override val name = "set_voice_model"
    override val permissionId = ToolPermissions.VOICE_CONTROL
    override val description = "Changes the TTS voice model for this chat (and optionally sets the speaker or saves as global default). Call list_voice_models first if unsure of IDs."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "model_id" to JsonSchema.enumStringProp(
                "Target TTS model ID.",
                SarvamVoiceConfig.SUPPORTED_TTS_MODELS.map { it.id },
            ),
            "speaker" to JsonSchema.stringProp(
                "Optional speaker ID belonging to the chosen model.",
            ),
            "save_as_default" to JsonSchema.boolProp(
                "Optional. If true, also updates the global default TTS model and speaker.",
            ),
        ),
        required = listOf("model_id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val modelId = (args["model_id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val model = SarvamVoiceConfig.SUPPORTED_TTS_MODELS.firstOrNull { it.id == modelId }
            ?: return ToolResult.Failure(
                AppError.InvalidArguments(
                    name,
                    "Unsupported TTS model '$modelId'. Supported: ${SarvamVoiceConfig.SUPPORTED_TTS_MODELS.joinToString { it.id }}",
                ),
            )
        val conversationId = currentConversationId()
        val requestedSpeaker = (args["speaker"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        val saveAsDefault = (args["save_as_default"] as? JsonPrimitive)?.booleanOrNull ?: false

        val resolved = store.resolveSettings(conversationId)
        val speakerId = when {
            requestedSpeaker != null -> {
                if (!SarvamVoiceConfig.isSpeakerCompatibleWithModel(model.id, requestedSpeaker)) {
                    val valid = SarvamVoiceConfig.speakersForModel(model.id)
                        .take(8)
                        .joinToString(", ") { it.id }
                    return ToolResult.Failure(
                        AppError.InvalidArguments(
                            name,
                            "Speaker '$requestedSpeaker' is not valid for '${model.id}'. Examples: $valid",
                        ),
                    )
                }
                requestedSpeaker
            }
            else -> SarvamVoiceConfig.pickSpeakerForLanguage(
                modelId = model.id,
                languageCode = resolved.languageCode,
                currentSpeakerId = null,
            ).id
        }

        store.saveModelOverride(
            conversationId = conversationId,
            modelId = model.id,
            speakerId = speakerId,
            saveAsDefault = saveAsDefault,
        )
        if (controller.shouldApplyTo(conversationId)) {
            controller.setModel(model.id, speakerId)
        }

        val payload = buildJsonObject {
            put("model_id", model.id)
            put("display_name", model.displayName)
            put("speaker", speakerId)
            put("saved_as_default", saveAsDefault || conversationId.isNullOrBlank())
        }
        return ToolResult.Success(payload.toString())
    }
}

class SetVoiceSpeakerTool(
    private val store: VoiceToolStore,
    private val controller: VoiceController,
) : Tool {
    override val name = "set_voice_speaker"
    override val permissionId = ToolPermissions.VOICE_CONTROL
    override val description = "Changes the TTS speaker voice for this chat. The speaker must belong to the active TTS model."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "speaker_id" to JsonSchema.stringProp("Verified speaker ID compatible with the active TTS model."),
        ),
        required = listOf("speaker_id"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val speakerId = (args["speaker_id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val conversationId = currentConversationId()
        val resolved = store.resolveSettings(conversationId)
        if (!SarvamVoiceConfig.isSpeakerCompatibleWithModel(resolved.ttsModel, speakerId)) {
            val valid = SarvamVoiceConfig.speakersForModel(resolved.ttsModel)
                .take(10)
                .joinToString(", ") { it.id }
            return ToolResult.Failure(
                AppError.InvalidArguments(
                    name,
                    "Speaker '$speakerId' is not compatible with '${resolved.ttsModel}'. Valid examples: $valid",
                ),
            )
        }

        store.saveSpeakerOverride(conversationId, speakerId)
        if (controller.shouldApplyTo(conversationId)) {
            controller.setSpeaker(speakerId)
        }
        val payload = buildJsonObject {
            put("tts_model", resolved.ttsModel)
            put("tts_speaker", speakerId)
        }
        return ToolResult.Success(payload.toString())
    }
}
