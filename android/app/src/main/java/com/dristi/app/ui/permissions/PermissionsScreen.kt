package com.dristi.app.ui.permissions

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dristi.app.R
import com.dristi.app.domain.tools.AndroidPermissionSpec
import com.dristi.app.domain.tools.PermissionCategory
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.ToolPermission
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.platform.permissions.PermissionChecker
import com.dristi.app.platform.permissions.PermissionState
import com.dristi.app.ui.theme.DristiRadii

@Composable
fun PermissionsScreen(
    enabledToolPermissionIds: Set<String>,
    permissionChecker: PermissionChecker,
    onSetToolPermission: (permissionId: String, enabled: Boolean) -> Unit,
    onBackClick: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }

    var androidExpanded by remember { mutableStateOf(false) }
    var toolsExpanded by remember { mutableStateOf(false) }

    var pendingRuntimePermission by remember { mutableStateOf<String?>(null) }
    var pendingEnableToolId by remember { mutableStateOf<String?>(null) }
    var pendingSpecialEnable by remember { mutableStateOf<Pair<String, SpecialAccess>?>(null) }
    var pendingSettingsEnable by remember { mutableStateOf<Pair<String, String>?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        pendingRuntimePermission?.let { permissionChecker.markAsked(it) }
        val toolId = pendingEnableToolId
        if (granted && toolId != null) {
            onSetToolPermission(toolId, true)
        }
        pendingRuntimePermission = null
        pendingEnableToolId = null
        refreshTick++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
                pendingSpecialEnable?.let { (toolId, access) ->
                    if (permissionChecker.getSpecialAccessState(access) == PermissionState.Granted) {
                        onSetToolPermission(toolId, true)
                    }
                    pendingSpecialEnable = null
                }
                pendingSettingsEnable?.let { (toolId, osPermission) ->
                    if (permissionChecker.isRuntimeGranted(osPermission)) {
                        onSetToolPermission(toolId, true)
                    }
                    pendingSettingsEnable = null
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val query = searchQuery.trim()
    val searchPlaceholder = stringResource(R.string.permissions_search_placeholder)

    // Tool-permission toggles surfaced in UI today: Notifications only (grouped inside Tool permissions).
    val surfacedToolCategories = remember { setOf(PermissionCategory.NOTIFICATIONS) }

    val allAndroidSpecs = ToolPermissions.androidPermissions
    val allSurfacedTools = remember(surfacedToolCategories) {
        ToolPermissions.all.filter { it.category in surfacedToolCategories }
    }

    val androidGrantedCount = remember(allAndroidSpecs, refreshTick) {
        allAndroidSpecs.count { spec ->
            osSpecState(spec, permissionChecker, activity) == PermissionState.Granted
        }
    }
    val toolsEnabledCount = remember(allSurfacedTools, enabledToolPermissionIds) {
        allSurfacedTools.count { it.id in enabledToolPermissionIds }
    }

    val androidGroups = PermissionCategory.entries.mapNotNull { category ->
        val categoryLabel = stringResource(category.labelRes)
        val categoryMatches = query.isEmpty() || categoryLabel.contains(query, ignoreCase = true)
        val items = ToolPermissions.androidPermissionsFor(category).filter { spec ->
            categoryMatches ||
                resources.getString(spec.titleRes).contains(query, ignoreCase = true) ||
                resources.getString(spec.descriptionRes).contains(query, ignoreCase = true)
        }
        if (items.isEmpty()) null else Triple(category, categoryLabel, items)
    }

    val toolGroups = PermissionCategory.entries
        .filter { it in surfacedToolCategories }
        .mapNotNull { category ->
            val categoryLabel = stringResource(category.labelRes)
            val categoryMatches = query.isEmpty() || categoryLabel.contains(query, ignoreCase = true)
            val items = ToolPermissions.toolPermissionsFor(category).filter { tool ->
                categoryMatches ||
                    resources.getString(tool.titleRes).contains(query, ignoreCase = true) ||
                    resources.getString(tool.descriptionRes).contains(query, ignoreCase = true)
            }
            if (items.isEmpty()) null else Triple(category, categoryLabel, items)
        }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.permissions_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        searchExpanded = !searchExpanded
                        if (!searchExpanded) searchQuery = ""
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (searchExpanded) Icons.Outlined.Close else Icons.Outlined.Search,
                        contentDescription = stringResource(
                            if (searchExpanded) R.string.cd_close_search else R.string.cd_search,
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AnimatedVisibility(visible = searchExpanded) {
                Surface(
                    shape = RoundedCornerShape(DristiRadii.Pill),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = searchPlaceholder,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { contentDescription = searchPlaceholder },
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.cd_close_search),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Dropdown 1: Android permissions (all OS permissions grouped by category inside)
            if (androidGroups.isNotEmpty()) {
                val showAndroidExpanded = if (query.isNotEmpty()) true else androidExpanded
                PermissionSectionDropdown(
                    title = stringResource(R.string.permissions_android_section),
                    subtitle = stringResource(
                        R.string.permissions_summary_granted,
                        androidGrantedCount,
                        allAndroidSpecs.size,
                    ),
                    expanded = showAndroidExpanded,
                    onToggleExpand = { androidExpanded = !androidExpanded },
                ) {
                    androidGroups.forEachIndexed { groupIndex, (_, categoryLabel, items) ->
                        if (groupIndex > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        CategorySubHeader(label = categoryLabel)
                        items.forEachIndexed { itemIndex, spec ->
                            if (itemIndex > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                            val state = remember(spec, refreshTick) {
                                osSpecState(spec, permissionChecker, activity)
                            }
                            val isAutoGranted = spec.specialAccess == SpecialAccess.NONE && !spec.requiresRuntimePrompt
                            AndroidPermissionToggleRow(
                                spec = spec,
                                state = state,
                                isAutoGranted = isAutoGranted,
                                onToggle = {
                                    when {
                                        isAutoGranted -> Unit
                                        spec.specialAccess != SpecialAccess.NONE -> {
                                            permissionChecker.buildSpecialAccessIntent(spec.specialAccess)
                                                ?.let { context.startActivity(it) }
                                        }
                                        state == PermissionState.Granted -> {
                                            context.startActivity(permissionChecker.buildAppSettingsIntent())
                                        }
                                        spec.permission != null &&
                                            spec.requiresRuntimePrompt &&
                                            state != PermissionState.PermanentlyDenied -> {
                                            pendingRuntimePermission = spec.permission
                                            pendingEnableToolId = null
                                            permissionLauncher.launch(spec.permission)
                                        }
                                        else -> {
                                            context.startActivity(permissionChecker.buildAppSettingsIntent())
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // Dropdown 2: Tool permissions (tool toggles grouped by category inside)
            if (toolGroups.isNotEmpty()) {
                val showToolsExpanded = if (query.isNotEmpty()) true else toolsExpanded
                PermissionSectionDropdown(
                    title = stringResource(R.string.permissions_tool_section),
                    subtitle = stringResource(
                        R.string.permissions_summary_enabled,
                        toolsEnabledCount,
                        allSurfacedTools.size,
                    ),
                    expanded = showToolsExpanded,
                    onToggleExpand = { toolsExpanded = !toolsExpanded },
                ) {
                    toolGroups.forEachIndexed { groupIndex, (_, categoryLabel, items) ->
                        if (groupIndex > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        CategorySubHeader(label = categoryLabel)
                        items.forEachIndexed { itemIndex, toolPerm ->
                            if (itemIndex > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                            val enabled = toolPerm.id in enabledToolPermissionIds
                            val osState = remember(toolPerm, refreshTick) {
                                toolOsState(toolPerm, permissionChecker, activity)
                            }
                            ToolPermissionToggleRow(
                                toolPermission = toolPerm,
                                enabled = enabled,
                                osGranted = osState == PermissionState.Granted,
                                onToggle = { turnOn ->
                                    if (!turnOn) {
                                        onSetToolPermission(toolPerm.id, false)
                                    } else if (osState == PermissionState.Granted) {
                                        onSetToolPermission(toolPerm.id, true)
                                    } else {
                                        requestOsForTool(
                                            toolPerm = toolPerm,
                                            osState = osState,
                                            onLaunchRuntime = { perm ->
                                                pendingRuntimePermission = perm
                                                pendingEnableToolId = toolPerm.id
                                                permissionLauncher.launch(perm)
                                            },
                                            onOpenSpecialSettings = { access ->
                                                pendingSpecialEnable = toolPerm.id to access
                                                permissionChecker.buildSpecialAccessIntent(access)
                                                    ?.let { context.startActivity(it) }
                                            },
                                            onOpenAppSettings = { perm ->
                                                pendingSettingsEnable = toolPerm.id to perm
                                                context.startActivity(
                                                    permissionChecker.buildAppSettingsIntent(),
                                                )
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (androidGroups.isEmpty() && toolGroups.isEmpty() && query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.permissions_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PermissionSectionDropdown(
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    content: @Composable () -> Unit,
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "section_expand_$title",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(DristiRadii.Card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clickable(role = Role.Button, onClick = onToggleExpand)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = stringResource(
                        if (expanded) R.string.cd_collapse_section else R.string.cd_expand_section,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(chevronRotation),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    content()
                }
            }
        }
    }
}

@Composable
private fun CategorySubHeader(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun AndroidPermissionToggleRow(
    spec: AndroidPermissionSpec,
    state: PermissionState,
    isAutoGranted: Boolean,
    onToggle: () -> Unit,
) {
    val isGranted = state == PermissionState.Granted || isAutoGranted
    val statusText = when {
        isAutoGranted -> stringResource(R.string.permissions_status_always_allowed)
        isGranted -> stringResource(R.string.permissions_status_granted)
        state == PermissionState.PermanentlyDenied -> stringResource(R.string.permissions_status_blocked)
        else -> stringResource(R.string.permissions_status_not_granted)
    }
    val statusColor = if (isGranted) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.error
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(
                enabled = !isAutoGranted,
                role = Role.Switch,
                onClick = onToggle,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(spec.titleRes),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(spec.descriptionRes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!isGranted || isAutoGranted) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = isGranted,
            onCheckedChange = null,
            enabled = !isAutoGranted,
        )
    }
}

@Composable
private fun ToolPermissionToggleRow(
    toolPermission: ToolPermission,
    enabled: Boolean,
    osGranted: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Switch, onClick = { onToggle(!enabled) })
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(toolPermission.titleRes),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(toolPermission.descriptionRes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (enabled && !osGranted) {
                Text(
                    text = stringResource(R.string.permissions_status_os_required),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = enabled,
            onCheckedChange = null,
        )
    }
}

private fun osSpecState(
    spec: AndroidPermissionSpec,
    permissionChecker: PermissionChecker,
    activity: Activity?,
): PermissionState = when {
    spec.specialAccess != SpecialAccess.NONE -> permissionChecker.getSpecialAccessState(spec.specialAccess)
    !spec.requiresRuntimePrompt -> PermissionState.Granted
    spec.permission == Manifest.permission.POST_NOTIFICATIONS &&
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> PermissionState.Granted
    spec.permission != null -> permissionChecker.getRuntimeState(spec.permission, activity)
    else -> PermissionState.Granted
}

private fun toolOsState(
    toolPermission: ToolPermission,
    permissionChecker: PermissionChecker,
    activity: Activity?,
): PermissionState = when {
    toolPermission.specialAccess != SpecialAccess.NONE -> {
        permissionChecker.getSpecialAccessState(toolPermission.specialAccess)
    }
    toolPermission.androidPermission == Manifest.permission.POST_NOTIFICATIONS &&
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> PermissionState.Granted
    toolPermission.androidPermission != null -> {
        permissionChecker.getRuntimeState(toolPermission.androidPermission, activity)
    }
    else -> PermissionState.Granted
}

private fun requestOsForTool(
    toolPerm: ToolPermission,
    osState: PermissionState,
    onLaunchRuntime: (String) -> Unit,
    onOpenSpecialSettings: (SpecialAccess) -> Unit,
    onOpenAppSettings: (String) -> Unit,
) {
    when {
        toolPerm.specialAccess != SpecialAccess.NONE -> onOpenSpecialSettings(toolPerm.specialAccess)
        toolPerm.androidPermission != null && osState == PermissionState.PermanentlyDenied -> {
            onOpenAppSettings(toolPerm.androidPermission)
        }
        toolPerm.androidPermission != null -> onLaunchRuntime(toolPerm.androidPermission)
    }
}
