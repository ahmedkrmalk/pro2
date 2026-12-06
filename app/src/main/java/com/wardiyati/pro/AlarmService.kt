package com.wardiyati.pro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import kotlin.math.PI
import kotlin.math.sin

class AlarmService : Service() {
    companion object {
        const val ACTION_START_ALERT = "com.wardiyati.pro.START_ALERT"
        const val ACTION_STOP_ALERT = "com.wardiyati.pro.STOP_ALERT"
        private const val NOTIF_ID_FG = 7001
        private const val NOTIF_ID_ALERT = 7002
    }

    private var mediaPlayer: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALERT) {
            releasePlayer()
            stopVibrator()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val title = intent?.getStringExtra("alert_title") ?: "تنبيه الورديات برو"
        val kind = intent?.getStringExtra("alert_kind") ?: "normal"
        val mode = intent?.getStringExtra("alert_mode") ?: "both"

        startForeground(NOTIF_ID_FG, buildServiceNotification(title))
        postAlertNotification(title, kind)

        val playSound = (mode == "both" || mode == "sound" || kind == "adhan" || kind == "salawat") && mode != "notify"
        val vibrateNow = (mode == "both" || mode == "vibrate") && mode != "notify"

        if (vibrateNow) {
            triggerVibration(if (kind == "adhan") 6000L else 2500L)
        }

        if (playSound) {
            playAudioForKind(kind)
        }

        handler.removeCallbacks(stopRunnable)
        val timeoutMs = if (kind == "adhan") 120_000L else 25_000L
        handler.postDelayed(stopRunnable, timeoutMs)

        return START_NOT_STICKY
    }

    private fun playAudioForKind(kind: String) {
        releasePlayer()
        val resId = resolveAudioResourceId(kind)
        if (resId != 0) {
            try {
                mediaPlayer = MediaPlayer.create(this, resId)?.apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(
                                if (kind == "adhan") AudioAttributes.USAGE_ALARM
                                else AudioAttributes.USAGE_NOTIFICATION
                            )
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setOnCompletionListener {
                        releasePlayer()
                    }
                    start()
                }
                return
            } catch (_: Exception) {
            }
        }
        playFallbackTone(if (kind == "adhan") 587.33 else 783.99)
    }

    private fun resolveAudioResourceId(kind: String): Int {
        val candidates = when (kind) {
            "adhan" -> listOf("adhan", "azan", "adhan_audio")
            "salawat" -> listOf("salawat", "salli", "salawat_audio")
            else -> listOf("alert_tone", "salawat", "adhan")
        }
        for (name in candidates) {
            val id = resources.getIdentifier(name, "raw", packageName)
            if (id != 0) return id
        }
        return 0
    }

    private fun playFallbackTone(freqHz: Double) {
        Thread {
            try {
                val sampleRate = 22050
                val durationSec = 1.2
                val numSamples = (sampleRate * durationSec).toInt()
                val pcm = ShortArray(numSamples)
                for (i in 0 until numSamples) {
                    val env = (1.0 - (i.toDouble() / numSamples)).coerceIn(0.0, 1.0)
                    val sample = sin(2.0 * PI * freqHz * i / sampleRate) * env * 0.35
                    pcm[i] = (sample * Short.MAX_VALUE).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(1300L)
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun triggerVibration(millis: Long) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vib.vibrate(millis)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun stopVibrator() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.cancel()
            } else {
                @Suppress("DEPRECATION")
                val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                vib.cancel()
            }
        } catch (_: Exception) {
        }
    }

    private fun releasePlayer() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    private fun buildServiceNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 10, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, getString(R.string.chan_service_id))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .build()
    }

    private fun postAlertNotification(title: String, kind: String) {
        val channelId = if (kind == "adhan" || kind == "salawat") {
            getString(R.string.chan_prayer_id)
        } else {
            getString(R.string.chan_alarm_id)
        }
        val stopIntent = Intent(this, AlarmService::class.java).apply {
            action = ACTION_STOP_ALERT
        }
        val stopPi = PendingIntent.getService(
            this, 11, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 12, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(0, "إيقاف الصوت", stopPi)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID_ALERT, notif)
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val alarmCh = NotificationChannel(
            getString(R.string.chan_alarm_id),
            getString(R.string.chan_alarm_name),
            NotificationManager.IMPORTANCE_HIGH
        )
        val prayerCh = NotificationChannel(
            getString(R.string.chan_prayer_id),
            getString(R.string.chan_prayer_name),
            NotificationManager.IMPORTANCE_HIGH
        )
        val svcCh = NotificationChannel(
            getString(R.string.chan_service_id),
            getString(R.string.chan_service_name),
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannels(listOf(alarmCh, prayerCh, svcCh))
    }

    override fun onDestroy() {
        handler.removeCallbacks(stopRunnable)
        releasePlayer()
        stopVibrator()
        super.onDestroy()
    }
}
