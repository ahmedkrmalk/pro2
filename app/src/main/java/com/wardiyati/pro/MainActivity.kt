package com.wardiyati.pro

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private var requestedBatteryOpt = false

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            pushNativeStatus()
            requestExactAlarmIfNeeded()
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.allowFileAccess = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    pushNativeStatus()
                    AlertScheduler.scheduleAllFromStorage(this@MainActivity)
                }
            }
            addJavascriptInterface(WardiyatiBridge(), "WardiyatiNative")
            loadUrl("file:///android_asset/index.html")
        }

        setContentView(webView)
        requestCriticalPermissionsSequentially()
    }

    override fun onResume() {
        super.onResume()
        pushNativeStatus()
        AlertScheduler.scheduleAllFromStorage(this)
    }

    private fun requestCriticalPermissionsSequentially() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        requestExactAlarmIfNeeded()
    }

    private fun requestExactAlarmIfNeeded() {
        if (!AlertScheduler.canScheduleExact(this)) {
            AlertScheduler.exactAlarmSettingsIntent(this)?.let {
                try {
                    startActivity(it)
                    return
                } catch (_: Exception) {
                }
            }
        }
        requestBatteryOptimizationIfNeeded()
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationIfNeeded() {
        if (!requestedBatteryOpt && AlertScheduler.isBatteryOptimized(this)) {
            requestedBatteryOpt = true
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun pushNativeStatus() {
        val status = AlertScheduler.statusJson(this)
        webView.post {
            webView.evaluateJavascript(
                "if(typeof window.onNativeStatus==='function'){window.onNativeStatus($status);}",
                null
            )
        }
    }

    inner class WardiyatiBridge {
        @JavascriptInterface
        fun onAppReady() {
            runOnUiThread {
                pushNativeStatus()
                AlertScheduler.scheduleAllFromStorage(this@MainActivity)
            }
        }

        @JavascriptInterface
        fun scheduleEvents(jsonStr: String): String {
            val ok = AlertScheduler.saveEventsJson(this@MainActivity, jsonStr)
            runOnUiThread { pushNativeStatus() }
            return if (ok) "scheduled" else "error"
        }

        @JavascriptInterface
        fun showNotification(title: String, mode: String) {
            runOnUiThread {
                val intent = Intent(this@MainActivity, AlarmService::class.java).apply {
                    action = AlarmService.ACTION_START_ALERT
                    putExtra("alert_title", title)
                    putExtra("alert_kind", "normal")
                    putExtra("alert_mode", mode)
                }
                try {
                    ContextCompat.startForegroundService(this@MainActivity, intent)
                } catch (_: Exception) {
                }
            }
        }

        @JavascriptInterface
        fun openAlarmSettings() {
            runOnUiThread {
                try {
                    if (!AlertScheduler.canScheduleExact(this@MainActivity)) {
                        AlertScheduler.exactAlarmSettingsIntent(this@MainActivity)?.let {
                            startActivity(it)
                            return@runOnUiThread
                        }
                    }
                    if (AlertScheduler.isBatteryOptimized(this@MainActivity)) {
                        @SuppressLint("BatteryLife")
                        val bat = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:$packageName")
                        }
                        startActivity(bat)
                        return@runOnUiThread
                    }
                    val appDetail = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(appDetail)
                } catch (_: Exception) {
                }
            }
        }
    }
}
