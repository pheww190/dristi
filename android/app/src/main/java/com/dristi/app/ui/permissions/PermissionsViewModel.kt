package com.dristi.app.ui.permissions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dristi.app.data.settings.ToolPermissionStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PermissionsViewModel(
    private val toolPermissionStore: ToolPermissionStore,
) : ViewModel() {
    val enabledIds: StateFlow<Set<String>> = toolPermissionStore.enabledIds
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptySet(),
        )

    fun setToolPermission(permissionId: String, enabled: Boolean) {
        viewModelScope.launch {
            toolPermissionStore.setEnabled(permissionId, enabled)
        }
    }

    class Factory(
        private val toolPermissionStore: ToolPermissionStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PermissionsViewModel(toolPermissionStore) as T
    }
}
