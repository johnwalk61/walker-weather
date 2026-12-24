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
import org.json.JSONArray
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

data class MinuteEntry(
    val epoch: Long,
    val precipIntensity: Double?,
    val precipProbability: Double?,
    val precipType: String?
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
    val longitude: Double,
    val minutely: List<MinuteEntry> = emptyList()
)

data class AirQuality(
    val aqi: Int?,
    val pm25: Double?,
    val hourly: List<Pair<Long, Double>>,
    /** Today's max pollen (grains/m³) by display name, when the API provides it. */
    val pollenTodayMax: Map<String, Double> = emptyMap()
)

data class WeatherUiState(
    val data: WeatherData? = null,
    val aqi: AirQuality? = null,
    val marine: MarineData? = null,
    val storm: StormRiskData? = null,
    val otherTemp: Double? = null,
    val otherProviderLabel: String? = null,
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

    fun fetchRaw(apiKey: String, latitude: String, longitude: String, units: String, provider: String = "pirate", owmKey: String = ""): String {
        val url = if (provider == "openweather") {
            if (owmKey.isBlank()) throw IOException("Add your OpenWeatherMap API key in Settings")
            "https://api.openweathermap.org/data/3.0/onecall?lat=$latitude&lon=$longitude&appid=$owmKey&units=metric&exclude=minutely"
        } else if (provider == "openmeteo") {
            val tempUnit = if (units == "us") "fahrenheit" else "celsius"
            val windUnit = when (units) { "us", "uk2" -> "mph"; "ca" -> "kmh"; else -> "ms" }
            val precipUnit = if (units == "us") "inch" else "mm"
            "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m,uv_index" +
                "&hourly=temperature_2m,apparent_temperature,dew_point_2m,relative_humidity_2m,precipitation,precipitation_probability,weather_code,cloud_cover,pressure_msl,uv_index,is_day,wind_speed_10m,wind_direction_10m,wind_gusts_10m,visibility" +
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
            throw IOException("${when (provider) { "openmeteo" -> "Open-Meteo"; "openweather" -> "OpenWeatherMap"; else -> "Pirate Weather" }} API returned $code: $snippet")
        }
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    fun parse(raw: String, units: String = "si"): WeatherData {
        val root = JSONObject(raw)
        val currentObj = root.optJSONObject("current")
        if (currentObj != null && currentObj.has("temp")) return parseOpenWeather(root, currentObj, units)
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
        val minutely = mutableListOf<MinuteEntry>()
        val minutelyData = root.optJSONObject("minutely")?.optJSONArray("data")
        if (minutelyData != null) {
            for (i in 0 until minOf(minutelyData.length(), 61)) {
                val item = minutelyData.optJSONObject(i) ?: continue
                minutely += MinuteEntry(
                    epoch = item.optLong("time"),
                    precipIntensity = item.optD("precipIntensity"),
                    precipProbability = item.optD("precipProbability"),
                    precipType = item.optString("precipType").ifBlank { null }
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
            longitude = root.optDouble("longitude"),
            minutely = minutely
        )
    }

    /** Current + next-12-hours US AQI / PM2.5 from the free Open-Meteo air-quality API. */
    fun fetchAqi(latitude: Double, longitude: Double): AirQuality? {
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$latitude&longitude=$longitude" +
            "&hourly=pm2_5,us_aqi,alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen" +
            "&current=us_aqi,pm2_5&timezone=auto"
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
        // Today's max per pollen type (grains/m³); absent/null outside coverage.
        val pollenTodayMax = mutableMapOf<String, Double>()
        if (times != null) {
            val todayStart = java.time.LocalDate.now().atStartOfDay()
            val tomorrowStart = todayStart.plusDays(1)
            val pollenVars = listOf(
                "alder_pollen" to "Alder", "birch_pollen" to "Birch", "grass_pollen" to "Grass",
                "mugwort_pollen" to "Mugwort", "olive_pollen" to "Olive", "ragweed_pollen" to "Ragweed"
            )
            for ((varName, displayName) in pollenVars) {
                val arr = hourlyObj?.optJSONArray(varName) ?: continue
                var maxV: Double? = null
                for (i in 0 until times.length()) {
                    val whenParsed = runCatching { java.time.LocalDateTime.parse(times.optString(i)) }.getOrNull() ?: continue
                    if (whenParsed.isBefore(todayStart) || !whenParsed.isBefore(tomorrowStart)) continue
                    val v = arr.optDouble(i, Double.NaN)
                    if (!v.isNaN() && (maxV == null || v > maxV)) maxV = v
                }
                maxV?.let { pollenTodayMax[displayName] = it }
            }
        }
        return AirQuality(
            aqi = current?.optDOrNull("us_aqi")?.let { kotlin.math.round(it).toInt() },
            pm25 = current?.optDOrNull("pm2_5"),
            hourly = hours,
            pollenTodayMax = pollenTodayMax
        )
    }

    private fun wmoIcon(code: Int, isDay: Boolean): String = when (code) {
        0 -> if (isDay) "clear-day" else "clear-night"
        1, 2 -> if (isDay) "partly-cloudy-day" else "partly-cloudy-night"
        3 -> "cloudy"
        45, 48 -> "fog"
        51, 53, 55, 61, 63, 65, 80, 81, 82 -> "rain"
        66, 67 -> "sleet"
        71, 73, 75, 77, 85, 86 -> "snow"
        95, 96, 99 -> "thunderstorm"
        else -> "cloudy"
    }

    private fun iconLabel(icon: String): String = when (icon) {
        "clear-day", "clear-night" -> "Clear"
        "partly-cloudy-day", "partly-cloudy-night" -> "Partly cloudy"
        "cloudy", "overcast" -> "Cloudy"
        "rain" -> "Rain"
        "drizzle" -> "Drizzle"
        "snow" -> "Snow"
        "sleet" -> "Sleet"
        "fog" -> "Fog"
        "wind" -> "Windy"
        "hail" -> "Hail"
        "thunderstorm" -> "Thunderstorm"
        "tornado" -> "Tornado"
        else -> icon.replace('-', ' ').replaceFirstChar { it.uppercase() }
    }

    /** OpenWeatherMap OneCall 3.0 -> WeatherData. Fetched in metric; converted
     *  here to the display units of the selected preset (like the other parsers'
     *  outputs), so the rest of the app stays provider-agnostic. */
    private fun parseOpenWeather(root: JSONObject, current: JSONObject, units: String): WeatherData {
        fun JSONObject.optD(key: String): Double? =
            if (isNull(key)) null else opt(key)?.toString()?.toDoubleOrNull()
        fun tempConv(c: Double?): Double? = c?.let { if (units == "us") it * 9.0 / 5.0 + 32.0 else it }
        fun windConv(ms: Double?): Double? = ms?.let {
            when (units) {
                "us", "uk2" -> it * 2.23694
                "ca" -> it * 3.6
                else -> it
            }
        }
        fun precipConv(mm: Double?): Double? = mm?.let { if (units == "us") it / 25.4 else it }
        fun visConv(m: Double?): Double? = m?.let { if (units == "us" || units == "uk2") it / 1609.344 else it / 1000.0 }
        fun owmIcon(code: String): String = when (code) {
            "01d" -> "clear-day"
            "01n" -> "clear-night"
            "02d" -> "partly-cloudy-day"
            "02n" -> "partly-cloudy-night"
            "03d", "03n", "04d", "04n" -> "cloudy"
            "09d", "09n", "10d", "10n" -> "rain"
            "11d", "11n" -> "thunderstorm"
            "13d", "13n" -> "snow"
            "50d", "50n" -> "fog"
            else -> "cloudy"
        }
        fun weatherIconOf(obj: JSONObject?): String =
            owmIcon(obj?.optJSONArray("weather")?.optJSONObject(0)?.optString("icon").orEmpty())
        fun precipOf(obj: JSONObject?): Double? {
            val rain = obj?.optJSONObject("rain")?.optD("1h")
            val snow = obj?.optJSONObject("snow")?.optD("1h")
            if (rain == null && snow == null) return null
            return (rain ?: 0.0) + (snow ?: 0.0)
        }

        val icon = weatherIconOf(current)
        val currently = linkedMapOf<String, String>()
        fun putNum(key: String, value: Double?) {
            if (value != null) currently[key] = value.toString()
        }
        putNum("temperature", tempConv(current.optD("temp")))
        putNum("apparentTemperature", tempConv(current.optD("feels_like")))
        current.optD("humidity")?.let { currently["humidity"] = (it / 100.0).toString() }
        putNum("windSpeed", windConv(current.optD("wind_speed")))
        putNum("windGust", windConv(current.optD("wind_gust")))
        putNum("windBearing", current.optD("wind_deg"))
        putNum("dewPoint", tempConv(current.optD("dew_point")))
        putNum("pressure", current.optD("pressure"))
        putNum("visibility", visConv(current.optD("visibility")))
        current.optD("clouds")?.let { currently["cloudCover"] = (it / 100.0).toString() }
        putNum("uvIndex", current.optD("uvi"))
        putNum("precipIntensity", precipConv(precipOf(current)))
        currently["icon"] = icon
        currently["summary"] = iconLabel(icon)

        val hourly = mutableListOf<HourEntry>()
        val hourlyArr = root.optJSONArray("hourly")
        if (hourlyArr != null) {
            for (i in 0 until minOf(hourlyArr.length(), 48)) {
                val item = hourlyArr.optJSONObject(i) ?: continue
                val entryIcon = weatherIconOf(item)
                hourly += HourEntry(
                    epoch = item.optLong("dt"),
                    icon = entryIcon,
                    temperature = tempConv(item.optD("temp")),
                    precipProbability = item.optD("pop"),
                    windSpeed = windConv(item.optD("wind_speed")),
                    summary = iconLabel(entryIcon),
                    apparentTemperature = tempConv(item.optD("feels_like")),
                    dewPoint = tempConv(item.optD("dew_point")),
                    humidity = item.optD("humidity")?.let { it / 100.0 },
                    uvIndex = item.optD("uvi"),
                    precipIntensity = precipConv(precipOf(item)),
                    precipAccumulation = null,
                    windGust = windConv(item.optD("wind_gust")),
                    cloudCover = item.optD("clouds")?.let { it / 100.0 },
                    pressure = item.optD("pressure")
                )
            }
        }

        val daily = mutableListOf<DayEntry>()
        val dailyArr = root.optJSONArray("daily")
        if (dailyArr != null) {
            for (i in 0 until dailyArr.length()) {
                val item = dailyArr.optJSONObject(i) ?: continue
                val tempObj = item.optJSONObject("temp")
                val feelsObj = item.optJSONObject("feels_like")
                val rainAmt = item.optD("rain")
                val snowAmt = item.optD("snow")
                daily += DayEntry(
                    epoch = item.optLong("dt"),
                    icon = weatherIconOf(item),
                    tempHigh = tempConv(tempObj?.optD("max")),
                    tempLow = tempConv(tempObj?.optD("min")),
                    precipProbability = item.optD("pop"),
                    windSpeed = windConv(item.optD("wind_speed")),
                    sunriseEpoch = item.optLong("sunrise"),
                    sunsetEpoch = item.optLong("sunset"),
                    apparentHigh = tempConv(feelsObj?.optD("day")),
                    apparentLow = null,
                    precipAccumulation = precipConv(if (rainAmt == null && snowAmt == null) null else (rainAmt ?: 0.0) + (snowAmt ?: 0.0)),
                    windGust = null,
                    uvIndex = item.optD("uvi"),
                    humidity = item.optD("humidity")?.let { it / 100.0 }
                )
            }
        }

        val alerts = mutableListOf<WeatherAlert>()
        val alertsArr = root.optJSONArray("alerts")
        if (alertsArr != null) {
            for (i in 0 until alertsArr.length()) {
                val item = alertsArr.optJSONObject(i) ?: continue
                val event = item.optString("event")
                alerts += WeatherAlert(
                    title = event,
                    severity = if (event.contains("Warning", ignoreCase = true)) "Severe" else "Minor",
                    startEpoch = item.optLong("start"),
                    endEpoch = item.optLong("end"),
                    description = item.optString("description"),
                    areas = item.optString("sender_name")
                )
            }
        }

        // Synthesized minutely for the next hour by interpolating hourly precip.
        fun lerp(a: Double?, b: Double?, frac: Double): Double? = when {
            a != null && b != null -> a + (b - a) * frac
            a != null -> a
            else -> b
        }
        val minutely = mutableListOf<MinuteEntry>()
        val nowSec = System.currentTimeMillis() / 1000
        val baseIdx = hourly.indexOfFirst { it.epoch > nowSec - 3600 }
        if (baseIdx >= 0 && hourly.size > 1) {
            val base = hourly[baseIdx]
            val next = hourly.getOrNull(baseIdx + 1)
            for (m in 0..60) {
                val frac = m / 60.0
                minutely += MinuteEntry(
                    epoch = base.epoch + m * 60L,
                    precipIntensity = lerp(base.precipIntensity, next?.precipIntensity, frac),
                    precipProbability = lerp(base.precipProbability, next?.precipProbability, frac),
                    precipType = null
                )
            }
        }

        return WeatherData(
            currently = currently,
            hourly = hourly,
            daily = daily,
            alerts = alerts,
            latitude = root.optDouble("lat"),
            longitude = root.optDouble("lon"),
            minutely = minutely
        )
    }

    private fun parseOpenMeteo(root: JSONObject): WeatherData {
        val zone = runCatching { java.time.ZoneId.of(root.optString("timezone")) }.getOrNull() ?: java.time.ZoneId.systemDefault()
        fun JSONObject.optD(key: String): Double? =
            if (isNull(key)) null else opt(key)?.toString()?.toDoubleOrNull()
        fun localEpoch(text: String): Long =
            runCatching { java.time.LocalDateTime.parse(text).atZone(zone).toEpochSecond() }.getOrDefault(0L)
        fun localDateEpoch(text: String): Long =
            runCatching { java.time.LocalDate.parse(text).atStartOfDay(zone).toEpochSecond() }.getOrDefault(0L)

        val current = root.optJSONObject("current") ?: JSONObject()
        val isDay = current.optInt("is_day", 1) == 1
        val icon = wmoIcon(current.optInt("weather_code"), isDay)
        val currently = linkedMapOf<String, String>()
        fun putNum(key: String, value: Double?) {
            if (value != null) currently[key] = value.toString()
        }
        putNum("temperature", current.optD("temperature_2m"))
        putNum("apparentTemperature", current.optD("apparent_temperature"))
        current.optD("relative_humidity_2m")?.let { currently["humidity"] = (it / 100.0).toString() }
        putNum("windSpeed", current.optD("wind_speed_10m"))
        putNum("windGust", current.optD("wind_gusts_10m"))
        putNum("windBearing", current.optD("wind_direction_10m"))
        putNum("pressure", current.optD("surface_pressure") ?: current.optD("pressure_msl"))
        current.optD("cloud_cover")?.let { currently["cloudCover"] = (it / 100.0).toString() }
        putNum("uvIndex", current.optD("uv_index"))
        putNum("precipIntensity", current.optD("precipitation"))
        currently["icon"] = icon
        currently["summary"] = iconLabel(icon)

        val hourlyObj = root.optJSONObject("hourly")
        fun hourlyArray(key: String): org.json.JSONArray? = hourlyObj?.optJSONArray(key)
        val hourlyKeys = listOf(
            "temperature_2m", "apparent_temperature", "dew_point_2m", "relative_humidity_2m",
            "precipitation", "precipitation_probability", "weather_code", "cloud_cover",
            "pressure_msl", "uv", "is_day", "wind_speed_10m", "wind_direction_10m",
            "wind_gusts_10m", "visibility"
        )
        val nowSec = System.currentTimeMillis() / 1000
        val hourly = mutableListOf<HourEntry>()
        val times = hourlyArray("time")
        if (times != null) {
            for (i in 0 until times.length()) {
                val epoch = localEpoch(times.optString(i))
                if (epoch < nowSec - 3600) continue
                fun hv(key: String): Double? {
                    val arr = hourlyArray(key) ?: return null
                    return if (arr.isNull(i)) null else arr.optDouble(i).takeIf { !it.isNaN() }
                }
                val code = hv("weather_code")?.toInt() ?: 3
                val day = (hv("is_day") ?: 1.0) >= 1.0
                val entryIcon = wmoIcon(code, day)
                hourly += HourEntry(
                    epoch = epoch,
                    icon = entryIcon,
                    temperature = hv("temperature_2m"),
                    precipProbability = hv("precipitation_probability")?.let { it / 100.0 },
                    windSpeed = hv("wind_speed_10m"),
                    summary = iconLabel(entryIcon),
                    apparentTemperature = hv("apparent_temperature"),
                    dewPoint = hv("dew_point_2m"),
                    humidity = hv("relative_humidity_2m")?.let { it / 100.0 },
                    uvIndex = hv("uv_index"),
                    precipIntensity = hv("precipitation"),
                    precipAccumulation = null,
                    windGust = hv("wind_gusts_10m"),
                    cloudCover = hv("cloud_cover")?.let { it / 100.0 },
                    pressure = hv("pressure_msl")
                )
                if (hourly.size >= 48) break
            }
            // Current UV + visibility from the hourly series at the current hour.
            val currentEntry = hourly.firstOrNull { it.epoch <= nowSec } ?: hourly.firstOrNull()
            currentEntry?.uvIndex?.let { currently["uvIndex"] = it.toString() }
            val visArr = hourlyArray("visibility")
            if (visArr != null) {
                var visIndex = 0
                for (idx in 0 until times.length()) {
                    if (localEpoch(times.optString(idx)) <= nowSec) visIndex = idx else break
                }
                val vis = visArr.optDouble(visIndex)
                if (!vis.isNaN()) currently["visibility"] = (vis / 1000.0).toString()
            }
        }

        val dailyObj = root.optJSONObject("daily")
        fun dailyArray(key: String): org.json.JSONArray? = dailyObj?.optJSONArray(key)
        val daily = mutableListOf<DayEntry>()
        val dailyTimes = dailyArray("time")
        if (dailyTimes != null) {
            for (i in 0 until dailyTimes.length()) {
                fun dv(key: String): Double? {
                    val arr = dailyArray(key) ?: return null
                    return if (arr.isNull(i)) null else arr.optDouble(i).takeIf { !it.isNaN() }
                }
                daily += DayEntry(
                    epoch = localDateEpoch(dailyTimes.optString(i)),
                    icon = wmoIcon(dv("weather_code")?.toInt() ?: 3, true),
                    tempHigh = dv("temperature_2m_max"),
                    tempLow = dv("temperature_2m_min"),
                    precipProbability = dv("precipitation_probability_max")?.let { it / 100.0 },
                    windSpeed = dv("wind_speed_10m_max"),
                    sunriseEpoch = localEpoch(dailyArray("sunrise")?.optString(i).orEmpty()),
                    sunsetEpoch = localEpoch(dailyArray("sunset")?.optString(i).orEmpty()),
                    apparentHigh = dv("apparent_temperature_max"),
                    apparentLow = dv("apparent_temperature_min"),
                    precipAccumulation = dv("precipitation_sum"),
                    windGust = dv("wind_gusts_10m_max"),
                    uvIndex = dv("uv_index_max"),
                    humidity = null
                )
            }
        }
        // Synthesized minutely for the next hour by interpolating hourly precip.
        fun lerp(a: Double?, b: Double?, frac: Double): Double? = when {
            a != null && b != null -> a + (b - a) * frac
            a != null -> a
            else -> b
        }
        val minutely = mutableListOf<MinuteEntry>()
        val baseIdx = hourly.indexOfFirst { it.epoch > nowSec - 3600 }
        if (baseIdx >= 0 && hourly.size > 1) {
            val base = hourly[baseIdx]
            val next = hourly.getOrNull(baseIdx + 1)
            for (m in 0..60) {
                val frac = m / 60.0
                minutely += MinuteEntry(
                    epoch = base.epoch + m * 60L,
                    precipIntensity = lerp(base.precipIntensity, next?.precipIntensity, frac),
                    precipProbability = lerp(base.precipProbability, next?.precipProbability, frac),
                    precipType = null
                )
            }
        }
        return WeatherData(
            currently = currently,
            hourly = hourly,
            daily = daily,
            alerts = emptyList(),
            latitude = root.optDouble("latitude"),
            longitude = root.optDouble("longitude"),
            minutely = minutely
        )
    }

    /** Wave data from the free Open-Meteo Marine API (null when unavailable, e.g. far inland). */
    fun fetchMarine(latitude: Double, longitude: Double): MarineData? {
        val url = "https://marine-api.open-meteo.com/v1/marine?latitude=$latitude&longitude=$longitude" +
            "&hourly=wave_height,wave_period,wave_direction&current=wave_height,wave_period,wave_direction&timezone=auto&forecast_days=2"
        val text = httpGet(url) ?: return null
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val current = root.optJSONObject("current") ?: return null
        fun JSONObject.n(key: String): Double? = if (isNull(key)) null else opt(key)?.toString()?.toDoubleOrNull()
        val height = current.n("wave_height") ?: return null
        val zone = runCatching { java.time.ZoneId.of(root.optString("timezone")) }.getOrNull() ?: java.time.ZoneId.systemDefault()
        val hours = mutableListOf<Pair<Long, Double>>()
        val hourlyObj = root.optJSONObject("hourly")
        val times = hourlyObj?.optJSONArray("time")
        val heights = hourlyObj?.optJSONArray("wave_height")
        if (times != null && heights != null) {
            val nowTrunc = java.time.LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
            for (i in 0 until times.length()) {
                val parsed = runCatching { java.time.LocalDateTime.parse(times.optString(i)) }.getOrNull() ?: continue
                if (parsed.isBefore(nowTrunc)) continue
                val h = heights.optDouble(i, Double.NaN)
                if (!h.isNaN()) hours += parsed.atZone(zone).toEpochSecond() to h
                if (hours.size >= 12) break
            }
        }
        return MarineData(
            heightM = height,
            periodS = current.n("wave_period"),
            directionDeg = current.n("wave_direction"),
            hourly = hours
        )
    }

    /** CAPE + lightning potential from Open-Meteo (for the storm-risk row). */
    fun fetchStorm(latitude: Double, longitude: Double): StormRiskData? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
            "&current=cape,lightning_potential&hourly=cape,lightning_potential&timezone=auto&forecast_days=1"
        val text = httpGet(url) ?: return null
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        fun JSONObject.n(key: String): Double? = if (isNull(key)) null else opt(key)?.toString()?.toDoubleOrNull()
        val current = root.optJSONObject("current")
        var cape = current?.n("cape")
        var lightning = current?.n("lightning_potential")
        if (cape == null && lightning == null) {
            val hourlyObj = root.optJSONObject("hourly")
            val times = hourlyObj?.optJSONArray("time")
            val capes = hourlyObj?.optJSONArray("cape")
            val bolts = hourlyObj?.optJSONArray("lightning_potential")
            if (times != null && capes != null) {
                val nowTrunc = java.time.LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
                for (i in 0 until times.length()) {
                    val parsed = runCatching { java.time.LocalDateTime.parse(times.optString(i)) }.getOrNull() ?: continue
                    if (parsed.isBefore(nowTrunc)) continue
                    cape = if (capes.isNull(i)) null else capes.optDouble(i).takeIf { !it.isNaN() }
                    lightning = bolts?.let { if (it.isNull(i)) null else it.optDouble(i).takeIf { v -> !v.isNaN() } }
                    break
                }
            }
        }
        if (cape == null && lightning == null) return null
        return StormRiskData(cape = cape, lightning = lightning)
    }

    private fun httpGet(url: String): String? = try {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "WalkerWeather (Android)")
        }
        if (connection.responseCode !in 200..299) null
        else connection.inputStream.bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        null
    }

    fun alertFingerprint(data: WeatherData): String =
        data.alerts.joinToString("|") { "${it.title}|${it.startEpoch}|${it.endEpoch}" }

    fun saveCache(context: Context, raw: String) {
        context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE).edit()
            .putString(CACHE_KEY, raw)
            .putLong(CACHE_AT, System.currentTimeMillis())
            .apply()
        runCatching { recordTempHistory(context, raw) }
    }

    private const val HISTORY_PREFS = "walker_weather_history"
    private const val HISTORY_KEY = "temp_history_json"

    /** Keeps a rolling ~10-day hourly temperature history for "vs yesterday" comparisons. */
    private fun recordTempHistory(context: Context, raw: String) {
        val temp = parse(raw).currently["temperature"]?.toDoubleOrNull() ?: return
        val epoch = System.currentTimeMillis() / 1000
        val prefs = context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(HISTORY_KEY, "[]") ?: "[]") }.getOrNull() ?: JSONArray()
        val hourBucket = epoch / 3600
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val e = item.optLong("epoch", 0L)
            if (e <= 0 || e / 3600 == hourBucket) continue
            if (epoch - e > 10 * 24 * 3600) continue
            kept.put(item)
        }
        kept.put(JSONObject().apply {
            put("epoch", epoch)
            put("temp", temp)
        })
        prefs.edit().putString(HISTORY_KEY, kept.toString()).apply()
    }

    /** Temperature closest to this time yesterday (within ±90 min), if recorded. */
    fun yesterdayTempAtSameHour(context: Context): Double? {
        val prefs = context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(HISTORY_KEY, "[]") ?: "[]") }.getOrNull() ?: return null
        val target = System.currentTimeMillis() / 1000 - 24 * 3600
        var best: Pair<Long, Double>? = null
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val e = item.optLong("epoch", 0L)
            if (e <= 0) continue
            val t = if (item.isNull("temp")) null else item.optDouble("temp", Double.NaN).takeIf { !it.isNaN() }
            if (t == null) continue
            if (best == null || kotlin.math.abs(e - target) < kotlin.math.abs(best.first - target)) best = e to t
        }
        val b = best ?: return null
        return if (kotlin.math.abs(b.first - target) <= 90 * 60) b.second else null
    }

    /** Recorded (epoch, temperature) history, oldest first — for the history graph. */
    fun loadTempHistory(context: Context): List<Pair<Long, Double>> {
        val prefs = context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(HISTORY_KEY, "[]") ?: "[]") }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Pair<Long, Double>>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val e = item.optLong("epoch", 0L)
            val t = if (item.isNull("temp")) null else item.optDouble("temp", Double.NaN).takeIf { !it.isNaN() }
            if (e > 0 && t != null) out += e to t
        }
        return out.sortedBy { it.first }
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
                WeatherUiState(data = WeatherApi.parse(raw, units()), fetchedAt = at.takeIf { it > 0 }, fromCache = true)
            }.getOrDefault(WeatherUiState())
        } ?: WeatherUiState()
    )
    val state: StateFlow<WeatherUiState> = _state

    fun apiKey(): String = securePrefs.getString("api_key", "") ?: ""
    fun owmKey(): String = securePrefs.getString("owm_key", "") ?: ""
    fun latitude(): String = securePrefs.getString("latitude", "") ?: ""
    fun longitude(): String = securePrefs.getString("longitude", "") ?: ""
    fun units(): String = securePrefs.getString("units", "si") ?: "si"
    fun provider(): String = securePrefs.getString("provider", "pirate") ?: "pirate"

    /** Effective provider: keyed providers only when their key is saved; otherwise Open-Meteo (no key needed). */
    fun effectiveProvider(): String = when {
        provider() == "pirate" && apiKey().isBlank() -> "openmeteo"
        provider() == "openweather" && owmKey().isBlank() -> "openmeteo"
        else -> provider()
    }

    fun saveSettings(apiKey: String, latitude: String, longitude: String, units: String, provider: String = provider(), owmKey: String? = null) {
        securePrefs.edit()
            .putString("api_key", apiKey.trim())
            .putString("latitude", latitude.trim())
            .putString("longitude", longitude.trim())
            .putString("units", units)
            .putString("provider", provider)
            .apply()
        if (owmKey != null) {
            securePrefs.edit().putString("owm_key", owmKey.trim()).apply()
        }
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
        val provider = effectiveProvider()
        if ((provider == "pirate" && key.isBlank()) || (provider == "openweather" && owmKey().isBlank()) || lat.isBlank() || lon.isBlank()) {
            _state.value = _state.value.copy(
                error = when (provider) {
                    "pirate" -> "Add your Pirate Weather API key and location in Settings."
                    "openweather" -> "Add your OpenWeatherMap API key and location in Settings."
                    else -> "Add coordinates in Settings."
                }
            )
            return
        }
        _state.value = _state.value.copy(loading = true, error = null)
        try {
            val raw = withContext(Dispatchers.IO) { WeatherApi.fetchRaw(key, lat, lon, units(), provider, owmKey()) }
            val data = withContext(Dispatchers.IO) { WeatherApi.parse(raw, units()) }
            WeatherApi.saveCache(appContext, raw)
            com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(appContext)
            val aqi = withContext(Dispatchers.IO) {
                val la = lat.toDoubleOrNull()
                val lo = lon.toDoubleOrNull()
                if (la == null || lo == null) null else runCatching { WeatherApi.fetchAqi(la, lo) }.getOrNull()
            }
            val marine = withContext(Dispatchers.IO) {
                val la2 = lat.toDoubleOrNull()
                val lo2 = lon.toDoubleOrNull()
                if (la2 == null || lo2 == null) null else runCatching { WeatherApi.fetchMarine(la2, lo2) }.getOrNull()
            }
            val storm = withContext(Dispatchers.IO) {
                val la2 = lat.toDoubleOrNull()
                val lo2 = lon.toDoubleOrNull()
                if (la2 == null || lo2 == null) null else runCatching { WeatherApi.fetchStorm(la2, lo2) }.getOrNull()
            }
            // Alternate-source temperature for side-by-side comparison (free
            // Open-Meteo fetch when primary is Pirate; Pirate only if key saved).
            val alt = withContext(Dispatchers.IO) {
                runCatching {
                    val altProvider = if (provider == "pirate" || provider == "openweather") "openmeteo" else "pirate"
                    if (altProvider == "pirate" && key.isBlank()) {
                        null
                    } else {
                        val altRaw = WeatherApi.fetchRaw(key, lat, lon, units(), altProvider, owmKey())
                        val altTemp = WeatherApi.parse(altRaw, units()).currently["temperature"]?.toDoubleOrNull()
                        val label = if (altProvider == "pirate") "Pirate" else "Open-Meteo"
                        altTemp?.let { it to label }
                    }
                }.getOrNull()
            }
            if (AutoRefresh.persistentEnabled(appContext)) {
                PersistentWeatherNotification.update(appContext, data, units())
            } else {
                PersistentWeatherNotification.clear(appContext)
            }
            _state.value = WeatherUiState(
                data = data,
                aqi = aqi,
                marine = marine,
                storm = storm,
                otherTemp = alt?.first,
                otherProviderLabel = alt?.second,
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
