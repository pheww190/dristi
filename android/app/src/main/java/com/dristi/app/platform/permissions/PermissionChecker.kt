package com.dristi.app.platform.permissions

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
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
        prefs.edit().putBoolean(permission, true).apply()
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
        val flat = Settings.Secure.getString(context.contentResolver, ENABLED_NOTIFICATION_LISTENERS)
            ?: return false
        val target = ComponentName(context, DristiNotificationListenerService::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == target }
    }

    fun getSpecialAccessState(access: SpecialAccess): PermissionState = when (access) {
        SpecialAccess.NONE -> PermissionState.Granted
        SpecialAccess.DND -> if (isDndAccessGranted()) PermissionState.Granted else PermissionState.Denied
        SpecialAccess.NOTIFICATION_LISTENER -> {
            if (isNotificationListenerEnabled()) PermissionState.Granted else PermissionState.Denied
        }
    }

    fun buildSpecialAccessIntent(access: SpecialAccess): Intent? = when (access) {
        SpecialAccess.NONE -> null
        SpecialAccess.DND -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        SpecialAccess.NOTIFICATION_LISTENER -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    fun buildAppSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    companion object {
        private const val PREFS_NAME = "dristi_permission_history"
        private const val ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"
    }
}
