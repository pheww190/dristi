package com.dristi.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dristi.app.R
import com.dristi.app.core.error.toUserMessage
import com.dristi.app.data.voice.VoiceOutputMode
import com.dristi.app.domain.voice.VoiceSessionSnapshot
import com.dristi.app.domain.voice.VoiceSessionState

@Composable
fun VoiceSessionBar(
    snapshot: VoiceSessionSnapshot,
    onStopClick: () -> Unit,
    onRetryClick: () -> Unit,
    onToggleOutputMode: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isError = snapshot.state == VoiceSessionState.ERROR

    val containerColor by animateColorAsState(
        targetValue = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        label = "voice_bar_bg",
    )
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val statusLabel = when (snapshot.state) {
        VoiceSessionState.CONNECTING -> stringResource(R.string.voice_state_connecting)
        VoiceSessionState.LISTENING -> stringResource(R.string.voice_state_listening)
        VoiceSessionState.PROCESSING -> stringResource(R.string.voice_state_processing)
        VoiceSessionState.SPEAKING -> stringResource(R.string.voice_state_speaking)
        VoiceSessionState.ERROR -> stringResource(R.string.voice_state_error)
        VoiceSessionState.STOPPED -> stringResource(R.string.voice_state_stopped)
        VoiceSessionState.IDLE -> ""
    }

    val infiniteTransition = rememberInfiniteTransition(label = "voice_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "voice_pulse_scale",
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (snapshot.state) {
                VoiceSessionState.CONNECTING, VoiceSessionState.PROCESSING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                VoiceSessionState.LISTENING -> {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
                VoiceSessionState.SPEAKING -> {
                    Icon(
                        painter = painterResource(R.drawable.ic_live),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(20.dp)
                            .scale(pulseScale),
                    )
                }
                VoiceSessionState.ERROR -> {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error),
                    )
                }
                VoiceSessionState.IDLE, VoiceSessionState.STOPPED -> Unit
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isError) {
                        val langChip = snapshot.detectedLanguageCode
                            ?: if (snapshot.autoDetectLanguage) stringResource(R.string.voice_chip_auto) else null
                        if (!langChip.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Text(
                                    text = langChip,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = secondaryColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (snapshot.outputMode == VoiceOutputMode.ENGLISH_TRANSLITERATED) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onToggleOutputMode),
                        ) {
                            Text(
                                text = stringResource(
                                    if (snapshot.outputMode == VoiceOutputMode.ENGLISH_TRANSLITERATED) {
                                        R.string.voice_chip_english
                                    } else {
                                        R.string.voice_chip_native
                                    },
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (snapshot.outputMode == VoiceOutputMode.ENGLISH_TRANSLITERATED) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    secondaryColor
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                val detailText = when {
                    isError -> snapshot.error?.toUserMessage(context)
                    snapshot.partialTranscript.isNotBlank() -> snapshot.partialTranscript
                    snapshot.state == VoiceSessionState.LISTENING ->
                        stringResource(R.string.voice_partial_placeholder)
                    else -> null
                }

                if (!detailText.isNullOrBlank()) {
                    Text(
                        text = detailText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontStyle = if (!isError && snapshot.partialTranscript.isNotBlank()) {
                                FontStyle.Italic
                            } else {
                                FontStyle.Normal
                            },
                        ),
                        color = secondaryColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (isError) {
                TextButton(onClick = onRetryClick) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_retry),
                        color = contentColor,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            IconButton(
                onClick = onStopClick,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.cd_voice_stop),
                    tint = secondaryColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
