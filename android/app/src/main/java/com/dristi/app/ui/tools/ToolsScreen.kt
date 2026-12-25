package com.dristi.app.ui.tools

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dristi.app.R
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.platform.permissions.PermissionChecker
import com.dristi.app.platform.permissions.PermissionState
import com.dristi.app.ui.components.ConfirmDialog
import com.dristi.app.ui.components.EmptyState
import com.dristi.app.ui.components.ToolCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(
    uiState: ToolsUiState,
    permissionChecker: PermissionChecker,
    onRefreshPermissions: (Activity?) -> Unit,
    onPermissionRequested: (String, Activity?) -> Unit,
    onParamChange: (toolName: String, key: String, value: String) -> Unit,
    onFormatArgsSummary: (String) -> String,
    onRunTool: (String) -> Unit,
    onBackClick: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    var pendingPermission by remember { mutableStateOf<String?>(null) }
    var confirmTool by remember { mutableStateOf<ToolItem?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        val perm = pendingPermission
        if (perm != null) {
            onPermissionRequested(perm, activity)
            pendingPermission = null
        } else {
            onRefreshPermissions(activity)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions(activity)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                title = { Text(stringResource(R.string.tools_title)) },
            )
        },
    ) { innerPadding ->
        if (uiState.tools.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.tools_empty),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                items(uiState.tools, key = { it.name }) { item ->
                    ToolCard(
                        item = item,
                        onParamChange = { key, value -> onParamChange(item.name, key, value) },
                        onGrantClick = {
                            when {
                                item.specialAccess != SpecialAccess.NONE -> {
                                    permissionChecker.buildSpecialAccessIntent(item.specialAccess)
                                        ?.let { context.startActivity(it) }
                                }
                                item.permission != null && item.permissionState == PermissionState.PermanentlyDenied -> {
                                    context.startActivity(permissionChecker.buildAppSettingsIntent())
                                }
                                item.permission != null -> {
                                    pendingPermission = item.permission
                                    permissionLauncher.launch(item.permission)
                                }
                            }
                        },
                        onRunClick = {
                            if (item.stateChanging) {
                                confirmTool = item
                            } else {
                                onRunTool(item.name)
                            }
                        },
                    )
                }
            }
        }
    }

    confirmTool?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.tools_confirm_title, target.name),
            message = stringResource(
                R.string.tools_confirm_message,
                target.name,
                onFormatArgsSummary(target.name),
            ),
            confirmLabel = stringResource(R.string.action_confirm),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = {
                onRunTool(target.name)
                confirmTool = null
            },
            onDismiss = { confirmTool = null },
        )
    }
}
