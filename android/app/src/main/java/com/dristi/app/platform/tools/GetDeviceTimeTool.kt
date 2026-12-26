package com.dristi.app.platform.tools

import android.content.Context
import android.text.format.DateFormat
import com.dristi.app.domain.tools.SpecialAccess
import com.dristi.app.domain.tools.Tool
import com.dristi.app.domain.tools.ToolPermissions
import com.dristi.app.domain.tools.ToolResult
import com.dristi.app.domain.tools.schema.JsonSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Always-available tool returning the current local device clock, date, timezone, 12/24h setting,
 * and locale so the model can compute alarm/timer/reminder/event times accurately.
 */
class GetDeviceTimeTool(
    private val context: Context? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeZoneProvider: () -> TimeZone = TimeZone::getDefault,
    private val localeProvider: () -> Locale = Locale::getDefault,
    private val is24HourProvider: () -> Boolean = { context != null && DateFormat.is24HourFormat(context) },
) : Tool {
    override val name = "get_device_time"
    override val permissionId = ToolPermissions.NONE
    override val description = "Returns the current local device date, time (ISO-8601 with offset), epoch millis, timezone, day of week, 12/24h format, and locale. Always available."
    override val permission: String? = null
    override val specialAccess = SpecialAccess.NONE
    override val stateChanging = false
    override val params: JsonObject = JsonSchema.objectSchema(properties = emptyMap())

    override suspend fun execute(args: JsonObject): ToolResult {
        val nowMs = clock()
        val now = Date(nowMs)
        val tz = timeZoneProvider()
        val locale = localeProvider()
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply {
            timeZone = tz
        }.format(now)
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = tz
        }.format(now)
        val dayOfWeek = SimpleDateFormat("EEEE", Locale.ENGLISH).apply {
            timeZone = tz
        }.format(now)

        return ToolResult.Success(
            buildJsonObject {
                put("iso", iso)
                put("epoch_ms", nowMs)
                put("timezone_id", tz.id)
                put("day_of_week", dayOfWeek)
                put("date", date)
                put("is_24_hour", is24HourProvider())
                put("locale", locale.toLanguageTag())
            }.toString(),
        )
    }
}
