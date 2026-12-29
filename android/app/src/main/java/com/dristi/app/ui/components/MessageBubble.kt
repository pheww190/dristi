package com.dristi.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dristi.app.R
import com.dristi.app.data.chat.ChatMessage
import com.dristi.app.data.chat.MessageAttachment
import com.dristi.app.data.chat.MessageStatus
import com.dristi.app.data.chat.Role as MessageRole
import com.dristi.app.ui.theme.dristiLogoRes

@Composable
fun MessageBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    onReply: (() -> Unit)? = null,
    onAttachmentClick: ((MessageAttachment) -> Unit)? = null,
) {
    val isUser = message.role == MessageRole.USER
    val isError = message.status == MessageStatus.ERROR
    val maxBubbleWidth = (LocalConfiguration.current.screenWidthDp * 0.80f).dp
    val hasTrace = !isUser && (!message.reasoning.isNullOrBlank() || message.toolCalls.isNotEmpty())

    val bubbleShape = if (isUser) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 20.dp)
    }

    val containerColor = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        isUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val contentColor = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!isUser) {
            AssistantAvatar()
            Spacer(modifier = Modifier.width(8.dp))
        }

        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        ) {
            if (hasTrace) {
                ToolTraceDropdown(
                    reasoning = message.reasoning,
                    toolCalls = message.toolCalls,
                    modifier = Modifier.widthIn(max = maxBubbleWidth),
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            Surface(
                modifier = Modifier.widthIn(max = maxBubbleWidth),
                shape = bubbleShape,
                color = containerColor,
                contentColor = contentColor,
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    val attachment = message.attachment
                    if (isUser && attachment != null) {
                        MessageAttachmentPreview(
                            attachment = attachment,
                            onClick = { onAttachmentClick?.invoke(attachment) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (message.text.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                    if (isUser || isError) {
                        if (message.text.isNotBlank()) {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    } else {
                        MarkdownText(
                            markdown = message.text,
                            color = contentColor,
                            baseStyle = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    if (isError && onRetry != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.action_retry),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                Text(
                    text = formatMessageTime(message.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onReply != null && !isError) {
                    val replyTint = MaterialTheme.colorScheme.onSurfaceVariant
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClick = onReply)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Canvas(modifier = Modifier.size(12.dp)) {
                            val w = size.width
                            val h = size.height
                            val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            val head = Path().apply {
                                moveTo(w * 0.42f, h * 0.18f)
                                lineTo(w * 0.12f, h * 0.45f)
                                lineTo(w * 0.42f, h * 0.72f)
                            }
                            drawPath(head, color = replyTint, style = stroke)
                            val tail = Path().apply {
                                moveTo(w * 0.14f, h * 0.45f)
                                lineTo(w * 0.62f, h * 0.45f)
                                quadraticTo(w * 0.88f, h * 0.45f, w * 0.88f, h * 0.80f)
                            }
                            drawPath(tail, color = replyTint, style = stroke)
                        }
                        Text(
                            text = "Reply",
                            style = MaterialTheme.typography.labelSmall,
                            color = replyTint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AssistantAvatar(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(dristiLogoRes()),
        contentDescription = stringResource(R.string.app_name),
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape),
    )
}
