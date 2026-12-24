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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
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

    fun honorDndEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("honor_dnd", true)

    fun setHonorDndEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("honor_dnd", enabled).apply()
    }

    fun followLocation(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("follow_location", false)

    fun setFollowLocation(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("follow_location", enabled).apply()
    }

    fun dayPreviewEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("day_preview_enabled", false)

    fun setDayPreviewEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("day_preview_enabled", enabled).apply()
    }

    fun previewHour(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("preview_hour", 7)

    fun setPreviewHour(context: Context, hour: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("preview_hour", hour).apply()
    }

    fun alertMinSeverity(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("alert_min_severity", "all") ?: "all"

    fun setAlertMinSeverity(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("alert_min_severity", value).apply()
    }

    fun rainNotificationsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("rain_notifications_enabled", true)

    fun setRainNotificationsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("rain_notifications_enabled", enabled).apply()
    }

    fun persistentEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("persistent_enabled", false)

    fun setPersistentEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("persistent_enabled", enabled).apply()
    }
}

/** Optional ongoing "current weather" shade notification (Breezy-style),
 *  refreshed by the worker and by in-app refreshes while enabled. */
object PersistentWeatherNotification {
    private const val CHANNEL_ID = "current_weather"
    private const val NOTIF_ID = 9100

    fun update(context: Context, data: WeatherData, units: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(CHANNEL_ID, "Current weather", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Ongoing current conditions at a glance"
            channel.setShowBadge(false)
            manager.createNotificationChannel(channel)
        }
        val tempUnit = if (units == "us") "°F" else "°C"
        val temp = data.currently["temperature"]?.toDoubleOrNull()?.let { "${kotlin.math.round(it).toInt()}$tempUnit" } ?: "—"
        val condition = data.currently["summary"]?.ifBlank { null }
            ?: (data.currently["icon"] ?: "").replace('-', ' ').replaceFirstChar { it.uppercase() }.ifBlank { "Weather" }
        val today = data.daily.firstOrNull()
        val parts = mutableListOf<String>()
        today?.let { day ->
            val hi = day.tempHigh?.let { "H ${kotlin.math.round(it).toInt()}°" }
            val lo = day.tempLow?.let { "L ${kotlin.math.round(it).toInt()}°" }
            listOfNotNull(hi, lo).takeIf { it.isNotEmpty() }?.let { parts += it.joinToString(" ") }
        }
        val nowEpoch = System.currentTimeMillis() / 1000
        data.hourly.drop(1).firstOrNull { entry ->
            entry.epoch in (nowEpoch + 1)..(nowEpoch + 12 * 3600) &&
                ((entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0) >= 0.5)
        }?.let { entry ->
            val label = Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
            parts += "Rain likely ~$label"
        }
        val openIntent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val openPi = PendingIntent.getActivity(context, 9201, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$temp $condition")
            .setContentText(parts.joinToString(" · "))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .setAutoCancel(false)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted yet.
        }
    }

    fun clear(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIF_ID)
    }
}

/** Severity ranking for the minimum-severity notification filter. */
private fun severityRank(severity: String?): Int = when {
    severity.isNullOrBlank() -> 2
    severity.contains("extreme", ignoreCase = true) -> 4
    severity.contains("severe", ignoreCase = true) -> 3
    severity.contains("watch", ignoreCase = true) -> 3
    severity.contains("warning", ignoreCase = true) -> 3
    severity.contains("moderate", ignoreCase = true) -> 2
    severity.contains("advisory", ignoreCase = true) -> 1
    severity.contains("statement", ignoreCase = true) -> 1
    severity.contains("minor", ignoreCase = true) -> 1
    else -> 2
}

private fun severityPasses(severity: String?, minSetting: String): Boolean {
    val minRank = when (minSetting) {
        "minor" -> 1
        "moderate" -> 2
        "severe" -> 3
        else -> 0
    }
    return severityRank(severity) >= minRank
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
            val storedProvider = securePrefs.getString("provider", "pirate") ?: "pirate"
            val owmKey = securePrefs.getString("owm_key", "") ?: ""
            val provider = when {
                storedProvider == "pirate" && apiKey.isBlank() -> "openmeteo"
                storedProvider == "openweather" && owmKey.isBlank() -> "openmeteo"
                else -> storedProvider
            }
            if ((provider == "pirate" && apiKey.isBlank()) || (provider == "openweather" && owmKey.isBlank()) || lat.isBlank() || lon.isBlank()) return@withContext Result.success()

            val raw = WeatherApi.fetchRaw(apiKey, lat, lon, units, provider, owmKey)
            val data = WeatherApi.parse(raw, units)
            WeatherApi.saveCache(ctx, raw)
            com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(ctx)
            if (AutoRefresh.persistentEnabled(ctx)) {
                PersistentWeatherNotification.update(ctx, data, units)
            } else {
                PersistentWeatherNotification.clear(ctx)
            }

            val prefs = ctx.getSharedPreferences(AutoRefresh.PREFS, Context.MODE_PRIVATE)
            // Rain-starting notification: first upcoming hour at >=50% precip
            // chance within 3 hours (mirrors the in-app rain-starting card),
            // notified once per rain-start time.
            if (AutoRefresh.rainNotificationsEnabled(ctx)) {
                fun prob(entry: HourEntry): Double =
                    entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
                val nowEpoch = System.currentTimeMillis() / 1000
                var rainHour: HourEntry? = null
                for (i in data.hourly.indices) {
                    val entry = data.hourly[i]
                    if (entry.epoch <= nowEpoch) continue
                    if (entry.epoch > nowEpoch + 3 * 3600) break
                    if (prob(entry) >= 0.5) {
                        val prev = data.hourly.getOrNull(i - 1)
                        if (prev == null || prob(prev) < 0.5) rainHour = entry
                        break
                    }
                }
                if (rainHour != null) {
                    val dedupeKey = "rain_notified_${rainHour.epoch}"
                    if (!prefs.getBoolean(dedupeKey, false)) {
                        val pct = kotlin.math.round(prob(rainHour) * 100).toInt()
                        val timeLabel = Instant.ofEpochSecond(rainHour.epoch).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault()))
                        val title = "Rain starting soon 🌧"
                        val body = "Rain likely starting around $timeLabel ($pct% chance)."
                        notify(ctx, title, body, ("rain" + rainHour.epoch).hashCode())
                        if (AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                            Speaker.speak(ctx, "$title $body")
                        }
                        prefs.edit().putBoolean(dedupeKey, true).apply()
                    }
                }
            }
            // Rain-stopping notification: after an upcoming rainy hour, the
            // first hour back below 50% (with the next hour also dry-ish).
            if (AutoRefresh.rainNotificationsEnabled(ctx)) {
                fun probStop(entry: HourEntry): Double =
                    entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
                val nowEpochStop = System.currentTimeMillis() / 1000
                val rainyIdx = data.hourly.indexOfFirst { it.epoch > nowEpochStop && probStop(it) >= 0.5 }
                if (rainyIdx >= 0) {
                    var stopHour: HourEntry? = null
                    for (j in rainyIdx + 1 until data.hourly.size) {
                        val entry = data.hourly[j]
                        if (entry.epoch > nowEpochStop + 8 * 3600) break
                        val next = data.hourly.getOrNull(j + 1)
                        if (probStop(entry) < 0.5 && (next == null || probStop(next) < 0.5)) {
                            stopHour = entry
                            break
                        }
                    }
                    if (stopHour != null) {
                        val dedupeKey = "rain_stop_notified_${stopHour.epoch}"
                        if (!prefs.getBoolean(dedupeKey, false)) {
                            val pct = kotlin.math.round(probStop(stopHour) * 100).toInt()
                            val timeLabel = Instant.ofEpochSecond(stopHour.epoch).atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault()))
                            val title = "Rain ending soon 🌤"
                            val body = "Rain likely easing off around $timeLabel ($pct% chance then). Dry window ahead."
                            notify(ctx, title, body, ("rainstop" + stopHour.epoch).hashCode())
                            if (AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                                Speaker.speak(ctx, "$title $body")
                            }
                            prefs.edit().putBoolean(dedupeKey, true).apply()
                        }
                    }
                }
            }
            // Alert starts-soon heads-up: an alert whose window opens within the hour.
            if (AutoRefresh.notificationsEnabled(ctx)) {
                val nowEpochAlert = System.currentTimeMillis() / 1000
                val soon = data.alerts.firstOrNull {
                    it.startEpoch in (nowEpochAlert + 1)..(nowEpochAlert + 3600) &&
                        severityPasses(it.severity, AutoRefresh.alertMinSeverity(ctx))
                }
                if (soon != null) {
                    val dedupeKey = "alert_soon_${soon.startEpoch}_${soon.title.hashCode()}"
                    if (!prefs.getBoolean(dedupeKey, false)) {
                        val timeLabel = Instant.ofEpochSecond(soon.startEpoch).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault()))
                        val title = "Weather alert starting soon ⚠️"
                        val body = "${soon.title} begins around $timeLabel."
                        notify(ctx, title, body, ("alertsoon" + dedupeKey).hashCode(), section = "alerts")
                        if (AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                            Speaker.speak(ctx, "$title $body")
                        }
                        prefs.edit().putBoolean(dedupeKey, true).apply()
                    }
                }
            }
            // Frost/heat threshold notifications for today (once per day each).
            if (AutoRefresh.notificationsEnabled(ctx) || AutoRefresh.rainNotificationsEnabled(ctx)) {
                val todayEntry = data.daily.firstOrNull()
                val isUs = units == "us"
                val tempSuffix = if (isUs) "°F" else "°C"
                val dateKey = LocalDate.now().toString()
                suspend fun speakIfEnabled(text: String) {
                    if (AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                        Speaker.speak(ctx, text)
                    }
                }
                todayEntry?.tempLow?.let { low ->
                    if (low <= if (isUs) 32.0 else 0.0) {
                        val key = "frost_$dateKey"
                        if (!prefs.getBoolean(key, false)) {
                            val title = "Frost likely tonight ❄"
                            val body = "Low of ${kotlin.math.round(low).toInt()}$tempSuffix expected. Protect tender plants and pipes."
                            notify(ctx, title, body, ("frost" + dateKey).hashCode())
                            speakIfEnabled("$title $body")
                            prefs.edit().putBoolean(key, true).apply()
                        }
                    }
                }
                val high = todayEntry?.apparentHigh ?: todayEntry?.tempHigh
                high?.let { hi ->
                    if (hi >= if (isUs) 95.0 else 35.0) {
                        val key = "heat_$dateKey"
                        if (!prefs.getBoolean(key, false)) {
                            val title = "Heat today ☀"
                            val body = "High of ${kotlin.math.round(hi).toInt()}$tempSuffix expected. Stay hydrated and take care in the sun."
                            notify(ctx, title, body, ("heat" + dateKey).hashCode())
                            speakIfEnabled("$title $body")
                            prefs.edit().putBoolean(key, true).apply()
                        }
                    }
                }
            }
            val fingerprint = WeatherApi.alertFingerprint(data)
            val previous = prefs.getString("alert_fingerprint", null)
            if (AutoRefresh.notificationsEnabled(ctx) && previous != null && fingerprint.isNotBlank() && fingerprint != previous) {
                val first = data.alerts.firstOrNull()
                val title = first?.title?.ifBlank { "Pirate Weather alert" } ?: "Pirate Weather alert"
                val body = listOf(first?.severity, first?.description)
                    .filter { !it.isNullOrBlank() }
                    .joinToString(" — ")
                    .ifBlank { "A new weather alert is active. Open Walker Weather for details." }
                if (severityPasses(first?.severity, AutoRefresh.alertMinSeverity(ctx))) {
                    notify(ctx, title, body, fingerprint.hashCode(), section = "alerts")
                    if (AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                        Speaker.speak(ctx, "$title. $body")
                    }
                }
            }
            // Alert cleared: active set went from non-empty to empty.
            if (AutoRefresh.notificationsEnabled(ctx) && !previous.isNullOrBlank() && fingerprint.isBlank()) {
                val title = "Weather alert ended ✅"
                val body = "The active weather alert has cleared."
                notify(ctx, title, body, ("cleared" + previous).hashCode())
                if (AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                    Speaker.speak(ctx, "$title. $body")
                }
            }
            // Morning day preview: once per day, on the first worker run in the chosen preview hour.
            if (AutoRefresh.dayPreviewEnabled(ctx)) {
                val todayDate = LocalDate.now()
                if (LocalTime.now().hour == AutoRefresh.previewHour(ctx) && prefs.getString("last_preview_date", null) != todayDate.toString()) {
                    val day = data.daily.firstOrNull()
                    val tempUnit = if (units == "us") "°F" else "°C"
                    fun fmtTemp(v: Double?): String = v?.let { "${kotlin.math.round(it).toInt()}$tempUnit" } ?: "—"
                    val rainHour = data.hourly.firstOrNull { (it.precipProbability ?: 0.0) >= 0.3 }
                    val parts = mutableListOf<String>()
                    if (day != null) parts += "High ${fmtTemp(day.tempHigh)} · Low ${fmtTemp(day.tempLow)}"
                    if (rainHour != null) {
                        val rainTime = Instant.ofEpochSecond(rainHour.epoch).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("h a", Locale.ROOT))
                        parts += "Rain likely around $rainTime"
                    }
                    if (data.alerts.isNotEmpty()) parts += "${data.alerts.size} weather alert(s) active"
                    if (parts.isNotEmpty()) {
                        val title = "Today's weather 🌤️"
                        val body = parts.joinToString(". ") + "."
                        notify(ctx, title, body, ("preview" + todayDate).hashCode())
                        if (AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                            Speaker.speak(ctx, "$title. $body")
                        }
                        prefs.edit().putString("last_preview_date", todayDate.toString()).apply()
                    }
                }
            }
            prefs.edit().putString("alert_fingerprint", fingerprint).apply()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun notify(context: Context, title: String, body: String, id: Int, section: String? = null) {
        val channelId = "weather_alerts"
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(channelId) == null) {
            val channel = NotificationChannel(channelId, "Weather alerts", NotificationManager.IMPORTANCE_DEFAULT)
            channel.description = "New Pirate Weather alerts for your location"
            manager.createNotificationChannel(channel)
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (section != null) putExtra("open_section", section)
        }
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
