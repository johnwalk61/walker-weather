package com.walker.walkerweather.widget

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.walker.walkerweather.MainActivity
import com.walker.walkerweather.WeatherApi
import kotlin.math.roundToInt

/** Home-screen widget: current temperature/condition, today's high/low, next precip chance. */
class WalkerWeatherWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val saved = WeatherApi.loadCache(context)
        val data = saved?.first?.let { raw -> runCatching { WeatherApi.parse(raw) }.getOrNull() }
        val temp = data?.currently?.get("temperature")?.toDoubleOrNull()
        val icon = data?.currently?.get("icon") ?: ""
        val (emoji, label) = conditionDisplay(icon)
        val today = data?.daily?.firstOrNull()
        val nextPrecip = data?.hourly?.firstOrNull()?.precipProbability

        provideContent {
            GlanceTheme {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(GlanceTheme.colors.surface)
                        .padding(12.dp)
                        .clickable(actionStartActivity<MainActivity>()),
                ) {
                    Text(
                        text = "🌤️ Walker Weather",
                        style = TextStyle(
                            color = GlanceTheme.colors.primary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Spacer(modifier = GlanceModifier.height(4.dp))
                    if (data == null || temp == null) {
                        Text(
                            text = "Open Walker Weather to load",
                            style = TextStyle(
                                color = GlanceTheme.colors.onSurfaceVariant,
                                fontSize = 13.sp,
                            ),
                        )
                    } else {
                        Text(
                            text = "$emoji ${temp.roundToInt()}°",
                            style = TextStyle(
                                color = GlanceTheme.colors.onSurface,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        Text(
                            text = "$label · H ${today?.tempHigh?.roundToInt() ?: "—"}° L ${today?.tempLow?.roundToInt() ?: "—"}°",
                            style = TextStyle(
                                color = GlanceTheme.colors.onSurfaceVariant,
                                fontSize = 13.sp,
                            ),
                        )
                        if (nextPrecip != null) {
                            val pct = if (nextPrecip <= 1.0) nextPrecip * 100 else nextPrecip
                            Text(
                                text = "💧${pct.roundToInt()}% precip",
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurfaceVariant,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherWidget().updateAll(context)
        }
    }
}

class WalkerWeatherWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherWidget()
}

private fun conditionDisplay(icon: String): Pair<String, String> = when (icon) {
    "clear-day" -> "☀️" to "Clear"
    "clear-night" -> "🌙" to "Clear"
    "partly-cloudy-day" -> "⛅" to "Partly cloudy"
    "partly-cloudy-night" -> "☁️" to "Partly cloudy"
    "cloudy" -> "☁️" to "Cloudy"
    "overcast" -> "☁️" to "Overcast"
    "rain" -> "🌧️" to "Rain"
    "drizzle" -> "🌦️" to "Drizzle"
    "snow" -> "❄️" to "Snow"
    "sleet" -> "🌨️" to "Sleet"
    "fog" -> "🌫️" to "Fog"
    "wind" -> "💨" to "Windy"
    "hail" -> "🧊" to "Hail"
    "thunderstorm" -> "⛈️" to "Thunderstorm"
    "tornado" -> "🌪️" to "Tornado"
    else -> "🌡️" to icon.replace('-', ' ').replaceFirstChar { it.uppercase() }
}
