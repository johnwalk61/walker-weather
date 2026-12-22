package com.walker.walkerweather

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class WeatherAlert(
    val title: String,
    val severity: String,
    val startEpoch: Long,
    val endEpoch: Long,
    val description: String,
    val areas: String
)

data class HourEntry(
    val epoch: Long,
    val icon: String,
    val temperature: Double?,
    val precipProbability: Double?,
    val windSpeed: Double?,
    val summary: String
)

data class DayEntry(
    val epoch: Long,
    val icon: String,
    val tempHigh: Double?,
    val tempLow: Double?,
    val precipProbability: Double?,
    val windSpeed: Double?,
    val sunriseEpoch: Long,
    val sunsetEpoch: Long
)

data class WeatherData(
    val currently: Map<String, String>,
    val hourly: List<HourEntry>,
    val daily: List<DayEntry>,
    val alerts: List<WeatherAlert>,
    val latitude: Double,
    val longitude: Double
)

data class WeatherUiState(
    val data: WeatherData? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val fetchedAt: Long? = null,
    val fromCache: Boolean = false
)

/** Direct Pirate Weather API access (no Home Assistant): fetch, parse, cache. */
object WeatherApi {
    const val CACHE_PREFS = "walker_weather_cache"
    const val CACHE_KEY = "snapshot"
    const val CACHE_AT = "fetched_at"

    fun fetchRaw(apiKey: String, latitude: String, longitude: String, units: String): String {
        val url = "https://api.pirateweather.net/forecast/$apiKey/$latitude,$longitude" +
            "?units=$units&extend=hourly&version=2&lang=en"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "WalkerWeather (Android)")
        }
        val code = connection.responseCode
        if (code !in 200..299) {
            val body = runCatching { connection.errorStream?.bufferedReader()?.readText().orEmpty() }.getOrDefault("")
            val snippet = body.replace(Regex("\\s+"), " ").trim().take(160).ifBlank { "no response body" }
            throw IOException("Pirate Weather API returned $code: $snippet")
        }
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    fun parse(raw: String): WeatherData {
        val root = JSONObject(raw)
        val currentlyObj = root.optJSONObject("currently") ?: JSONObject()
        val currently = LinkedHashMap<String, String>()
        val keys = currentlyObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = currentlyObj.opt(key) ?: continue
            if (value is JSONObject || value is org.json.JSONArray) continue
            currently[key] = value.toString()
        }
        fun JSONObject.optD(key: String): Double? =
            if (isNull(key)) null else opt(key)?.toString()?.toDoubleOrNull()

        val hourly = mutableListOf<HourEntry>()
        val hourlyData = root.optJSONObject("hourly")?.optJSONArray("data")
        if (hourlyData != null) {
            for (i in 0 until minOf(hourlyData.length(), 48)) {
                val item = hourlyData.optJSONObject(i) ?: continue
                hourly += HourEntry(
                    epoch = item.optLong("time"),
                    icon = item.optString("icon"),
                    temperature = item.optD("temperature"),
                    precipProbability = item.optD("precipProbability"),
                    windSpeed = item.optD("windSpeed"),
                    summary = item.optString("summary")
                )
            }
        }
        val daily = mutableListOf<DayEntry>()
        val dailyData = root.optJSONObject("daily")?.optJSONArray("data")
        if (dailyData != null) {
            for (i in 0 until minOf(dailyData.length(), 10)) {
                val item = dailyData.optJSONObject(i) ?: continue
                daily += DayEntry(
                    epoch = item.optLong("time"),
                    icon = item.optString("icon"),
                    tempHigh = item.optD("temperatureHigh"),
                    tempLow = item.optD("temperatureLow"),
                    precipProbability = item.optD("precipProbability"),
                    windSpeed = item.optD("windSpeed"),
                    sunriseEpoch = item.optLong("sunriseTime"),
                    sunsetEpoch = item.optLong("sunsetTime")
                )
            }
        }
        val alerts = mutableListOf<WeatherAlert>()
        val alertsArray = root.optJSONArray("alerts")
        if (alertsArray != null) {
            for (i in 0 until alertsArray.length()) {
                val item = alertsArray.optJSONObject(i) ?: continue
                val regions = item.optJSONArray("regions")
                val areas = if (regions != null) {
                    (0 until regions.length()).map { regions.optString(it) }.filter { it.isNotBlank() }.joinToString(", ")
                } else {
                    ""
                }
                alerts += WeatherAlert(
                    title = item.optString("title"),
                    severity = item.optString("severity"),
                    startEpoch = item.optLong("time"),
                    endEpoch = item.optLong("expires"),
                    description = item.optString("description"),
                    areas = areas
                )
            }
        }
        return WeatherData(
            currently = currently,
            hourly = hourly,
            daily = daily,
            alerts = alerts,
            latitude = root.optDouble("latitude"),
            longitude = root.optDouble("longitude")
        )
    }

    fun alertFingerprint(data: WeatherData): String =
        data.alerts.joinToString("|") { "${it.title}|${it.startEpoch}|${it.endEpoch}" }

    fun saveCache(context: Context, raw: String) {
        context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE).edit()
            .putString(CACHE_KEY, raw)
            .putLong(CACHE_AT, System.currentTimeMillis())
            .apply()
    }

    fun loadCache(context: Context): Pair<String, Long>? {
        val prefs = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(CACHE_KEY, null) ?: return null
        return raw to prefs.getLong(CACHE_AT, 0L)
    }
}

class WeatherRepository(context: Context) {
    private val appContext = context.applicationContext
    private val securePrefs = EncryptedSharedPreferences.create(
        "walker_weather_secure",
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        appContext,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private val _state = MutableStateFlow(
        WeatherApi.loadCache(appContext)?.let { (raw, at) ->
            runCatching {
                WeatherUiState(data = WeatherApi.parse(raw), fetchedAt = at.takeIf { it > 0 }, fromCache = true)
            }.getOrDefault(WeatherUiState())
        } ?: WeatherUiState()
    )
    val state: StateFlow<WeatherUiState> = _state

    fun apiKey(): String = securePrefs.getString("api_key", "") ?: ""
    fun latitude(): String = securePrefs.getString("latitude", "") ?: ""
    fun longitude(): String = securePrefs.getString("longitude", "") ?: ""
    fun units(): String = securePrefs.getString("units", "si") ?: "si"

    fun saveSettings(apiKey: String, latitude: String, longitude: String, units: String) {
        securePrefs.edit()
            .putString("api_key", apiKey.trim())
            .putString("latitude", latitude.trim())
            .putString("longitude", longitude.trim())
            .putString("units", units)
            .apply()
    }

    suspend fun refresh() {
        if (_state.value.loading) return
        val key = apiKey()
        val lat = latitude()
        val lon = longitude()
        if (key.isBlank() || lat.isBlank() || lon.isBlank()) {
            _state.value = _state.value.copy(error = "Add your Pirate Weather API key and location in Settings.")
            return
        }
        _state.value = _state.value.copy(loading = true, error = null)
        try {
            val raw = withContext(Dispatchers.IO) { WeatherApi.fetchRaw(key, lat, lon, units()) }
            val data = withContext(Dispatchers.IO) { WeatherApi.parse(raw) }
            WeatherApi.saveCache(appContext, raw)
            try { com.walker.walkerweather.widget.WalkerWeatherWidget().updateAll(appContext) } catch (e: Exception) { }
            _state.value = WeatherUiState(
                data = data,
                loading = false,
                error = null,
                fetchedAt = System.currentTimeMillis(),
                fromCache = false
            )
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                loading = false,
                error = e.message ?: "Request failed"
            )
        }
    }
}
