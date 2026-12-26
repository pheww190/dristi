package com.dristi.app.platform.tools

import com.dristi.app.core.error.AppError
import com.dristi.app.data.chat.ChatRepository
import com.dristi.app.data.chat.Role
import com.dristi.app.data.documents.DocumentRepository
import com.dristi.app.data.notes.NoteRepository
import com.dristi.app.data.scheduler.TaskRepository
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.currentConversationId
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Always-available, strictly active-chat-scoped inspection tool so lightweight Lively turns
 * only pull tool traces, schedules, and documents from the current conversation on demand.
 */
class ChatInternalsTool(
    private val chatRepository: ChatRepository,
    private val taskRepository: TaskRepository,
    private val noteRepository: NoteRepository,
    private val documentRepository: DocumentRepository,
) : Tool {
    override val name = "chat_internals"
    override val permissionId = ToolPermissions.NONE
    override val description = "Inspects heavy metadata strictly belonging to the current chat: past tool calls (with the triggering user prompt, args, and result), schedules/device items created from this chat, and attached documents (call get_document for full text)."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false

    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "conversation_id" to JsonSchema.stringProp("Optional; if provided it must match the current chat ID."),
            "section" to JsonSchema.enumStringProp(
                "Which section to return.",
                listOf("all", "tools", "schedules", "documents"),
            ),
        ),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val activeId = currentConversationId()
            ?: return ToolResult.Failure(
                AppError.ToolFailed(name, "No active chat context available for chat_internals."),
            )
        val requestedId = (args["conversation_id"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (requestedId != null && requestedId != activeId) {
            return ToolResult.Failure(
                AppError.PermissionDenied("chat_internals is strictly scoped to the active chat"),
            )
        }

        val section = (args["section"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()
            ?.takeIf { it.isNotEmpty() } ?: "all"
        val includeTools = section == "all" || section == "tools"
        val includeSchedules = section == "all" || section == "schedules"
        val includeDocuments = section == "all" || section == "documents"

        val result = buildJsonObject {
            put("conversation_id", activeId)
            put("section", section)

            if (includeTools) {
                val messages = chatRepository.getMessagesOnce(activeId)
                put(
                    "tools",
                    buildJsonArray {
                        var lastUserPrompt = ""
                        for (msg in messages) {
                            if (msg.role == Role.USER) {
                                lastUserPrompt = msg.text
                            }
                            for (tc in msg.toolCalls) {
                                add(
                                    buildJsonObject {
                                        put("tool_name", tc.toolName)
                                        put("user_prompt", lastUserPrompt.take(MAX_PREVIEW_CHARS))
                                        put("arguments", tc.argumentsJson.take(MAX_PREVIEW_CHARS))
                                        put("result", tc.resultText.take(MAX_PREVIEW_CHARS))
                                        put("status", tc.status.name)
                                    },
                                )
                            }
                        }
                    },
                )
            }

            if (includeSchedules) {
                val aiTasks = taskRepository.getScheduledTasksByConversation(activeId)
                val offlineTasks = taskRepository.getOfflineTasksByConversation(activeId)
                val deviceItems = taskRepository.getDeviceItemsByConversation(activeId)
                val notes = noteRepository.getByConversation(activeId)
                put(
                    "schedules",
                    buildJsonObject {
                        put(
                            "scheduled_tasks",
                            buildJsonArray {
                                for (task in aiTasks) {
                                    add(
                                        buildJsonObject {
                                            put("id", task.id)
                                            put("title", task.title)
                                            put("enabled", task.enabled)
                                            put("schedule_kind", task.scheduleKind)
                                            put("last_status", task.lastStatus)
                                        },
                                    )
                                }
                            },
                        )
                        put(
                            "offline_tasks",
                            buildJsonArray {
                                for (task in offlineTasks) {
                                    add(
                                        buildJsonObject {
                                            put("id", task.id)
                                            put("title", task.title)
                                            put("tool_name", task.toolName)
                                            put("enabled", task.enabled)
                                            put("last_status", task.lastStatus)
                                        },
                                    )
                                }
                            },
                        )
                        put(
                            "device_items",
                            buildJsonArray {
                                for (item in deviceItems) {
                                    add(
                                        buildJsonObject {
                                            put("id", item.id)
                                            put("kind", item.kind)
                                            put("title", item.title)
                                            item.timeMs?.let { put("time", IsoTimeParser.formatIso(it)) }
                                            put("status", item.status)
                                        },
                                    )
                                }
                            },
                        )
                        put(
                            "notes",
                            buildJsonArray {
                                for (note in notes) {
                                    add(
                                        buildJsonObject {
                                            put("id", note.id)
                                            put("title", note.title)
                                            note.remindAt?.let { put("remind_at", IsoTimeParser.formatIso(it)) }
                                            put("reminder_state", note.reminderState)
                                        },
                                    )
                                }
                            },
                        )
                    },
                )
            }

            if (includeDocuments) {
                val docs = documentRepository.getByConversation(activeId)
                put(
                    "documents",
                    buildJsonArray {
                        for (doc in docs) {
                            add(
                                buildJsonObject {
                                    put("id", doc.id)
                                    put("title", doc.title)
                                    put("mime_type", doc.mimeType)
                                    put("status", doc.status)
                                    doc.pageCount?.let { put("page_count", it) }
                                },
                            )
                        }
                    },
                )
            }
        }
        return ToolResult.Success(result.toString())
    }

    companion object {
        private const val MAX_PREVIEW_CHARS = 500
    }
}
