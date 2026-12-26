package com.dristi.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dristi.app.R
import com.dristi.app.data.chat.ToolCallRecord
import com.dristi.app.data.chat.ToolCallStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

private val prettyJson = Json { prettyPrint = true }

@Composable
fun ToolTraceDropdown(
    reasoning: String?,
    toolCalls: List<ToolCallRecord>,
    modifier: Modifier = Modifier,
    activeToolName: String? = null,
    initiallyExpanded: Boolean = false,
) {
    val hasReasoning = !reasoning.isNullOrBlank()
    val hasTools = toolCalls.isNotEmpty()
    val hasActiveTool = !activeToolName.isNullOrBlank()
    if (!hasReasoning && !hasTools && !hasActiveTool) return

    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "trace_chevron",
    )

    val hasIssue = toolCalls.any {
        it.status == ToolCallStatus.FAILED || it.status == ToolCallStatus.PERMISSION_DENIED
    }
    val hasRunning = hasActiveTool || toolCalls.any { it.status == ToolCallStatus.RUNNING }
    val statusGlyph = when {
        hasRunning -> "…"
        hasIssue -> "✗"
        else -> "✓"
    }

    val summaryText = when {
        hasActiveTool -> stringResource(R.string.trace_running_tool, activeToolName.orEmpty())
        hasReasoning && toolCalls.size == 1 -> stringResource(R.string.trace_thought_and_tools_one_summary, statusGlyph)
        hasReasoning && toolCalls.size > 1 -> stringResource(R.string.trace_thought_and_tools_summary, toolCalls.size, statusGlyph)
        hasReasoning -> stringResource(R.string.trace_thought_only)
        toolCalls.size == 1 -> stringResource(R.string.trace_tools_one_summary, statusGlyph)
        else -> stringResource(R.string.trace_tools_summary, toolCalls.size, statusGlyph)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(
                        if (hasTools || hasActiveTool) R.drawable.ic_tools else R.drawable.ic_description,
                    ),
                    contentDescription = null,
                    tint = if (hasIssue) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (hasIssue) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = stringResource(
                        if (expanded) R.string.cd_collapse_section else R.string.cd_expand_section,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(chevronRotation),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (hasReasoning) {
                        CollapsibleTraceSection(
                            label = stringResource(R.string.trace_thinking_label),
                            initiallyExpanded = true,
                        ) {
                            Text(
                                text = reasoning.orEmpty(),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    lineHeight = 18.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                            )
                        }
                    }

                    if (hasTools) {
                        CollapsibleTraceSection(
                            label = stringResource(R.string.trace_tools_label),
                            initiallyExpanded = true,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                toolCalls.forEachIndexed { index, call ->
                                    ToolCallEntry(
                                        record = call,
                                        initiallyExpanded = toolCalls.size == 1 || index == toolCalls.lastIndex,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleTraceSection(
    label: String,
    initiallyExpanded: Boolean = true,
    content: @Composable () -> Unit,
) {
    var sectionExpanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (sectionExpanded) 180f else 0f,
        label = "section_chevron_$label",
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { sectionExpanded = !sectionExpanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painter = painterResource(R.drawable.ic_chevron_down),
                contentDescription = stringResource(
                    if (sectionExpanded) R.string.cd_collapse_section else R.string.cd_expand_section,
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(chevronRotation),
            )
        }
        AnimatedVisibility(visible = sectionExpanded) {
            content()
        }
    }
}

@Composable
private fun ToolCallEntry(
    record: ToolCallRecord,
    initiallyExpanded: Boolean = true,
) {
    var itemExpanded by remember(record.id, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val itemChevron by animateFloatAsState(
        targetValue = if (itemExpanded) 180f else 0f,
        label = "tool_chevron_${record.id}",
    )
    val (statusRes, statusContainer, statusContent) = when (record.status) {
        ToolCallStatus.RUNNING -> Triple(
            R.string.trace_status_running,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        ToolCallStatus.SUCCESS -> Triple(
            R.string.trace_status_success,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurface,
        )
        ToolCallStatus.PERMISSION_DENIED -> Triple(
            R.string.trace_status_denied,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        ToolCallStatus.FAILED -> Triple(
            R.string.trace_status_failed,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }

    val formattedArgs = remember(record.argumentsJson) { formatJsonSafely(record.argumentsJson) }
    val monoStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colorScheme.onSurface,
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { itemExpanded = !itemExpanded },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = record.toolName,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (record.durationMs > 0L) {
                    Text(
                        text = stringResource(R.string.trace_duration_ms, record.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusContainer,
                    contentColor = statusContent,
                ) {
                    Text(
                        text = stringResource(statusRes),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = stringResource(
                        if (itemExpanded) R.string.cd_collapse_section else R.string.cd_expand_section,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(itemChevron),
                )
            }

            AnimatedVisibility(visible = itemExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.trace_arguments_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formattedArgs,
                            style = monoStyle,
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                    }

                    if (record.resultText.isNotBlank()) {
                        val truncated = record.resultText.length > MAX_TRACE_RESULT_CHARS
                        val displayResult = if (truncated) {
                            record.resultText.take(MAX_TRACE_RESULT_CHARS) + stringResource(R.string.trace_truncated_suffix)
                        } else {
                            record.resultText
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.trace_result_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = displayResult,
                                style = monoStyle.copy(
                                    color = if (record.status == ToolCallStatus.SUCCESS || record.status == ToolCallStatus.RUNNING) {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val MAX_TRACE_RESULT_CHARS = 600

private fun formatJsonSafely(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "{}"
    return runCatching {
        val element: JsonElement = prettyJson.parseToJsonElement(trimmed)
        prettyJson.encodeToString(JsonElement.serializer(), element)
    }.getOrDefault(trimmed)
}
