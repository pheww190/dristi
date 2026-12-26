package com.dristi.app.data.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

object ToolTraceJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(records: List<ToolCallRecord>): String {
        if (records.isEmpty()) return "[]"
        return buildJsonArray {
            records.forEach { r ->
                add(
                    buildJsonObject {
                        put("id", r.id)
                        put("callId", r.callId)
                        put("toolName", r.toolName)
                        put("argumentsJson", r.argumentsJson)
                        put("resultText", r.resultText.take(2_000))
                        put("status", r.status.name)
                        if (r.errorCode != null) put("errorCode", r.errorCode)
                        put("durationMs", r.durationMs)
                        put("orderIndex", r.orderIndex)
                        put("createdAt", r.createdAt)
                    },
                )
            }
        }.toString()
    }

    fun decode(raw: String?): List<ToolCallRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.parseToJsonElement(raw).jsonArray.mapIndexedNotNull { idx, elem ->
                val obj = elem.jsonObject
                obj.toToolCallRecord(idx)
            }
        }.getOrDefault(emptyList())
    }

    private fun JsonObject.toToolCallRecord(fallbackIndex: Int): ToolCallRecord? {
        val toolName = this["toolName"]?.jsonPrimitive?.contentOrNull ?: return null
        val statusName = this["status"]?.jsonPrimitive?.contentOrNull
        return ToolCallRecord(
            id = this["id"]?.jsonPrimitive?.contentOrNull ?: "tc_$fallbackIndex",
            callId = this["callId"]?.jsonPrimitive?.contentOrNull ?: "call_$fallbackIndex",
            toolName = toolName,
            argumentsJson = this["argumentsJson"]?.jsonPrimitive?.contentOrNull ?: "{}",
            resultText = this["resultText"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            status = runCatching { ToolCallStatus.valueOf(statusName.orEmpty()) }
                .getOrDefault(ToolCallStatus.FAILED),
            errorCode = this["errorCode"]?.jsonPrimitive?.contentOrNull,
            durationMs = this["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            orderIndex = this["orderIndex"]?.jsonPrimitive?.intOrNull ?: fallbackIndex,
            createdAt = this["createdAt"]?.jsonPrimitive?.longOrNull ?: 0L,
        )
    }
}
