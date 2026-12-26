package com.dristi.app.platform.permissions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.dristi.app.platform.notifications.DristiNotificationListenerService

/**
 * Single factory for all Android Settings and Settings.Panel intents.
 * Enforces API-level extras, avoids passing `package:` URIs to actions that forbid data,
 * and falls back safely when OEMs omit a specific settings screen.
 */
object SettingsIntentFactory {

    val SECTION_KEYS: List<String> = listOf(
        "general",
        "wifi",
        "bluetooth",
        "display",
        "sound",
        "dnd",
        "notifications",
        "notification_listener",
        "write_settings",
        "apps",
        "battery",
    )

    val PANEL_KEYS: List<String> = listOf(
        "internet",
        "wifi",
        "nfc",
        "volume",
        "bluetooth",
    )

    fun buildAppDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildAppNotificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /**
     * DND policy access screen. Do NOT attach a `package:` URI and do NOT use the hidden
     * `ACTION_NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS`.
     */
    fun buildDndAccessIntent(context: Context): Intent =
        resolveOrFallback(
            context,
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )

    fun buildNotificationListenerIntent(context: Context): Intent {
        val component = ComponentName(context, DristiNotificationListenerService::class.java)
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                        putExtra(
                            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            component.flattenToString(),
                        )
                    },
                )
            }
            add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            add(Intent(Settings.ACTION_SETTINGS))
        }
        return resolveOrFallback(context, *candidates.toTypedArray())
    }

    fun buildWriteSettingsIntent(context: Context): Intent =
        resolveOrFallback(
            context,
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            },
            buildAppDetailsIntent(context),
            Intent(Settings.ACTION_SETTINGS),
        )

    fun buildSectionIntent(context: Context, section: String): Intent? {
        val key = section.trim().lowercase()
        val primary: Intent = when (key) {
            "general" -> Intent(Settings.ACTION_SETTINGS)
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "dnd" -> return buildDndAccessIntent(context)
            "notifications" -> return resolveOrFallback(
                context,
                buildAppNotificationSettingsIntent(context),
                buildAppDetailsIntent(context),
                Intent(Settings.ACTION_SETTINGS),
            )
            "notification_listener" -> return buildNotificationListenerIntent(context)
            "write_settings" -> return buildWriteSettingsIntent(context)
            "apps" -> Intent(Settings.ACTION_APPLICATION_SETTINGS)
            "battery" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            else -> return null
        }
        return resolveOrFallback(context, primary, Intent(Settings.ACTION_SETTINGS))
    }

    /**
     * `Settings.Panel` only provides internet, wifi, nfc, and volume panels.
     * There is no `Settings.Panel.ACTION_BLUETOOTH`, so "bluetooth" falls back to full Settings.
     */
    fun buildPanelIntent(context: Context, panel: String): Intent? {
        val key = panel.trim().lowercase()
        val candidates: Array<Intent> = when (key) {
            "internet" -> arrayOf(
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
                Intent(Settings.ACTION_WIFI_SETTINGS),
            )
            "wifi" -> arrayOf(
                Intent(Settings.Panel.ACTION_WIFI),
                Intent(Settings.ACTION_WIFI_SETTINGS),
            )
            "nfc" -> arrayOf(
                Intent(Settings.Panel.ACTION_NFC),
                Intent(Settings.ACTION_NFC_SETTINGS),
            )
            "volume" -> arrayOf(
                Intent(Settings.Panel.ACTION_VOLUME),
                Intent(Settings.ACTION_SOUND_SETTINGS),
            )
            "bluetooth" -> arrayOf(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
            )
            else -> return null
        }
        return resolveOrFallback(context, *candidates, Intent(Settings.ACTION_SETTINGS))
    }

    private fun resolveOrFallback(context: Context, vararg candidates: Intent): Intent {
        val pm = context.packageManager
        for (candidate in candidates) {
            candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (candidate.resolveActivity(pm) != null) {
                return candidate
            }
        }
        return Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
