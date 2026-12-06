package com.wardiyati.pro

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("alert_title") ?: "تنبيه الورديات برو"
        val kind = intent.getStringExtra("alert_kind") ?: "normal"
        val mode = intent.getStringExtra("alert_mode") ?: "both"
        val repeatMs = intent.getLongExtra("alert_repeat_ms", 0L)

        val svcIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START_ALERT
            putExtra("alert_title", title)
            putExtra("alert_kind", kind)
            putExtra("alert_mode", mode)
            putExtra("alert_repeat_ms", repeatMs)
        }

        try {
            ContextCompat.startForegroundService(context, svcIntent)
        } catch (_: Exception) {
        }

        if (repeatMs > 0L) {
            AlertScheduler.scheduleAllFromStorage(context)
        }
    }
}
