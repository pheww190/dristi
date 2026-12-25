package com.dristi.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dristi.app.R
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.platform.permissions.PermissionState

@Composable
fun PermissionRow(
    permission: String?,
    specialAccess: SpecialAccess,
    permissionState: PermissionState,
    onGrantClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val requiresPermission = permission != null || specialAccess != SpecialAccess.NONE
    val isGranted = permissionState == PermissionState.Granted

    val label = when {
        !requiresPermission -> stringResource(R.string.tools_permission_none)
        isGranted -> stringResource(R.string.tools_permission_granted)
        specialAccess == SpecialAccess.DND -> stringResource(
            R.string.tools_permission_needed,
            stringResource(R.string.tools_special_dnd),
        )
        specialAccess == SpecialAccess.NOTIFICATION_LISTENER -> stringResource(
            R.string.tools_permission_needed,
            stringResource(R.string.tools_special_notifications),
        )
        else -> stringResource(
            R.string.tools_permission_needed,
            permission.orEmpty().substringAfterLast('.'),
        )
    }

    val badgeColor = when {
        !requiresPermission || isGranted -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val badgeContentColor = when {
        !requiresPermission || isGranted -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onErrorContainer
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = badgeColor,
            contentColor = badgeContentColor,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (!requiresPermission || isGranted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (requiresPermission && !isGranted) {
            val actionText = if (
                specialAccess != SpecialAccess.NONE || permissionState == PermissionState.PermanentlyDenied
            ) {
                stringResource(R.string.action_open_settings)
            } else {
                stringResource(R.string.action_grant)
            }
            TextButton(onClick = onGrantClick) {
                Text(text = actionText, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
