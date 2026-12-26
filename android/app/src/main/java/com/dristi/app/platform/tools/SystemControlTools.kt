package com.dristi.app.platform.tools

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.provider.Settings
import com.dristi.app.core.error.AppError
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import com.dristi.app.platform.permissions.PermissionChecker
import com.dristi.app.platform.permissions.SettingsIntentFactory
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

class SetFlashlightTool(
    private val context: Context,
) : Tool {
    override val name = "set_flashlight"
    override val permissionId = ToolPermissions.SYSTEM_FLASHLIGHT
    override val description = "Turns the device flashlight (torch) on or off."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("on" to JsonSchema.boolProp("True to turn flashlight on, false to turn off.")),
        required = listOf("on"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val on = (args["on"] as? JsonPrimitive)?.booleanOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing boolean 'on'"))
        val cm = context.getSystemService(CameraManager::class.java)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "CameraManager unavailable"))
        return try {
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ToolResult.Failure(AppError.ToolFailed(name, "No flash unit found on this device"))

            cm.setTorchMode(cameraId, on)
            ToolResult.Success(if (on) "Flashlight turned on." else "Flashlight turned off.")
        } catch (e: CameraAccessException) {
            val reason = when (e.reason) {
                CameraAccessException.CAMERA_IN_USE -> "Camera is currently in use (stop Lively video first)"
                CameraAccessException.CAMERA_DISABLED -> "Camera is disabled by policy"
                else -> e.message ?: "Flashlight unavailable"
            }
            ToolResult.Failure(AppError.ToolFailed(name, reason))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Flashlight error"))
        }
    }
}

class SetRingerModeTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "set_ringer_mode"
    override val permissionId = ToolPermissions.SYSTEM_RINGER
    override val description = "Sets the device ringer mode to silent, vibrate, or normal."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.DND
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "mode" to JsonSchema.enumStringProp("Target ringer mode.", listOf("silent", "vibrate", "normal")),
        ),
        required = listOf("mode"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val mode = (args["mode"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'mode'"))
        if (!permissionChecker.isDndAccessGranted()) {
            return ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.DND))
        }
        val am = context.getSystemService(AudioManager::class.java)
            ?: return ToolResult.Failure(AppError.ToolFailed(name, "AudioManager unavailable"))
        val target = when (mode) {
            "silent" -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            "normal" -> AudioManager.RINGER_MODE_NORMAL
            else -> return ToolResult.Failure(AppError.InvalidArguments(name, "Unsupported mode '$mode'"))
        }
        return try {
            am.ringerMode = target
            ToolResult.Success("Ringer mode set to $mode.")
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.DND))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Unable to set ringer mode"))
        }
    }
}

class SetBrightnessTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "set_brightness"
    override val permissionId = ToolPermissions.SYSTEM_DISPLAY
    override val description = "Sets screen brightness percentage (0-100). Switches off auto-brightness first."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.WRITE_SETTINGS
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "percent" to JsonSchema.intProp("Brightness percentage.", minimum = 0, maximum = 100),
        ),
        required = listOf("percent"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val percent = (args["percent"] as? JsonPrimitive)?.intOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing integer 'percent'"))
        if (!permissionChecker.isWriteSettingsGranted()) {
            return ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.WRITE_SETTINGS))
        }
        val clamped = percent.coerceIn(0, 100)
        val raw = (clamped * 255f / 100f).roundToInt().coerceIn(0, 255)
        return try {
            val cr = context.contentResolver
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, raw)
            ToolResult.Success("Screen brightness set to $clamped% (manual mode).")
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.WRITE_SETTINGS))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Unable to set brightness"))
        }
    }
}

class SetScreenTimeoutTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "set_screen_timeout"
    override val permissionId = ToolPermissions.SYSTEM_DISPLAY
    override val description = "Sets screen off timeout in seconds (15 to 1800)."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.WRITE_SETTINGS
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "seconds" to JsonSchema.intProp("Timeout in seconds.", minimum = 15, maximum = 1800),
        ),
        required = listOf("seconds"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val seconds = (args["seconds"] as? JsonPrimitive)?.intOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing integer 'seconds'"))
        if (!permissionChecker.isWriteSettingsGranted()) {
            return ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.WRITE_SETTINGS))
        }
        val clamped = seconds.coerceIn(15, 1800)
        return try {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, clamped * 1000)
            ToolResult.Success("Screen timeout set to ${clamped}s.")
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.WRITE_SETTINGS))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Unable to set screen timeout"))
        }
    }
}

class SetAutoRotateTool(
    private val context: Context,
    private val permissionChecker: PermissionChecker,
) : Tool {
    override val name = "set_auto_rotate"
    override val permissionId = ToolPermissions.SYSTEM_DISPLAY
    override val description = "Enables or disables automatic screen rotation."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.WRITE_SETTINGS
    override val stateChanging = true
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf("on" to JsonSchema.boolProp("True to enable auto-rotate, false to lock rotation.")),
        required = listOf("on"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val on = (args["on"] as? JsonPrimitive)?.booleanOrNull
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing boolean 'on'"))
        if (!permissionChecker.isWriteSettingsGranted()) {
            return ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.WRITE_SETTINGS))
        }
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (on) 1 else 0,
            )
            ToolResult.Success(if (on) "Auto-rotate enabled." else "Auto-rotate disabled.")
        } catch (_: SecurityException) {
            ToolResult.Failure(AppError.SpecialAccessMissing(SpecialAccess.WRITE_SETTINGS))
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Unable to set auto-rotate"))
        }
    }
}

class OpenSettingsPanelTool(
    private val context: Context,
) : Tool {
    override val name = "open_settings_panel"
    override val permissionId = ToolPermissions.SYSTEM_SETTINGS
    override val description =
        "Opens a floating Android Settings panel (internet, wifi, nfc, volume) or Bluetooth settings screen."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(
        properties = mapOf(
            "panel" to JsonSchema.enumStringProp("Panel to open.", SettingsIntentFactory.PANEL_KEYS),
        ),
        required = listOf("panel"),
    )

    override suspend fun execute(args: JsonObject): ToolResult {
        val panel = (args["panel"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Missing 'panel'"))
        val intent = SettingsIntentFactory.buildPanelIntent(context, panel)
            ?: return ToolResult.Failure(AppError.InvalidArguments(name, "Unsupported panel '$panel'"))
        return try {
            context.startActivity(intent)
            ToolResult.Success("Opened $panel panel.")
        } catch (e: Exception) {
            ToolResult.Failure(AppError.ToolFailed(name, e.message ?: "Unable to open '$panel' panel"))
        }
    }
}

class GetDeviceStatusTool(
    private val context: Context,
) : Tool {
    override val name = "get_device_status"
    override val permissionId = ToolPermissions.SYSTEM_STATUS
    override val description = "Returns battery, charging, network, Wi-Fi, brightness, volume, and DND status."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(properties = emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale) else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val networkType = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }

        val brightnessRaw = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(-1)
        val brightnessPct = if (brightnessRaw >= 0) (brightnessRaw * 100f / 255f).roundToInt() else -1
        val autoBrightness = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE) ==
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        }.getOrDefault(false)

        val am = context.getSystemService(AudioManager::class.java)
        val mediaVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
        val mediaMax = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1
        val ringVol = am?.getStreamVolume(AudioManager.STREAM_RING) ?: -1
        val ringMax = am?.getStreamMaxVolume(AudioManager.STREAM_RING) ?: -1
        val ringerMode = when (am?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            AudioManager.RINGER_MODE_NORMAL -> "normal"
            else -> "unknown"
        }

        val nm = context.getSystemService(NotificationManager::class.java)
        val dndActive = nm?.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

        return ToolResult.Success(
            buildJsonObject {
                put("battery_percent", batteryPct)
                put("charging", charging)
                put("network", networkType)
                put("wifi_connected", networkType == "wifi")
                put("brightness_percent", brightnessPct)
                put("auto_brightness", autoBrightness)
                put("media_volume", "$mediaVol/$mediaMax")
                put("ring_volume", "$ringVol/$ringMax")
                put("ringer_mode", ringerMode)
                put("dnd_active", dndActive)
            }.toString(),
        )
    }
}
