package com.dristi.app.platform.permissions

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.platform.notifications.DristiNotificationListenerService

class PermissionChecker(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isRuntimeGranted(permission: String): Boolean {
        if (permission == Manifest.permission.POST_NOTIFICATIONS &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            return true
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    fun markAsked(permission: String) {
        prefs.edit { putBoolean(permission, true) }
    }

    fun getRuntimeState(permission: String, activity: Activity? = null): PermissionState {
        if (isRuntimeGranted(permission)) return PermissionState.Granted
        val askedBefore = prefs.getBoolean(permission, false)
        if (!askedBefore) return PermissionState.NotAsked
        return if (activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) {
            PermissionState.PermanentlyDenied
        } else {
            PermissionState.Denied
        }
    }

    fun isDndAccessGranted(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.isNotificationPolicyAccessGranted
    }

    fun isNotificationListenerEnabled(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val target = ComponentName(context, DristiNotificationListenerService::class.java)
        return manager.isNotificationListenerAccessGranted(target)
    }

    fun isWriteSettingsGranted(): Boolean = Settings.System.canWrite(context)

    fun getSpecialAccessState(access: SpecialAccess): PermissionState = when (access) {
        SpecialAccess.NONE -> PermissionState.Granted
        SpecialAccess.DND -> if (isDndAccessGranted()) PermissionState.Granted else PermissionState.Denied
        SpecialAccess.NOTIFICATION_LISTENER -> {
            if (isNotificationListenerEnabled()) PermissionState.Granted else PermissionState.Denied
        }
        SpecialAccess.WRITE_SETTINGS -> if (isWriteSettingsGranted()) PermissionState.Granted else PermissionState.Denied
    }

    fun buildSpecialAccessIntent(access: SpecialAccess): Intent? = when (access) {
        SpecialAccess.NONE -> null
        SpecialAccess.DND -> SettingsIntentFactory.buildDndAccessIntent(context)
        SpecialAccess.NOTIFICATION_LISTENER -> SettingsIntentFactory.buildNotificationListenerIntent(context)
        SpecialAccess.WRITE_SETTINGS -> SettingsIntentFactory.buildWriteSettingsIntent(context)
    }

    fun buildAppSettingsIntent(): Intent = SettingsIntentFactory.buildAppDetailsIntent(context)

    companion object {
        private const val PREFS_NAME = "dristi_permission_history"
    }
}
