package com.walker.walkerweather

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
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
    val summary: String,
    val apparentTemperature: Double? = null,
    val dewPoint: Double? = null,
    val humidity: Double? = null,
    val uvIndex: Double? = null,
    val precipIntensity: Double? = null,
    val precipAccumulation: Double? = null,
    val windGust: Double? = null,
    val cloudCover: Double? = null,
    val pressure: Double? = null
)

data class DayEntry(
    val epoch: Long,
    val icon: String,
    val tempHigh: Double?,
    val tempLow: Double?,
    val precipProbability: Double?,
    val windSpeed: Double?,
    val sunriseEpoch: Long,
    val sunsetEpoch: Long,
    val apparentHigh: Double? = null,
    val apparentLow: Double? = null,
    val precipAccumulation: Double? = null,
    val windGust: Double? = null,
    val uvIndex: Double? = null,
    val humidity: Double? = null
)

data class MarineData(
    val heightM: Double?,
    val periodS: Double?,
    val directionDeg: Double?,
    val hourly: List<Pair<Long, Double>>
)

data class StormRiskData(
    val cape: Double?,
    val lightning: Double?
)

data class WeatherData(
    val currently: Map<String, String>,
    val hourly: List<HourEntry>,
    val daily: List<DayEntry>,
    val alerts: List<WeatherAlert>,
    val latitude: Double,
    val longitude: Double
)

data class AirQuality(
    val aqi: Int?,
    val pm25: Double?,
    val hourly: List<Pair<Long, Double>>
)

data class WeatherUiState(
    val data: WeatherData? = null,
    val aqi: AirQuality? = null,
    val marine: MarineData? = null,
    val storm: StormRiskData? = null,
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

    fun fetchRaw(apiKey: String, latitude: String, longitude: String, units: String, provider: String = "pirate"): String {
        val url = if (provider == "openmeteo") {
            val tempUnit = if (units == "us") "fahrenheit" else "celsius"
            val windUnit = when (units) { "us", "uk2" -> "mph"; "ca" -> "kmh"; else -> "ms" }
            val precipUnit = if (units == "us") "inch" else "mm"
            "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m,uv" +
                "&hourly=temperature_2m,apparent_temperature,dew_point_2m,relative_humidity_2m,precipitation,precipitation_probability,weather_code,cloud_cover,pressure_msl,uv,is_day,wind_speed_10m,wind_direction_10m,wind_gusts_10m,visibility" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,precipitation_probability_max,precipitation_sum,wind_speed_10m_max,wind_gusts_10m_max,uv_index_max" +
                "&temperature_unit=$tempUnit&wind_speed_unit=$windUnit&precipitation_unit=$precipUnit" +
                "&timezone=auto&forecast_days=10"
        } else {
            "https://api.pirateweather.net/forecast/$apiKey/$latitude,$longitude" +
                "?units=$units&extend=hourly&version=2&lang=en"
        }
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
        if (!root.has("currently") && root.has("current")) return parseOpenMeteo(root)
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
                    summary = item.optString("summary"),
                    apparentTemperature = item.optD("apparentTemperature"),
                    dewPoint = item.optD("dewPoint"),
                    humidity = item.optD("humidity"),
                    uvIndex = item.optD("uvIndex"),
                    precipIntensity = item.optD("precipIntensity"),
                    precipAccumulation = item.optD("precipAccumulation"),
                    windGust = item.optD("windGust"),
                    cloudCover = item.optD("cloudCover"),
                    pressure = item.optD("pressure")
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
                    sunsetEpoch = item.optLong("sunsetTime"),
                    apparentHigh = item.optD("apparentTemperatureHigh"),
                    apparentLow = item.optD("apparentTemperatureLow"),
                    precipAccumulation = item.optD("precipAccumulation"),
                    windGust = item.optD("windGust"),
                    uvIndex = item.optD("uvIndex"),
                    humidity = item.optD("humidity")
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

    /** Current + next-12-hours US AQI / PM2.5 from the free Open-Meteo air-quality API. */
    fun fetchAqi(latitude: Double, longitude: Double): AirQuality? {
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$latitude&longitude=$longitude" +
            "&hourly=pm2_5,us_aqi&current=us_aqi,pm2_5&timezone=auto"
        val text = try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            return null
        }
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val current = root.optJSONObject("current")
        val hourlyObj = root.optJSONObject("hourly")
        val times = hourlyObj?.optJSONArray("time")
        val aqis = hourlyObj?.optJSONArray("us_aqi")
        val hours = mutableListOf<Pair<Long, Double>>()
        if (times != null && aqis != null) {
            val nowTrunc = java.time.LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
            for (i in 0 until times.length()) {
                val whenParsed = runCatching { java.time.LocalDateTime.parse(times.optString(i)) }.getOrNull() ?: continue
                if (whenParsed.isBefore(nowTrunc)) continue
                val aqiValue = aqis.optDouble(i, Double.NaN)
                if (!aqiValue.isNaN()) hours += whenParsed.atZone(java.time.ZoneId.systemDefault()).toEpochSecond() to aqiValue
                if (hours.size >= 12) break
            }
        }
        fun JSONObject.optDOrNull(key: String): Double? =
            if (isNull(key)) null else opt(key)?.toString()?.toDoubleOrNull()
        return AirQuality(
            aqi = current?.optDOrNull("us_aqi")?.let { kotlin.math.round(it).toInt() },
            pm25 = current?.optDOrNull("pm2_5"),
            hourly = hours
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

    /** Coordinates to fetch for, honouring the follow-my-location preference. */
    private fun resolveCoordinates(): Pair<String, String> {
        var lat = latitude()
        var lon = longitude()
        if (AutoRefresh.followLocation(appContext) &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        ) {
            val lm = appContext.getSystemService(LocationManager::class.java)
            val loc = lm?.let { manager ->
                listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .firstNotNullOfOrNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            }
            if (loc != null) {
                lat = "%.5f".format(java.util.Locale.ROOT, loc.latitude)
                lon = "%.5f".format(java.util.Locale.ROOT, loc.longitude)
                saveSettings(apiKey(), lat, lon, units())
            }
        }
        return lat to lon
    }

    suspend fun refresh() {
        if (_state.value.loading) return
        val key = apiKey()
        val (lat, lon) = resolveCoordinates()
        if (key.isBlank() || lat.isBlank() || lon.isBlank()) {
            _state.value = _state.value.copy(error = "Add your Pirate Weather API key and location in Settings.")
            return
        }
        _state.value = _state.value.copy(loading = true, error = null)
        try {
            val raw = withContext(Dispatchers.IO) { WeatherApi.fetchRaw(key, lat, lon, units()) }
            val data = withContext(Dispatchers.IO) { WeatherApi.parse(raw) }
            WeatherApi.saveCache(appContext, raw)
            com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(appContext)
            val aqi = withContext(Dispatchers.IO) {
                val la = lat.toDoubleOrNull()
                val lo = lon.toDoubleOrNull()
                if (la == null || lo == null) null else runCatching { WeatherApi.fetchAqi(la, lo) }.getOrNull()
            }
            _state.value = WeatherUiState(
                data = data,
                aqi = aqi,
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
