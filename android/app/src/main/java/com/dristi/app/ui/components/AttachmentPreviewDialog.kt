package com.dristi.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dristi.app.R
import com.dristi.app.data.chat.MessageAttachment
import com.dristi.app.ui.theme.DristiRadii
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Compact clickable attachment preview embedded inside a sent user message bubble.
 */
@Composable
fun MessageAttachmentPreview(
    attachment: MessageAttachment,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)

    if (attachment.isImage) {
        val thumbnail by rememberDecodedBitmap(attachment.localPath, maxEdgePx = 640)
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(14.dp))
                .background(surfaceColor)
                .border(0.5.dp, borderColor, RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClick = onClick),
        ) {
            if (thumbnail != null && !thumbnail!!.isRecycled) {
                Image(
                    bitmap = thumbnail!!.asImageBitmap(),
                    contentDescription = attachment.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(156.dp)
                        .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_photo),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AttachmentBadge(label = "IMG", isMarkdown = false)
                Text(
                    text = attachment.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    } else {
        val badgeLabel = when {
            attachment.isMarkdown -> "MD"
            attachment.isPlainText -> "TXT"
            attachment.title.lowercase().endsWith(".pdf") -> "PDF"
            else -> "FILE"
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = surfaceColor,
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .border(0.5.dp, borderColor, RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onClick),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AttachmentBadge(label = badgeLabel, isMarkdown = attachment.isMarkdown)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = attachment.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (attachment.canPreview) "Tap to preview" else attachment.mimeType,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentBadge(
    label: String,
    isMarkdown: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isMarkdown) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (isMarkdown) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}

/**
 * Full-screen preview modal supporting Image (zoom/pan), Markdown (Rendered + Raw toggle),
 * and Plain Text (scrollable selectable monospace).
 */
@Composable
fun AttachmentPreviewDialog(
    attachment: MessageAttachment,
    onDismiss: () -> Unit,
    fallbackTextLoader: (suspend (String) -> String?)? = null,
) {
    val context = LocalContext.current
    var showRawMarkdown by remember(attachment.id) { mutableStateOf(false) }
    var loadedText by remember(attachment.id) { mutableStateOf<String?>(null) }
    var isLoadingText by remember(attachment.id) { mutableStateOf(!attachment.isImage) }
    var loadError by remember(attachment.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(attachment.id, attachment.localPath) {
        if (!attachment.isImage) {
            isLoadingText = true
            loadError = null
            val text = withContext(Dispatchers.IO) {
                val path = attachment.localPath
                val fromFile = if (!path.isNullOrBlank()) {
                    val file = File(path)
                    if (file.exists() && file.canRead()) {
                        runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                    } else {
                        null
                    }
                } else {
                    null
                }
                fromFile ?: fallbackTextLoader?.invoke(attachment.id)
            }
            if (text != null) {
                loadedText = text
            } else {
                loadError = "Unable to load preview for this file."
            }
            isLoadingText = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val bgColor = if (attachment.isImage) Color(0xFF0A0A0A) else MaterialTheme.colorScheme.background
        val fgColor = if (attachment.isImage) Color.White else MaterialTheme.colorScheme.onBackground
        val subColor = if (attachment.isImage) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = bgColor,
            contentColor = fgColor,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close preview",
                            tint = fgColor,
                        )
                    }
                    val badge = when {
                        attachment.isImage -> "IMG"
                        attachment.isMarkdown -> "MD"
                        attachment.isPlainText -> "TXT"
                        else -> "FILE"
                    }
                    AttachmentBadge(label = badge, isMarkdown = attachment.isMarkdown)
                    Text(
                        text = attachment.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = fgColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!attachment.isImage && !loadedText.isNullOrEmpty()) {
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText(attachment.title, loadedText.orEmpty()))
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_copy),
                                contentDescription = "Copy text",
                                tint = subColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                // Rendered vs Raw toggle specifically for Markdown previews
                if (attachment.isMarkdown) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModeTogglePill(
                            label = "Preview",
                            selected = !showRawMarkdown,
                            onClick = { showRawMarkdown = false },
                        )
                        ModeTogglePill(
                            label = "Raw",
                            selected = showRawMarkdown,
                            onClick = { showRawMarkdown = true },
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        loadedText?.let { text ->
                            Text(
                                text = "${text.lines().size} lines",
                                style = MaterialTheme.typography.labelSmall,
                                color = subColor,
                            )
                        }
                    }
                }

                HorizontalDivider(
                    color = if (attachment.isImage) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.outlineVariant,
                )

                // Body
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    when {
                        attachment.isImage -> ZoomableImagePreview(localPath = attachment.localPath)
                        isLoadingText -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.dp)
                        }
                        loadError != null -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = loadError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = subColor,
                            )
                        }
                        attachment.isMarkdown && !showRawMarkdown -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                MarkdownText(
                                    markdown = loadedText.orEmpty().ifBlank { "_Empty markdown file_" },
                                    color = fgColor,
                                    baseStyle = MaterialTheme.typography.bodyLarge,
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                            }
                        }
                        else -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = loadedText.orEmpty().ifBlank { "(Empty file)" },
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = fgColor,
                                    )
                                }
                                Spacer(modifier = Modifier.height(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeTogglePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(DristiRadii.Pill),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier
            .clip(RoundedCornerShape(DristiRadii.Pill))
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ZoomableImagePreview(localPath: String?) {
    val bitmap by rememberDecodedBitmap(localPath, maxEdgePx = 2048)
    var scale by remember(localPath) { mutableFloatStateOf(1f) }
    var offset by remember(localPath) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(localPath) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = 1f
                        offset = Offset.Zero
                    },
                )
            }
            .pointerInput(localPath) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    offset = if (newScale > 1f) offset + pan else Offset.Zero
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null && !bitmap!!.isRecycled -> Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "Attached image preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            )
            else -> Text(
                text = "Image preview unavailable",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun rememberDecodedBitmap(
    localPath: String?,
    maxEdgePx: Int,
) = remember(localPath, maxEdgePx) { mutableStateOf<Bitmap?>(null) }.also { state ->
    LaunchedEffect(localPath, maxEdgePx) {
        state.value = withContext(Dispatchers.IO) {
            if (localPath.isNullOrBlank()) return@withContext null
            val file = File(localPath)
            if (!file.exists()) return@withContext null
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxEdgePx) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
            }.getOrNull()
        }
    }
}
