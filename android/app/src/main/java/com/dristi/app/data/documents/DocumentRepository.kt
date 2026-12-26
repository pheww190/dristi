package com.dristi.app.data.documents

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

    suspend fun ingestAndParse(
        title: String,
        file: File,
        mimeType: String,
        source: DocumentSource,
        conversationId: String? = null,
    ): DocumentEntity {
        val now = clock()
        val id = UUID.randomUUID().toString()
        val language = languageProvider().ifBlank { "en-IN" }
        val initial = DocumentEntity(
            id = id,
            title = title.trim().ifBlank { file.name },
            mimeType = mimeType,
            source = source.name,
            localPath = file.absolutePath,
            languageCode = language,
            status = DocumentStatus.UPLOADING.name,
            conversationId = conversationId?.takeIf { it.isNotBlank() },
            createdAt = now,
            updatedAt = now,
        )
        dao.upsert(initial)
        return runParsePipeline(initial)
    }

    suspend fun retryParse(id: String): DocumentEntity? {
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
            status = DocumentStatus.UPLOADING.name,
            error = null,
            updatedAt = clock(),
        )
        dao.update(uploading)
        return runParsePipeline(uploading)
    }

    suspend fun extractFields(id: String, schemaJson: String): AppResult<String> {
        val entity = dao.getById(id) ?: return AppResult.Failure(
            com.dristi.app.core.error.AppError.NotFound("Document not found"),
        )
        val path = entity.localPath ?: return AppResult.Failure(
            com.dristi.app.core.error.AppError.NotFound("Source file missing"),
        )
        val file = File(path)
        if (!file.exists()) {
            return AppResult.Failure(com.dristi.app.core.error.AppError.NotFound("Source file missing"))
        }
        val apiKey = apiKeyProvider().trim()
        val submit = api.submitExtractJob(
            apiKey = apiKey,
            file = file,
            mimeType = entity.mimeType,
            language = entity.languageCode,
            schemaJson = schemaJson,
            idempotencyKey = "extract-$id-${schemaJson.hashCode()}",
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
                dao.update(entity.copy(extractedJson = results.value, updatedAt = clock()))
                results
            }
        }
    }

    suspend fun deleteDocument(id: String) {
        val existing = dao.getById(id)
        if (existing?.localPath != null) {
            runCatching { File(existing.localPath).delete() }
        }
        dao.deleteById(id)
    }

    private suspend fun runParsePipeline(entity: DocumentEntity): DocumentEntity {
        val file = entity.localPath?.let(::File) ?: return entity.copy(
            status = DocumentStatus.FAILED.name,
            error = "Missing file path",
        ).also { dao.update(it) }

        val apiKey = apiKeyProvider().trim()
        val submitRes = api.submitParseJob(
            apiKey = apiKey,
            file = file,
            mimeType = entity.mimeType,
            language = entity.languageCode,
            idempotencyKey = "parse-${entity.id}",
        )
        val jobId = when (submitRes) {
            is AppResult.Success -> submitRes.value.jobId
            is AppResult.Failure -> {
                val failed = entity.copy(
                    status = DocumentStatus.FAILED.name,
                    error = submitRes.error.toString(),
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
                    error = pollRes.error.toString(),
                    updatedAt = clock(),
                )
                dao.update(failed)
                return failed
            }
        }

        val resultsRes = api.getJobResults(apiKey, jobId)
        return when (resultsRes) {
            is AppResult.Success -> {
                val (markdown, pages) = api.extractMarkdownFromResults(resultsRes.value)
                val done = processing.copy(
                    status = DocumentStatus.DONE.name,
                    markdown = markdown,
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
                    error = resultsRes.error.toString(),
                    updatedAt = clock(),
                )
                dao.update(failed)
                failed
            }
        }
    }
}
