package com.walker.walkerweather

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.glance.appwidget.updateAll
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Auto-refresh schedule + alert-notification preferences (plain prefs). */
object AutoRefresh {
    const val PREFS = "auto_refresh"
    const val WORK_NAME = "weather_auto_refresh"

    fun intervalMinutes(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("interval_minutes", 30)

    fun notificationsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("notifications_enabled", false)

    fun speakEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("speak_enabled", false)

    fun setInterval(context: Context, minutes: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("interval_minutes", minutes).apply()
        val manager = WorkManager.getInstance(context.applicationContext)
        if (minutes <= 0) {
            manager.cancelUniqueWork(WORK_NAME)
        } else {
            val request = PeriodicWorkRequestBuilder<WeatherRefreshWorker>(minutes.toLong(), TimeUnit.MINUTES).build()
            manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.REPLACE, request)
        }
    }

    fun setNotificationsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("notifications_enabled", enabled).apply()
    }

    fun setSpeakEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("speak_enabled", enabled).apply()
    }

    fun setHonorDndEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("honor_dnd", enabled).apply()
    }
}

/**
 * Periodic background refresh: fetches fresh Pirate Weather data, updates the
 * on-device cache (so the UI/widget-less app opens with recent data), and
 * notifies when the set of active alerts changes.
 */
class WeatherRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val ctx = applicationContext
            val securePrefs = EncryptedSharedPreferences.create(
                "walker_weather_secure",
                MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                ctx,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            val apiKey = securePrefs.getString("api_key", "") ?: ""
            val lat = securePrefs.getString("latitude", "") ?: ""
            val lon = securePrefs.getString("longitude", "") ?: ""
            val units = securePrefs.getString("units", "si") ?: "si"
            if (apiKey.isBlank() || lat.isBlank() || lon.isBlank()) return@withContext Result.success()

            val raw = WeatherApi.fetchRaw(apiKey, lat, lon, units)
            val data = WeatherApi.parse(raw)
            WeatherApi.saveCache(ctx, raw)
            try { com.walker.walkerweather.widget.WalkerWeatherWidget().updateAll(ctx) } catch (e: Exception) { }

            val prefs = ctx.getSharedPreferences(AutoRefresh.PREFS, Context.MODE_PRIVATE)
            val fingerprint = WeatherApi.alertFingerprint(data)
            val previous = prefs.getString("alert_fingerprint", null)
            if (AutoRefresh.notificationsEnabled(ctx) && previous != null && fingerprint.isNotBlank() && fingerprint != previous) {
                val first = data.alerts.firstOrNull()
                val title = first?.title?.ifBlank { "Pirate Weather alert" } ?: "Pirate Weather alert"
                val body = listOf(first?.severity, first?.description)
                    .filter { !it.isNullOrBlank() }
                    .joinToString(" — ")
                    .ifBlank { "A new weather alert is active. Open Walker Weather for details." }
                notify(ctx, title, body, fingerprint.hashCode())
                if (AutoRefresh.speakEnabled(ctx)) {
                    Speaker.speak(ctx, "$title. $body")
                }
            }
            prefs.edit().putString("alert_fingerprint", fingerprint).apply()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun notify(context: Context, title: String, body: String, id: Int) {
        val channelId = "weather_alerts"
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(channelId) == null) {
            val channel = NotificationChannel(channelId, "Weather alerts", NotificationManager.IMPORTANCE_DEFAULT)
            channel.description = "New Pirate Weather alerts for your location"
            manager.createNotificationChannel(channel)
        }
        val openIntent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val openPi = PendingIntent.getActivity(context, 9200, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted yet.
        }
    }
}
