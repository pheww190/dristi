package com.dristi.app.data.documents

import com.dristi.app.core.error.AppError
import com.dristi.app.core.error.AppResult
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.Flow

class DocumentRepository(
    private val dao: DocumentDao,
    private val api: DocumentApi,
    private val apiKeyProvider: suspend () -> String,
    private val languageProvider: suspend () -> String = { "en-IN" },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun observeAll(): Flow<List<DocumentEntity>> = dao.observeAll()
    fun observeByConversation(conversationId: String): Flow<List<DocumentEntity>> =
        dao.observeByConversation(conversationId)
    fun observeById(id: String): Flow<DocumentEntity?> = dao.observeById(id)
    suspend fun getAll(): List<DocumentEntity> = dao.getAll()
    suspend fun getByConversation(conversationId: String): List<DocumentEntity> =
        dao.getByConversation(conversationId)
    suspend fun getById(id: String): DocumentEntity? = dao.getById(id)

    fun parseExtractedFields(rawJson: String): List<ExtractedFieldSummary> =
        api.parseExtractedFields(rawJson)

    fun parseClassifyResult(rawJson: String): ClassifyResultSummary? =
        api.parseClassifyResult(rawJson)

    fun parseSplitResult(rawJson: String): List<SplitSegmentSummary> =
        api.parseSplitResult(rawJson)

    suspend fun ingestAndParse(
        title: String,
        file: File,
        mimeType: String,
        source: DocumentSource,
        languageOverride: String? = null,
        outputFormat: String = DocumentParseFormat.MD.wireValue,
        conversationId: String? = null,
    ): DocumentEntity {
        val now = clock()
        val id = UUID.randomUUID().toString()
        val language = DocumentAiCatalog.normalizeDocLanguage(
            languageOverride?.takeIf { it.isNotBlank() } ?: languageProvider(),
        )
        val safeFormat = DocumentParseFormat.fromWire(outputFormat).wireValue
        val initial = DocumentEntity(
            id = id,
            title = title.trim().ifBlank { file.name },
            mimeType = mimeType,
            source = source.name,
            localPath = file.absolutePath,
            languageCode = language,
            outputFormat = safeFormat,
            status = DocumentStatus.UPLOADING.name,
            conversationId = conversationId?.takeIf { it.isNotBlank() },
            createdAt = now,
            updatedAt = now,
        )
        dao.upsert(initial)
        return runParsePipeline(initial)
    }

    /**
     * Stores an attached file locally in Room without invoking Sarvam Document AI yet.
     * Used when routing images directly to a vision-capable model, or waiting for the user
     * to explicitly allow Document AI on a non-vision model.
     */
    suspend fun registerLocalDocument(
        title: String,
        file: File,
        mimeType: String,
        source: DocumentSource,
        languageOverride: String? = null,
        outputFormat: String = DocumentParseFormat.MD.wireValue,
        conversationId: String? = null,
    ): DocumentEntity {
        val now = clock()
        val id = UUID.randomUUID().toString()
        val language = DocumentAiCatalog.normalizeDocLanguage(
            languageOverride?.takeIf { it.isNotBlank() } ?: languageProvider(),
        )
        val safeFormat = DocumentParseFormat.fromWire(outputFormat).wireValue
        val entry = DocumentEntity(
            id = id,
            title = title.trim().ifBlank { file.name },
            mimeType = mimeType,
            source = source.name,
            localPath = file.absolutePath,
            languageCode = language,
            outputFormat = safeFormat,
            status = DocumentStatus.PENDING.name,
            markdown = null,
            conversationId = conversationId?.takeIf { it.isNotBlank() },
            createdAt = now,
            updatedAt = now,
        )
        dao.upsert(entry)
        return entry
    }

    /** Explicitly parses an already-registered local document through Sarvam Document AI. */
    suspend fun parseWithDocumentAi(
        id: String,
        languageOverride: String? = null,
        outputFormat: String? = null,
    ): DocumentEntity? = retryParse(
        id = id,
        languageOverride = languageOverride,
        outputFormat = outputFormat,
        forceDocumentAi = true,
    )

    suspend fun retryParse(
        id: String,
        languageOverride: String? = null,
        outputFormat: String? = null,
        forceDocumentAi: Boolean = false,
    ): DocumentEntity? {
        val existing = dao.getById(id) ?: return null
        val path = existing.localPath
        if (path.isNullOrBlank() || !File(path).exists()) {
            val failed = existing.copy(
                status = DocumentStatus.FAILED.name,
                error = "Original file is no longer available",
                updatedAt = clock(),
            )
            dao.update(failed)
            return failed
        }
        val uploading = existing.copy(
            languageCode = DocumentAiCatalog.normalizeDocLanguage(
                languageOverride?.takeIf { it.isNotBlank() } ?: existing.languageCode,
            ),
            outputFormat = DocumentParseFormat.fromWire(outputFormat ?: existing.outputFormat).wireValue,
            status = DocumentStatus.UPLOADING.name,
            error = null,
            updatedAt = clock(),
        )
        dao.update(uploading)
        return runParsePipeline(uploading, forceDocumentAi = forceDocumentAi)
    }

    suspend fun extractFields(
        id: String,
        schemaJson: String,
        outputFormat: String = DocumentExtractFormat.JSON.wireValue,
    ): AppResult<String> {
        val entity = dao.getById(id) ?: return AppResult.Failure(AppError.NotFound("Document not found"))
        val file = existingFileOrError(entity) ?: return AppResult.Failure(
            AppError.NotFound("Source file missing"),
        )
        val safeFormat = DocumentExtractFormat.fromWire(outputFormat).wireValue
        val apiKey = apiKeyProvider().trim()
        val submit = api.submitExtractJob(
            apiKey = apiKey,
            file = file,
            mimeType = entity.mimeType,
            language = entity.languageCode,
            schemaJson = schemaJson,
            outputFormat = safeFormat,
            idempotencyKey = "extract-$id-${safeFormat}-${schemaJson.hashCode()}",
        )
        val jobId = when (submit) {
            is AppResult.Success -> submit.value.jobId
            is AppResult.Failure -> return submit
        }
        when (val poll = api.pollUntilTerminal(apiKey, jobId)) {
            is AppResult.Failure -> return poll
            is AppResult.Success -> Unit
        }
        return when (val results = api.getJobResults(apiKey, jobId)) {
            is AppResult.Failure -> results
            is AppResult.Success -> {
                dao.update(
                    entity.copy(
                        extractedJson = results.value,
                        extractFormat = safeFormat,
                        updatedAt = clock(),
                    ),
                )
                results
            }
        }
    }

    suspend fun classifyDocument(
        id: String,
        categories: List<DocumentClassifyCategory>,
        unmatchedBehavior: String = "suggest_type",
        maxPages: Int? = 3,
    ): AppResult<String> {
        val entity = dao.getById(id) ?: return AppResult.Failure(AppError.NotFound("Document not found"))
        val file = existingFileOrError(entity) ?: return AppResult.Failure(
            AppError.NotFound("Source file missing"),
        )
        val apiKey = apiKeyProvider().trim()
        val submit = api.submitClassifyJob(
            apiKey = apiKey,
            file = file,
            mimeType = entity.mimeType,
            categories = categories,
            unmatchedBehavior = unmatchedBehavior,
            maxPages = maxPages,
            idempotencyKey = "classify-$id-${categories.hashCode()}",
        )
        val jobId = when (submit) {
            is AppResult.Success -> submit.value.jobId
            is AppResult.Failure -> return submit
        }
        when (val poll = api.pollUntilTerminal(apiKey, jobId)) {
            is AppResult.Failure -> return poll
            is AppResult.Success -> Unit
        }
        return when (val results = api.getJobResults(apiKey, jobId)) {
            is AppResult.Failure -> results
            is AppResult.Success -> {
                dao.update(entity.copy(classificationJson = results.value, updatedAt = clock()))
                results
            }
        }
    }

    suspend fun splitDocument(
        id: String,
        categories: List<String> = emptyList(),
    ): AppResult<String> {
        val entity = dao.getById(id) ?: return AppResult.Failure(AppError.NotFound("Document not found"))
        val file = existingFileOrError(entity) ?: return AppResult.Failure(
            AppError.NotFound("Source file missing"),
        )
        val apiKey = apiKeyProvider().trim()
        val submit = api.submitSplitJob(
            apiKey = apiKey,
            file = file,
            mimeType = entity.mimeType,
            categories = categories,
            idempotencyKey = "split-$id-${categories.hashCode()}",
        )
        val jobId = when (submit) {
            is AppResult.Success -> submit.value.jobId
            is AppResult.Failure -> return submit
        }
        when (val poll = api.pollUntilTerminal(apiKey, jobId)) {
            is AppResult.Failure -> return poll
            is AppResult.Success -> Unit
        }
        return when (val results = api.getJobResults(apiKey, jobId)) {
            is AppResult.Failure -> results
            is AppResult.Success -> {
                dao.update(entity.copy(splitJson = results.value, updatedAt = clock()))
                results
            }
        }
    }

    suspend fun deleteDocument(id: String) {
        val existing = dao.getById(id)
        if (existing?.localPath != null) {
            try {
                File(existing.localPath).delete()
            } catch (_: Exception) {
            }
        }
        dao.deleteById(id)
    }

    /**
     * Translates a stored document using Sarvam Document AI Translate's 6-step pipeline.
     * Falls back to text-level [translationProvider] on parsed markdown if the async job fails.
     */
    suspend fun translateDocument(
        id: String,
        targetLanguageCode: String,
        fallbackProvider: com.dristi.app.domain.translate.TranslationProvider? = null,
    ): AppResult<DocumentEntity> {
        val entity = dao.getById(id)
            ?: return AppResult.Failure(AppError.NotFound("Document '$id' not found"))
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty()) return AppResult.Failure(AppError.MissingKey)

        val file = existingFileOrError(entity)
        val docJobResult = if (file != null) {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                api.translateDocumentBytes(
                    apiKey = apiKey,
                    fileName = file.name,
                    bytes = bytes,
                    mimeType = entity.mimeType,
                    sourceLanguageCode = entity.languageCode,
                    targetLanguageCode = targetLanguageCode,
                )
            } else {
                AppResult.Failure(AppError.BadRequest("Document file is empty"))
            }
        } else {
            AppResult.Failure(AppError.BadRequest("Document file is missing"))
        }

        val resolvedText = when (docJobResult) {
            is AppResult.Success -> docJobResult.value.translatedContent
            is AppResult.Failure -> {
                val md = entity.markdown?.trim().orEmpty()
                if (fallbackProvider != null && md.isNotEmpty()) {
                    when (
                        val fb = fallbackProvider.translate(
                            apiKey = apiKey,
                            text = md,
                            targetLanguageCode = targetLanguageCode,
                            sourceLanguageCode = entity.languageCode,
                        )
                    ) {
                        is AppResult.Success -> fb.value.translatedText
                        is AppResult.Failure -> return docJobResult
                    }
                } else {
                    return docJobResult
                }
            }
        }

        val updated = entity.copy(
            translatedMarkdown = resolvedText,
            translatedLanguage = targetLanguageCode,
            error = null,
            updatedAt = clock(),
        )
        dao.update(updated)
        return AppResult.Success(updated)
    }

    /**
     * Registers a shared audio or video file in Documents without submitting a Document AI parse job.
     */
    suspend fun registerSharedMedia(
        title: String,
        file: File,
        mimeType: String,
        languageOverride: String? = null,
    ): DocumentEntity {
        val now = clock()
        val id = UUID.randomUUID().toString()
        val language = DocumentAiCatalog.normalizeDocLanguage(
            languageOverride?.takeIf { it.isNotBlank() } ?: languageProvider(),
        )
        val entry = DocumentEntity(
            id = id,
            title = title.trim().ifBlank { file.name },
            mimeType = mimeType,
            source = DocumentSource.PICKER.name,
            localPath = file.absolutePath,
            languageCode = language,
            outputFormat = DocumentParseFormat.MD.wireValue,
            status = DocumentStatus.DONE.name,
            markdown = null,
            createdAt = now,
            updatedAt = now,
        )
        dao.upsert(entry)
        return entry
    }

    /**
     * Dubs a stored media document via Sarvam Content Studio and returns the resulting job & download URL.
     */
    suspend fun dubDocument(
        id: String,
        targetLanguageCode: String,
        dubbingClient: com.dristi.app.domain.content.DubbingClient,
        outputDir: File? = null,
    ): AppResult<com.dristi.app.domain.content.DubJobResult> {
        val entity = dao.getById(id)
            ?: return AppResult.Failure(AppError.NotFound("Document '$id' not found"))
        val file = existingFileOrError(entity)
            ?: return AppResult.Failure(AppError.NotFound("Source media file missing"))
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty()) return AppResult.Failure(AppError.MissingKey)
        val bytes = runCatching { file.readBytes() }.getOrElse {
            return AppResult.Failure(AppError.BadRequest("Unable to read media file"))
        }
        val destFile = outputDir?.let { dir ->
            val ext = file.extension.ifBlank { "mp4" }
            File(dir, "${file.nameWithoutExtension}_dub_${targetLanguageCode.replace("-", "_")}.$ext")
        }
        return dubbingClient.dubMedia(
            apiKey = apiKey,
            fileName = file.name,
            bytes = bytes,
            mimeType = entity.mimeType,
            sourceLanguageCode = entity.languageCode,
            targetLanguageCode = targetLanguageCode,
            destinationFile = destFile,
        )
    }

    private fun existingFileOrError(entity: DocumentEntity): File? {
        val path = entity.localPath ?: return null
        return File(path).takeIf { it.exists() && it.length() > 0L }
    }

    private suspend fun runParsePipeline(
        entity: DocumentEntity,
        forceDocumentAi: Boolean = false,
    ): DocumentEntity {
        val file = entity.localPath?.let(::File) ?: return entity.copy(
            status = DocumentStatus.FAILED.name,
            error = "Missing file path",
        ).also { dao.update(it) }

        val lowerTitle = entity.title.lowercase()
        val lowerMime = entity.mimeType.lowercase()
        val isLocalTextFile = !forceDocumentAi && (
            lowerMime.contains("markdown") ||
                lowerMime == "text/plain" ||
                lowerTitle.endsWith(".md") ||
                lowerTitle.endsWith(".markdown") ||
                lowerTitle.endsWith(".txt") ||
                lowerTitle.endsWith(".log")
            )
        if (isLocalTextFile) {
            val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            return if (content != null) {
                val done = entity.copy(
                    status = DocumentStatus.DONE.name,
                    markdown = content,
                    outputFormat = if (lowerTitle.endsWith(".md") || lowerTitle.endsWith(".markdown") || lowerMime.contains("markdown")) {
                        DocumentParseFormat.MD.wireValue
                    } else {
                        entity.outputFormat
                    },
                    pageCount = 1,
                    error = null,
                    updatedAt = clock(),
                )
                dao.update(done)
                done
            } else {
                val failed = entity.copy(
                    status = DocumentStatus.FAILED.name,
                    error = "Unable to read text file",
                    updatedAt = clock(),
                )
                dao.update(failed)
                failed
            }
        }

        val apiKey = apiKeyProvider().trim()
        val submitRes = api.submitParseJob(
            apiKey = apiKey,
            file = file,
            mimeType = entity.mimeType,
            language = entity.languageCode,
            outputFormat = entity.outputFormat,
            idempotencyKey = "parse-${entity.id}-${entity.outputFormat}",
        )
        val jobId = when (submitRes) {
            is AppResult.Success -> submitRes.value.jobId
            is AppResult.Failure -> {
                val failed = entity.copy(
                    status = DocumentStatus.FAILED.name,
                    error = formatError(submitRes.error),
                    updatedAt = clock(),
                )
                dao.update(failed)
                return failed
            }
        }

        val processing = entity.copy(
            status = DocumentStatus.PROCESSING.name,
            jobId = jobId,
            error = null,
            updatedAt = clock(),
        )
        dao.update(processing)

        val pollRes = api.pollUntilTerminal(apiKey, jobId)
        val finalStatus = when (pollRes) {
            is AppResult.Success -> pollRes.value
            is AppResult.Failure -> {
                val failed = processing.copy(
                    status = DocumentStatus.FAILED.name,
                    error = formatError(pollRes.error),
                    updatedAt = clock(),
                )
                dao.update(failed)
                return failed
            }
        }

        val resultsRes = api.getJobResults(apiKey, jobId)
        return when (resultsRes) {
            is AppResult.Success -> {
                val (content, pages) = api.extractMarkdownFromResults(resultsRes.value)
                val done = processing.copy(
                    status = DocumentStatus.DONE.name,
                    markdown = content,
                    pageCount = pages ?: finalStatus.pageCount,
                    error = null,
                    updatedAt = clock(),
                )
                dao.update(done)
                done
            }
            is AppResult.Failure -> {
                val failed = processing.copy(
                    status = DocumentStatus.FAILED.name,
                    error = formatError(resultsRes.error),
                    updatedAt = clock(),
                )
                dao.update(failed)
                failed
            }
        }
    }

    private fun formatError(error: AppError): String = when (error) {
        AppError.MissingKey -> "Missing Sarvam API key — add it in Settings."
        AppError.InvalidKey -> "Invalid API key (401/403)."
        AppError.InsufficientCredits -> "Out of Sarvam credits (402). Top up in Dashboard."
        is AppError.RateLimited -> "Rate limited (429). Please retry shortly."
        is AppError.BadRequest -> error.requestId?.takeIf { it.isNotBlank() }
            ?: "Request rejected — check file or language."
        is AppError.NotFound -> "Not found (404): ${error.model ?: "endpoint/resource"}"
        is AppError.ServerError -> "Server error (${error.status}): ${error.requestId ?: "try again"}"
        is AppError.NetworkUnavailable -> "Network error: ${error.cause ?: "offline"}"
        AppError.Timeout -> "Document job timed out while processing."
        is AppError.MalformedResponse -> "Unexpected response: ${error.detail ?: "parse error"}"
        else -> "Document operation failed."
    }
}
