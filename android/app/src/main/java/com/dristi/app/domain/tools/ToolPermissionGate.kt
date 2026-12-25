package com.dristi.app.domain.tools

interface ToolPermissionGate {
    suspend fun isEnabled(permissionId: String): Boolean
}
