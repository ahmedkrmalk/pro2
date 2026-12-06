package com.wardiyati.pro

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

data class ScheduledAlertItem(
    val id: String,
    val atMillis: Long,
    val title: String,
    val kind: String,
    val mode: String,
    val repeatMs: Long
)

object AlertScheduler {
    private const val PREFS_NAME = "wardiyati_pro_prefs"
    private const val KEY_EVENTS_JSON = "scheduled_events_json"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveEventsJson(context: Context, jsonStr: String): Boolean {
        return try {
            prefs(context).edit().putString(KEY_EVENTS_JSON, jsonStr).apply()
            scheduleAllFromStorage(context)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getStoredEvents(context: Context): List<ScheduledAlertItem> {
        val raw = prefs(context).getString(KEY_EVENTS_JSON, "[]") ?: "[]"
        val out = mutableListOf<ScheduledAlertItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                var at = obj.optLong("at", 0L)
                val wall = obj.optJSONObject("wall")
                if (wall != null) {
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.YEAR, wall.optInt("y"))
                        set(Calendar.MONTH, wall.optInt("mo"))
                        set(Calendar.DAY_OF_MONTH, wall.optInt("day"))
                        set(Calendar.HOUR_OF_DAY, wall.optInt("h"))
                        set(Calendar.MINUTE, wall.optInt("mi"))
                        set(Calendar.SECOND, wall.optInt("sec", 0))
                        set(Calendar.MILLISECOND, wall.optInt("ms", 0))
                    }
                    at = cal.timeInMillis
                }
                if (at > 0L) {
                    out.add(
                        ScheduledAlertItem(
                            id = obj.optString("id", "ev_$i"),
                            atMillis = at,
                            title = obj.optString("title", "تنبيه الورديات برو"),
                            kind = obj.optString("kind", "normal"),
                            mode = obj.optString("mode", "both"),
                            repeatMs = obj.optLong("repeatMs", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun scheduleAllFromStorage(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val items = getStoredEvents(context)
        val now = System.currentTimeMillis()

        items.take(80).forEach { item ->
            val triggerAt = if (item.atMillis <= now + 500L && item.repeatMs > 0L) {
                val steps = ((now + 1500L - item.atMillis) / item.repeatMs) + 1L
                item.atMillis + steps * item.repeatMs
            } else {
                item.atMillis
            }
            if (triggerAt > now + 500L) {
                scheduleExact(context, alarmManager, item.copy(atMillis = triggerAt))
            }
        }
    }

    private fun scheduleExact(context: Context, am: AlarmManager, item: ScheduledAlertItem) {
        val reqCode = item.id.hashCode()
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = "com.wardiyati.pro.ACTION_TRIGGER_ALERT"
            putExtra("alert_id", item.id)
            putExtra("alert_title", item.title)
            putExtra("alert_kind", item.kind)
            putExtra("alert_mode", item.mode)
            putExtra("alert_repeat_ms", item.repeatMs)
            putExtra("alert_at", item.atMillis)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.atMillis, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.atMillis, pi)
                }
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.atMillis, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.atMillis, pi)
        }
    }

    fun statusJson(context: Context): String {
        val notifEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactAllowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryExempt = pm.isIgnoringBatteryOptimizations(context.packageName)
        val hasEvents = !(prefs(context).getString(KEY_EVENTS_JSON, "").isNullOrBlank())

        return JSONObject().apply {
            put("notifications", notifEnabled)
            put("exactAlarms", exactAllowed)
            put("batteryExempt", batteryExempt)
            put("scheduleReady", hasEvents)
        }.toString()
    }

    fun isBatteryOptimized(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return !pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
    }

    fun exactAlarmSettingsIntent(context: Context): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        } else {
            null
        }
    }
}
