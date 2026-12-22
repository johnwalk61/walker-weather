package com.walker.walkerweather.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.glance.GlanceId
import androidx.glance.unit.ColorProvider
import androidx.glance.unit.FixedColorProvider
import androidx.glance.LocalSize
import androidx.compose.runtime.remember
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.width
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
        val bgMode = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_background", "theme") ?: "theme"
        val useLightText = bgMode in setOf("transparent", "translucent", "dark", "sky")

        provideContent {
            GlanceTheme {
                val contentColor = if (useLightText) FixedColorProvider(Color.White) else GlanceTheme.colors.onSurface
                val subColor = if (useLightText) FixedColorProvider(Color(0xCCFFFFFF)) else GlanceTheme.colors.onSurfaceVariant
                val bgProvider = when (bgMode) {
                    "dark" -> FixedColorProvider(Color(0xFF10151D))
                    "light" -> FixedColorProvider(Color(0xFFF4F8FB))
                    "translucent" -> FixedColorProvider(Color(0x99000000))
                    "transparent", "sky" -> null
                    else -> GlanceTheme.colors.surface
                }
                Box(GlanceModifier.fillMaxSize()) {
                    if (bgMode == "sky") {
                        Image(
                            provider = ImageProvider(skyGradientBitmap()),
                            contentDescription = null,
                            modifier = GlanceModifier.fillMaxSize(),
                            contentScale = androidx.glance.layout.ContentScale.Crop
                        )
                    }
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .then(if (bgProvider != null) GlanceModifier.background(bgProvider) else GlanceModifier)
                        .padding(12.dp)
                        .clickable(actionStartActivity<MainActivity>()),
                ) {
                    if (data == null || temp == null) {
                        Text(
                            text = "Open Walker Weather to load",
                            style = TextStyle(
                                color = subColor,
                                fontSize = 13.sp,
                            ),
                        )
                    } else {
                        // Scale the tall temperature to the actual widget height.
                        val widgetSize = LocalSize.current
                        val tempHeight = (widgetSize.height * 0.60f).coerceAtLeast(36.dp)
                        val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                            Configuration.UI_MODE_NIGHT_YES
                        val tempBitmap = remember(temp, widgetSize) {
                            val density = context.resources.displayMetrics.density
                            renderTallTemperature(
                                context = context,
                                temperature = "${temp.roundToInt()}°",
                                maxWidthPx = (widgetSize.width.value * density * 0.9f).toInt(),
                                maxHeightPx = (tempHeight.value * density).toInt(),
                                color = if (useLightText || isNight) 0xFFFFFFFF.toInt() else 0xFF1A1C1E.toInt()
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = emoji,
                                style = TextStyle(
                                    color = contentColor,
                                    fontSize = (tempHeight.value * 0.38f).sp,
                                ),
                            )
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Image(
                                provider = ImageProvider(tempBitmap),
                                contentDescription = null,
                                modifier = GlanceModifier.height(tempHeight)
                            )
                        }
                        Text(
                            text = "$label · H ${today?.tempHigh?.roundToInt() ?: "—"}° L ${today?.tempLow?.roundToInt() ?: "—"}°",
                            style = TextStyle(
                                color = subColor,
                                fontSize = 13.sp,
                            ),
                        )
                        if (nextPrecip != null) {
                            val pct = if (nextPrecip <= 1.0) nextPrecip * 100 else nextPrecip
                            Text(
                                text = "💧${pct.roundToInt()}% precip",
                                style = TextStyle(
                                    color = subColor,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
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

private var cachedTallTypeface: Typeface? = null

/** Widgets can't load custom fonts, so draw the temperature bitmap with
 *  Google Sans Flex at condensed width (52), like Overcast's widget. */
private fun tallTempTypeface(context: Context): Typeface {
    cachedTallTypeface?.let { return it }
    val face = try {
        val file = java.io.File(context.cacheDir, "widget_google_sans_flex.ttf")
        synchronized(Unit) {
            if (!file.exists() || file.length() == 0L) {
                context.resources.openRawResource(com.walker.walkerweather.R.font.google_sans_flex).use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }
        }
        Typeface.Builder(file).setFontVariationSettings("'wdth' 52, 'wght' 400, 'ROND' 100").build()
    } catch (e: Exception) {
        null
    } ?: Typeface.DEFAULT
    cachedTallTypeface = face
    return face
}

private fun renderTallTemperature(
    context: Context,
    temperature: String,
    maxWidthPx: Int,
    maxHeightPx: Int,
    color: Int
): Bitmap {
    val face = tallTempTypeface(context)
    val hasDegree = temperature.endsWith("°")
    val digits = temperature.removeSuffix("°")
    fun paint(size: Float, paintColor: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = paintColor
        typeface = face
        letterSpacing = -0.03f
        textSize = size
    }
    val measureSize = 300f
    val baseDigits = Rect()
    paint(measureSize, color).getTextBounds(digits, 0, digits.length, baseDigits)
    val degreeBounds = Rect()
    if (hasDegree) paint(measureSize * 0.42f, color).getTextBounds("°", 0, 1, degreeBounds)
    val baseSide = if (hasDegree) degreeBounds.width() + measureSize * 0.05f else 0f
    val totalW = baseDigits.width() + 2 * baseSide
    val scale = minOf(
        maxWidthPx.coerceAtLeast(1).toFloat() / totalW.coerceAtLeast(1f),
        maxHeightPx.coerceAtLeast(1).toFloat() / baseDigits.height().coerceAtLeast(1)
    )
    val size = measureSize * scale
    val digitBounds = Rect()
    paint(size, color).getTextBounds(digits, 0, digits.length, digitBounds)
    val side = if (hasDegree) (degreeBounds.width() * scale) + size * 0.05f else 0f
    val pad = 2
    val width = kotlin.math.ceil(digitBounds.width() + 2 * side).toInt() + pad * 2
    val height = digitBounds.height() + pad * 2
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val digitsLeft = pad + side
    canvas.drawText(digits, digitsLeft - digitBounds.left, (pad - digitBounds.top).toFloat(), paint(size, color))
    if (hasDegree) {
        val degreeLeft = digitsLeft + digitBounds.width() + size * 0.05f
        val degBounds = Rect()
        paint(size * 0.42f, color).getTextBounds("°", 0, 1, degBounds)
        canvas.drawText("°", degreeLeft - degBounds.left, (pad - degBounds.top).toFloat(), paint(size * 0.42f, color))
    }
    return bitmap
}

private fun skyGradientBitmap(): Bitmap {
    val bmp = Bitmap.createBitmap(16, 128, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint().apply {
        shader = android.graphics.LinearGradient(
            0f, 0f, 0f, 128f,
            android.graphics.Color.parseColor("#2F80ED"),
            android.graphics.Color.parseColor("#9ED8FF"),
            android.graphics.Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, 16f, 128f, paint)
    return bmp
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
