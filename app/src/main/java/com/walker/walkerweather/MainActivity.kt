package com.walker.walkerweather

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.glance.appwidget.updateAll
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.lifecycle.lifecycleScope
import com.walker.walkerweather.widget.WidgetPlaceNameKey
import com.walker.walkerweather.widget.WidgetPlaceLatitudeKey
import com.walker.walkerweather.widget.WidgetPlaceLongitudeKey
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalTextApi::class)
private val AppFontFamily = FontFamily(
    Font(
        R.font.google_sans_flex,
        FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("ROND", 100f),
            FontVariation.weight(FontWeight.Normal.weight)
        )
    ),
    Font(
        R.font.google_sans_flex,
        FontWeight.Medium,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("ROND", 100f),
            FontVariation.weight(FontWeight.Medium.weight)
        )
    ),
    Font(
        R.font.google_sans_flex,
        FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("ROND", 100f),
            FontVariation.weight(FontWeight.SemiBold.weight)
        )
    ),
    Font(
        R.font.google_sans_flex,
        FontWeight.Bold,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("ROND", 100f),
            FontVariation.weight(FontWeight.Bold.weight)
        )
    )
)

/** Condensed-width variant for the big temperature, like Overcast's header digits. */
@OptIn(ExperimentalTextApi::class)
private val TallTempFontFamily = FontFamily(
    Font(
        R.font.google_sans_flex,
        FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.width(52f),
            FontVariation.Setting("ROND", 100f)
        )
    )
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = AppFontFamily, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = AppFontFamily, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = AppFontFamily, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp)
)

class MainActivity : ComponentActivity() {
    private lateinit var repository: WeatherRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = WeatherRepository(this)
        // One-time migration (v1.26): Respect Do Not Disturb used to default
        // OFF and saving Settings persisted "false", so spoken alerts talked
        // through DND at night. Turn it on once for existing installs; users
        // can disable it again in Settings.
        val autoPrefs = getSharedPreferences(AutoRefresh.PREFS, MODE_PRIVATE)
        if (!autoPrefs.getBoolean("honor_dnd_migrated_v126", false)) {
            autoPrefs.edit()
                .putBoolean("honor_dnd", true)
                .putBoolean("honor_dnd_migrated_v126", true)
                .apply()
        }
        val preferences = getSharedPreferences("walker_weather_preferences", MODE_PRIVATE)
        setContent {
            val systemDark = isSystemInDarkTheme()
            var darkTheme by remember { mutableStateOf(preferences.getBoolean("dark_theme", systemDark)) }
            MaterialTheme(
                colorScheme = if (darkTheme) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this),
                typography = AppTypography
            ) {
                App(
                    repository = repository,
                    darkTheme = darkTheme,
                    initialSection = intent?.getStringExtra("open_section"),
                    onDarkThemeChange = { enabled ->
                        darkTheme = enabled
                        preferences.edit().putBoolean("dark_theme", enabled).apply()
                        com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(this)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(
    repository: WeatherRepository,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    initialSection: String? = null
) {
    val state by repository.state.collectAsState()
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    var settingsOpen by remember { mutableStateOf(false) }
    var appUpdate by remember { mutableStateOf<AppUpdate?>(null) }
    var updateDismissed by remember { mutableStateOf(false) }
    var lastUpdateCheck by remember { mutableLongStateOf(0L) }
    var placeLabel by remember { mutableStateOf("") }

    // Settings form state (loaded from prefs each time the dialog opens).
    var apiKeyInput by remember { mutableStateOf("") }
    var owmKeyInput by remember { mutableStateOf("") }
    var latInput by remember { mutableStateOf("") }
    var lonInput by remember { mutableStateOf("") }
    var unitsInput by remember { mutableStateOf("si") }
    var providerInput by remember { mutableStateOf("pirate") }
    var intervalInput by remember { mutableIntStateOf(30) }
    var notifOn by remember { mutableStateOf(false) }
    var speakOn by remember { mutableStateOf(false) }
    var honorDndOn by remember { mutableStateOf(false) }
    var iconStyle by remember {
        mutableStateOf(
            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
                .getString("weather_icon_style", "emoji") ?: "emoji"
        )
    }
    var iconStyleInput by remember { mutableStateOf("emoji") }
    var widgetBgInput by remember { mutableStateOf("theme") }
    var widgetStripInput by remember { mutableStateOf("hours") }
    var followOn by remember { mutableStateOf(false) }
    var dayPreviewOn by remember { mutableStateOf(false) }
    var rainOn by remember { mutableStateOf(true) }
    var previewHourInput by remember { mutableIntStateOf(7) }
    var alertMinSevInput by remember { mutableStateOf("all") }
    var persistentOn by remember { mutableStateOf(false) }
    var flatLayoutOn by remember {
        mutableStateOf(
            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
                .getBoolean("flat_layout", false)
        )
    }
    var flatInput by remember { mutableStateOf(false) }
    var windUnitOverride by remember {
        mutableStateOf(appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).getString("wind_unit_override", "") ?: "")
    }
    var pressureUnitOverride by remember {
        mutableStateOf(appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).getString("pressure_unit_override", "") ?: "")
    }
    var precipUnitOverride by remember {
        mutableStateOf(appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).getString("precip_unit_override", "") ?: "")
    }
    var windUnitInput by remember { mutableStateOf("") }
    var pressureUnitInput by remember { mutableStateOf("") }
    var precipUnitInput by remember { mutableStateOf("") }
    var followLocationPending by remember { mutableStateOf(false) }
    var settingsError by remember { mutableStateOf("") }
    var places by remember { mutableStateOf(loadPlaces(appContext)) }
    var currentPlace by remember { mutableStateOf(currentPlaceName(appContext)) }
    var pendingPlaceName by remember { mutableStateOf("") }
    var placeSearchInput by remember { mutableStateOf("") }
    var placeResults by remember { mutableStateOf<List<SavedPlace>>(emptyList()) }
    var placeSearching by remember { mutableStateOf(false) }

    fun fillFromLastKnownLocation() {
        val lm = appContext.getSystemService(LocationManager::class.java)
        val loc = lm?.let { manager ->
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .firstNotNullOfOrNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
        }
        if (loc == null) {
            Toast.makeText(appContext, "No recent device location — enter coordinates manually.", Toast.LENGTH_LONG).show()
        } else {
            latInput = "%.5f".format(Locale.ROOT, loc.latitude)
            lonInput = "%.5f".format(Locale.ROOT, loc.longitude)
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            fillFromLastKnownLocation()
            if (followLocationPending) {
                followLocationPending = false
                followOn = true
            }
        } else {
            followLocationPending = false
            Toast.makeText(appContext, "Location permission not granted — enter coordinates manually.", Toast.LENGTH_LONG).show()
        }
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            notifOn = true
        } else {
            Toast.makeText(appContext, "Notifications not granted — weather alerts stay off.", Toast.LENGTH_LONG).show()
        }
    }

    fun switchPlace(place: SavedPlace) {
        val lat = "%.5f".format(Locale.ROOT, place.latitude)
        val lon = "%.5f".format(Locale.ROOT, place.longitude)
        repository.saveSettings(repository.apiKey(), lat, lon, repository.units())
        setCurrentPlace(appContext, place.name)
        currentPlace = place.name
        scope.launch { repository.refresh() }
    }

    fun openSettings() {
        apiKeyInput = repository.apiKey()
        owmKeyInput = repository.owmKey()
        latInput = repository.latitude()
        lonInput = repository.longitude()
        unitsInput = repository.units()
        providerInput = repository.provider()
        intervalInput = AutoRefresh.intervalMinutes(appContext)
        notifOn = AutoRefresh.notificationsEnabled(appContext)
        speakOn = AutoRefresh.speakEnabled(appContext)
        honorDndOn = Speaker.honorDndEnabled(appContext)
        widgetBgInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_background", "theme") ?: "theme"
        iconStyleInput = iconStyle
        widgetStripInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_forecast_strip", "hours") ?: "hours"
        followOn = AutoRefresh.followLocation(appContext)
        dayPreviewOn = AutoRefresh.dayPreviewEnabled(appContext)
        rainOn = AutoRefresh.rainNotificationsEnabled(appContext)
        previewHourInput = AutoRefresh.previewHour(appContext)
        alertMinSevInput = AutoRefresh.alertMinSeverity(appContext)
        persistentOn = AutoRefresh.persistentEnabled(appContext)
        flatInput = flatLayoutOn
        windUnitInput = windUnitOverride
        pressureUnitInput = pressureUnitOverride
        precipUnitInput = precipUnitOverride
        settingsError = ""
        pendingPlaceName = currentPlace
        placeSearchInput = ""
        placeResults = emptyList()
        settingsOpen = true
    }

    fun useDeviceLocation() {
        if (Build.VERSION.SDK_INT >= 23 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            fillFromLastKnownLocation()
        }
    }

    fun shareWeather() {
        val d = state.data ?: return
        val tempUnit = if (repository.units() == "us") "°F" else "°C"
        val temp = d.currently["temperature"]?.toDoubleOrNull()?.let { kotlin.math.round(it).toInt() }
        val (emoji, label) = conditionDisplay(d.currently["icon"] ?: "")
        val today = d.daily.firstOrNull()
        val lines = listOfNotNull(
            "🌤️ Walker Weather — ${currentPlace.ifBlank { placeLabel }}",
            temp?.let { "$emoji $it$tempUnit · ${d.currently["summary"] ?: label}" },
            today?.let { "High ${today.tempHigh?.roundToInt() ?: "—"}° · Low ${today.tempLow?.roundToInt() ?: "—"}°" },
            rainSoonText(d.hourly),
            if (d.alerts.isNotEmpty()) "⚠️ ${d.alerts.size} weather alert(s) active" else null
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Walker Weather")
            putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n"))
        }
        appContext.startActivity(Intent.createChooser(intent, "Share weather"))
    }

    fun checkForUpdates() {
        Toast.makeText(appContext, "Checking GitHub for updates…", Toast.LENGTH_SHORT).show()
        scope.launch {
            when (val outcome = UpdateChecker.checkVerbose(appContext, "walker-weather")) {
                is UpdateChecker.UpdateCheckOutcome.Found -> { appUpdate = outcome.update; updateDismissed = false }
                is UpdateChecker.UpdateCheckOutcome.UpToDate ->
                    Toast.makeText(appContext, "You're up to date (v${UpdateChecker.installedVersion(appContext)}; latest is v${outcome.latestTag})", Toast.LENGTH_LONG).show()
                is UpdateChecker.UpdateCheckOutcome.Failed ->
                    Toast.makeText(appContext, outcome.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!(repository.effectiveProvider() == "pirate" && repository.apiKey().isBlank())) repository.refresh()
    }

    // Refresh on resume when we have no data yet or it's stale (>10 min), so
    // opening the app doesn't show an old temperature while widgets (updated
    // by the worker) already show newer data.
    DisposableEffect(Unit) {
        val activity = appContext as? ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            val isStale = state.fetchedAt == null ||
                System.currentTimeMillis() - (state.fetchedAt ?: 0L) > 10 * 60 * 1000L
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && (state.data == null || isStale) && !(repository.effectiveProvider() == "pirate" && repository.apiKey().isBlank())) {
                scope.launch { repository.refresh() }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    // Re-check for app updates on resume (throttled to hourly); also repaint
    // the widget so theme/background changes are reflected immediately.
    DisposableEffect(Unit) {
        val activity = appContext as? ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(appContext)
                val now = System.currentTimeMillis()
                if (now - lastUpdateCheck > 3_600_000L) {
                    lastUpdateCheck = now
                    scope.launch {
                        val found = UpdateChecker.check(appContext, "walker-weather")
                        if (found != null) { appUpdate = found; updateDismissed = false }
                    }
                }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    val data = state.data
    LaunchedEffect(data?.latitude, data?.longitude) {
        val lat = data?.latitude
        val lon = data?.longitude
        placeLabel = if (lat == null || lon == null) {
            ""
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val results = Geocoder(appContext, Locale.getDefault()).getFromLocation(lat, lon, 1)
                    val place = results?.firstOrNull()
                    val city = place?.locality ?: place?.subAdminArea ?: ""
                    val area = place?.adminArea ?: ""
                    listOf(city, area).filter { it.isNotBlank() }.joinToString(", ")
                }.getOrNull().orEmpty()
            }
        }
    }

    val scrollState = rememberScrollState()
    // Overcast-style scroll collapse: drives hero shrink, backdrop blur and
    // the sticky collapsed summary line (all from one scroll progress).
    val collapseProgress = (scrollState.value / with(LocalDensity.current) { 140.dp.toPx() }).coerceIn(0f, 1f)
    // Flat (Overcast-style) layout: transparent surfaces scoped to the main
    // scroll content only, so dialogs/settings keep their normal containers.
    val contentColorScheme = if (flatLayoutOn) {
        val base = MaterialTheme.colorScheme
        val fg = if (darkTheme) Color.White else Color(0xFF10151D)
        val fgVar = if (darkTheme) Color(0xCCFFFFFF) else Color(0xFF44474F)
        base.copy(
            surface = Color.Transparent,
            surfaceVariant = Color.Transparent,
            surfaceContainerLowest = Color.Transparent,
            surfaceContainerLow = Color.Transparent,
            surfaceContainer = Color.Transparent,
            surfaceContainerHigh = Color.Transparent,
            surfaceContainerHighest = Color.Transparent,
            background = Color.Transparent,
            onSurface = fg,
            onSurfaceVariant = fgVar,
            onBackground = fg
        )
    } else {
        MaterialTheme.colorScheme
    }
    var chartSelectedIndex by remember { mutableIntStateOf(-1) }
    var selectedHour by remember { mutableStateOf<HourEntry?>(null) }
    var selectedDay by remember { mutableStateOf<DayEntry?>(null) }
    var showAlertsDialog by remember { mutableStateOf(false) }
    // Widget tap-zone deep links: scroll to the hourly/daily section once measured.
    var hourlySectionY by remember { mutableIntStateOf(-1) }
    var dailySectionY by remember { mutableIntStateOf(-1) }
    var deepLinkScrolled by remember { mutableStateOf(false) }
    // Tapping an alert notification opens the alert popup directly.
    LaunchedEffect(initialSection, data?.alerts?.size) {
        if (initialSection == "alerts" && !data?.alerts.isNullOrEmpty()) {
            showAlertsDialog = true
        }
    }
    LaunchedEffect(initialSection, hourlySectionY, dailySectionY) {
        if (deepLinkScrolled) return@LaunchedEffect
        val target = when (initialSection) {
            "hourly" -> hourlySectionY
            "daily" -> dailySectionY
            else -> -1
        }
        if (target > 0) {
            scrollState.animateScrollTo(target)
            deepLinkScrolled = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Walker Weather") },
                actions = {
                    TextButton(enabled = state.data != null, onClick = { shareWeather() }) { Text("↗ Share") }
                    TextButton(
                        enabled = !state.loading && !(repository.effectiveProvider() == "pirate" && repository.apiKey().isBlank()),
                        onClick = { scope.launch { repository.refresh() } }
                    ) { Text("⟳ Update") }
                    IconButton(onClick = { openSettings() }) {
                        Text("⚙", style = MaterialTheme.typography.headlineSmall)
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            Box(
                Modifier.matchParentSize()
                    .blur(radius = (collapseProgress * 18f).dp)
                    .background(conditionGradient(state.data?.currently?.get("icon") ?: "", darkTheme))
            ) {
                WeatherEffectLayer(icon = state.data?.currently?.get("icon") ?: "", modifier = Modifier.matchParentSize())
            }
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = { scope.launch { repository.refresh() } },
            modifier = Modifier.fillMaxSize()
        ) {
            if (repository.effectiveProvider() == "pirate" && repository.apiKey().isBlank()) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("🌤️", style = MaterialTheme.typography.displayMedium)
                    Spacer(Modifier.height(16.dp))
                    Text("Welcome to Walker Weather", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Add your free Pirate Weather API key and a location in Settings, then tap Update to load current conditions, hourly and daily forecasts, and alerts.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { openSettings() }) { Text("Open settings") }
                }
            } else if (data == null) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (state.loading) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text("Loading weather…", style = MaterialTheme.typography.bodyLarge)
                    } else {
                        Text("🌧️", style = MaterialTheme.typography.displayMedium)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            state.error ?: "No weather data yet. Tap ⟳ Update to load it.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { scope.launch { repository.refresh() } }) { Text("⟳ Update now") }
                    }
                }
            } else {
                val units = repository.units()
                val tempUnit = if (units == "us") "°F" else "°C"
                val windUnit = when (units) { "us", "uk2" -> "mph"; "ca" -> "km/h"; else -> "m/s" }
                val distUnit = if (units == "us" || units == "uk2") "mi" else "km"
                val pressureUnit = if (units == "us") "inHg" else "hPa"
                MaterialTheme(colorScheme = contentColorScheme) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(scrollState).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                currentPlace.ifBlank { placeLabel.ifBlank { "%.4f, %.4f".format(Locale.ROOT, data.latitude, data.longitude) } },
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1
                            )
                            Text(
                                "Updated ${formatClock(state.fetchedAt)}${state.fetchedAt?.let { " (${ageText(it)})" }.orEmpty()}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (state.fromCache) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text("Cached", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (places.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(places) { place ->
                                FilterChip(
                                    selected = place.name == currentPlace,
                                    onClick = { switchPlace(place) },
                                    label = { Text(place.name) },
                                    leadingIcon = { Text("📍") }
                                )
                            }
                        }
                    }
                    if (state.error != null) {
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Text(
                                "Update failed: ${state.error}" + if (state.fromCache || state.fetchedAt != null) " Showing last good data." else "",
                                Modifier.padding(12.dp),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    // Current conditions
                    Card(Modifier.fillMaxWidth()) {
                        Box {
                            WeatherEffectLayer(icon = data.currently["icon"] ?: "", modifier = Modifier.matchParentSize())
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("NOW", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            val (emoji, conditionLabel) = conditionDisplay(data.currently["icon"] ?: "")
                            // Overcast-style: hero temp shrinks as the content scrolls up.
                            val shrinkDistancePx = with(LocalDensity.current) { 140.dp.toPx() }
                            val collapseProgress = (scrollState.value / shrinkDistancePx).coerceIn(0f, 1f)
                            val heroTempSize = 120f + (52f - 120f) * collapseProgress
                            val heroEmojiSize = 36f + (20f - 36f) * collapseProgress
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = (8f - 6f * collapseProgress).dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val scrubHour = if (chartSelectedIndex > 0) data.hourly.getOrNull(chartSelectedIndex) else null
                                if (scrubHour != null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.clickable { chartSelectedIndex = -1 }
                                    ) {
                                        Text(
                                            "Preview ${epochTime(scrubHour.epoch, "h a")} ✕",
                                            Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                }
                                WeatherGlyph(icon = scrubHour?.icon ?: (data.currently["icon"] ?: ""), style = iconStyle, size = heroEmojiSize.dp)
                                Row(verticalAlignment = Alignment.Top) {
                                    Text(
                                        scrubHour?.temperature?.let { formatNum(it.toString()) } ?: formatNum(data.currently["temperature"]),
                                        fontFamily = TallTempFontFamily,
                                        fontSize = heroTempSize.sp,
                                        lineHeight = (heroTempSize * 0.87f).sp,
                                        letterSpacing = ((-4f + 3f * collapseProgress).sp)
                                    )
                                    Text(
                                        tempUnit,
                                        fontFamily = TallTempFontFamily,
                                        fontSize = (36f + (20f - 36f) * collapseProgress).sp,
                                        lineHeight = (36f + (20f - 36f) * collapseProgress).sp,
                                        modifier = Modifier.padding(top = (14f - 8f * collapseProgress).dp)
                                    )
                                }
                                Text(
                                    scrubHour?.summary?.takeIf { it.isNotBlank() }
                                        ?: (data.currently["summary"]?.ifBlank { conditionLabel } ?: conditionLabel),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    if (scrubHour != null) {
                                        "💧${percentText(scrubHour.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: "")} precip"
                                    } else {
                                        "Feels like ${formatNum(data.currently["apparentTemperature"])}$tempUnit"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (scrubHour == null) {
                                    val yesterdayTemp = remember(data) { WeatherApi.yesterdayTempAtSameHour(appContext) }
                                    val diff = yesterdayTemp?.let { y ->
                                        data.currently["temperature"]?.toDoubleOrNull()?.let { now ->
                                            kotlin.math.round(now - y).toInt()
                                        }
                                    }
                                    if (diff != null && diff != 0) {
                                        Text(
                                            if (diff > 0) "↗ $diff° warmer than yesterday at this hour"
                                            else "↘ ${-diff}° cooler than yesterday at this hour",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            HorizontalDivider()
                            DetailRow("Humidity", percentText(data.currently["humidity"]))
                            DetailRow(
                                "Wind",
                                windText(data.currently["windSpeed"], units, windUnitOverride, repository.effectiveProvider(), data.currently["windBearing"])
                            )
                            DetailRow("Gusts", windText(data.currently["windGust"], units, windUnitOverride, repository.effectiveProvider()))
                            DetailRow("Dew point", "${formatNum(data.currently["dewPoint"])}$tempUnit")
                            DetailRow("Pressure", pressureText(data.currently["pressure"], units, pressureUnitOverride, repository.effectiveProvider()))
                            DetailRow("UV index", formatNum(data.currently["uvIndex"], 0))
                            val uvPeak = data.hourly.filter { entry ->
                                entry.uvIndex != null &&
                                    Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
                            }.maxByOrNull { it.uvIndex ?: 0.0 }
                            uvPeak?.let { DetailRow("UV peak", "${it.uvIndex!!.roundToInt()} at ${epochTime(it.epoch, "h:mm a")}") }
                            DetailRow("Visibility", "${formatNum(data.currently["visibility"])} $distUnit")
                            DetailRow("Cloud cover", percentText(data.currently["cloudCover"]))
                            DetailRow("Precip chance", percentText(data.currently["precipProbability"]))
                            state.otherTemp?.let { altTemp ->
                                DetailRow(
                                    "Alt source (${state.otherProviderLabel ?: "other"})",
                                    "${formatNum(altTemp.toString())}$tempUnit"
                                )
                            }
                            val today = data.daily.firstOrNull()
                            if (today != null && today.sunriseEpoch > 0) {
                                DetailRow("Sunrise", epochTime(today.sunriseEpoch, "h:mm a"))
                            }
                            if (today != null && today.sunsetEpoch > 0) {
                                DetailRow("Sunset", epochTime(today.sunsetEpoch, "h:mm a"))
                            }
                            DetailRow("Moon", moonPhaseText(LocalDate.now()))
                            val moonEvents = remember(data.latitude, data.longitude) {
                                moonRiseSet(LocalDate.now(), data.latitude, data.longitude)
                            }
                            moonEvents.first?.let { DetailRow("Moonrise", epochTime(it, "h:mm a")) }
                            moonEvents.second?.let { DetailRow("Moonset", epochTime(it, "h:mm a")) }
                            state.storm?.let { stormData ->
                                stormRiskLabel(stormData)?.let { label -> DetailRow("Storm risk", label) }
                            }
                        }
                        }
                    }

                    DaySummaryCard(data, state.aqi, tempUnit)

                    // Rain starting soon (mirrors Walker Info): first upcoming hour at >=50% precip chance.
                    val rainSoon = data.hourly.drop(1).firstOrNull { entry ->
                        val p = entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
                        p >= 0.5
                    }
                    if (rainSoon != null) {
                        val rainPct = ((rainSoon.precipProbability ?: 0.0).let { if (it <= 1.0) it * 100 else it }).roundToInt()
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("🌧", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Rain likely starting around ${epochTime(rainSoon.epoch, "EEE h:mm a")} ($rainPct% chance)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }

                    // Alerts: compact banner only; full details in a popup dialog.
                    if (data.alerts.isNotEmpty()) {
                        Card(
                            Modifier.fillMaxWidth().clickable { showAlertsDialog = true },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("⚠️", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${data.alerts.size} weather alert${if (data.alerts.size == 1) "" else "s"}: ${data.alerts.first().title}",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1
                                )
                                Text(
                                    "View ›",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    state.aqi?.let { AqiCard(it) }

                    state.aqi?.let { PollenCard(it) }

                    state.marine?.let { MarineCard(it, repository.units()) }

                    TemperatureChartCard(
                        data.hourly,
                        repository.units(),
                        repository.effectiveProvider(),
                        windUnitOverride,
                        pressureUnitOverride,
                        chartSelectedIndex
                    ) { chartSelectedIndex = it }

                    MinutelyRainCard(data.minutely, repository.units())

                    TempHistoryCard(appContext)

                    HourlyTableCard(
                        data.hourly,
                        repository.units(),
                        repository.effectiveProvider(),
                        windUnitOverride,
                        pressureUnitOverride,
                        precipUnitOverride,
                        iconStyle
                    )

                    SunArcCard(data.daily.firstOrNull(), data.latitude, data.longitude, data.hourly)

                    ActivitiesCard(data.hourly, data.daily.firstOrNull(), repository.units())

                    RadarCard(latitude = data.latitude, longitude = data.longitude)

                    // Hourly strip
                    Text("Next hours", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(top = 4.dp).onGloballyPositioned { hourlySectionY = it.positionInParent().y.toInt() })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(data.hourly) { hour ->
                            Card(Modifier.width(88.dp).clickable { selectedHour = hour }) {
                                Column(
                                    Modifier.padding(10.dp).fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(epochTime(hour.epoch, "h a"), style = MaterialTheme.typography.labelLarge)
                                    WeatherGlyph(icon = hour.icon, style = iconStyle, size = 28.dp)
                                    Text(
                                        hour.temperature?.let { "${it.roundToInt()}°" } ?: "—",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                    Text(
                                        "💧${percentText(hour.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: "")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Daily strip
                    Text("Next days", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(top = 4.dp).onGloballyPositioned { dailySectionY = it.positionInParent().y.toInt() })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(data.daily) { day ->
                            Card(Modifier.width(128.dp).clickable { selectedDay = day }) {
                                Column(
                                    Modifier.padding(12.dp).fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(epochTime(day.epoch, "EEE"), style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    Text(epochTime(day.epoch, "MMM d"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    WeatherGlyph(icon = day.icon, style = iconStyle, size = 28.dp)
                                    Text(
                                        "${day.tempHigh?.roundToInt() ?: "—"}° / ${day.tempLow?.roundToInt() ?: "—"}°",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                    Text(
                                        "💧${percentText(day.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: "")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "💨 ${day.windSpeed?.let { "${it.roundToInt()} $windUnit" } ?: "—"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        (when (repository.effectiveProvider()) { "openmeteo" -> "Data: Open-Meteo"; "openweather" -> "Data: OpenWeatherMap"; else -> "Data: Pirate Weather API" }) +
                            (state.fetchedAt?.let { " · updated ${formatClock(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                }
                }
            }
        }
        // Collapsed sticky summary (Overcast-style): fades in at the top once
        // the hero has scrolled away — temp · condition · H/L on one line.
        if (collapseProgress > 0.35f) {
            data?.let { wd ->
                val stickyTemp = wd.currently["temperature"]?.toDoubleOrNull()
                if (stickyTemp != null) {
                    val (_, stickyLabel) = conditionDisplay(wd.currently["icon"] ?: "")
                    val stickyToday = wd.daily.firstOrNull()
                    Box(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .alpha(collapseProgress)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            shadowElevation = 4.dp,
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Text(
                                "${stickyTemp.roundToInt()}° · $stickyLabel · H ${stickyToday?.tempHigh?.roundToInt() ?: "—"}° L ${stickyToday?.tempLow?.roundToInt() ?: "—"}°",
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        }
    }

    selectedHour?.let { hour ->
        AlertDialog(
            onDismissRequest = { selectedHour = null },
            title = { Text(epochTime(hour.epoch, "EEE h:mm a")) },
            text = {
                Column {
                    DetailRow("Temperature", "${formatNum(hour.temperature?.toString())}°")
                    hour.apparentTemperature?.let { DetailRow("Feels like", "${formatNum(it.toString())}°") }
                    DetailRow("Precip chance", percentText(hour.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: ""))
                    hour.precipIntensity?.let { DetailRow("Precip rate", precipRateText(it, repository.units(), precipUnitOverride)) }
                    hour.precipAccumulation?.let { DetailRow("Precip amount", precipAmountText(it, repository.units(), precipUnitOverride)) }
                    hour.humidity?.let { DetailRow("Humidity", percentText(it.toString())) }
                    hour.uvIndex?.let { DetailRow("UV index", formatNum(it.toString(), 0)) }
                    hour.dewPoint?.let { DetailRow("Dew point", "${formatNum(it.toString())}°") }
                    hour.windSpeed?.let { DetailRow("Wind", "${formatNum(it.toString())} ${windUnitFor(repository.units())}") }
                    hour.windGust?.let { DetailRow("Gusts", "${formatNum(it.toString())} ${windUnitFor(repository.units())}") }
                    hour.cloudCover?.let { DetailRow("Cloud cover", percentText(it.toString())) }
                    hour.pressure?.let { DetailRow("Pressure", "${formatNum(it.toString())} ${if (repository.units() == "us") "inHg" else "hPa"}") }
                }
            },
            confirmButton = { TextButton(onClick = { selectedHour = null }) { Text("Done") } }
        )
    }

    selectedDay?.let { day ->
        AlertDialog(
            onDismissRequest = { selectedDay = null },
            title = { Text(epochTime(day.epoch, "EEEE, MMM d")) },
            text = {
                Column {
                    DetailRow("High / Low", "${day.tempHigh?.let { formatNum(it.toString(), 0) } ?: "—"}° / ${day.tempLow?.let { formatNum(it.toString(), 0) } ?: "—"}°")
                    DetailRow("Day", conditionDisplay(day.icon).second)
                    val nightEntry = data?.hourly?.filter { entry ->
                        Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault()).toLocalDate() ==
                            Instant.ofEpochSecond(day.epoch).atZone(ZoneId.systemDefault()).toLocalDate()
                    }?.minByOrNull { entry ->
                        kotlin.math.abs(Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault()).hour - 23)
                    }
                    nightEntry?.let { entry ->
                        DetailRow(
                            "Night",
                            "${conditionDisplay(entry.icon).second} · ${entry.temperature?.let { "${it.roundToInt()}°" } ?: "—"} at ${epochTime(entry.epoch, "h:mm a")}"
                        )
                    }
                    day.apparentHigh?.let { DetailRow("Feels high", "${formatNum(it.toString())}°") }
                    day.apparentLow?.let { DetailRow("Feels low", "${formatNum(it.toString())}°") }
                    DetailRow("Precip chance", percentText(day.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: ""))
                    day.precipAccumulation?.let { DetailRow("Precip total", "${formatNum(it.toString())} ${if (repository.units() == "us") "in" else "mm"}") }
                    day.windSpeed?.let { DetailRow("Wind", "${formatNum(it.toString())} ${windUnitFor(repository.units())}") }
                    day.windGust?.let { DetailRow("Gusts", "${formatNum(it.toString())} ${windUnitFor(repository.units())}") }
                    day.uvIndex?.let { DetailRow("UV max", formatNum(it.toString(), 0)) }
                    if (day.sunriseEpoch > 0) DetailRow("Sunrise", epochTime(day.sunriseEpoch, "h:mm a"))
                    if (day.sunsetEpoch > 0) DetailRow("Sunset", epochTime(day.sunsetEpoch, "h:mm a"))
                    if (day.sunriseEpoch > 0 && day.sunsetEpoch > day.sunriseEpoch) {
                        val dayTwi = remember(day.epoch, data?.latitude, data?.longitude) {
                            civilTwilight(
                                Instant.ofEpochSecond(day.epoch).atZone(ZoneId.systemDefault()).toLocalDate(),
                                data?.latitude ?: 0.0,
                                data?.longitude ?: 0.0
                            )
                        }
                        DetailRow("Golden hour (evening)", epochRangeLabel(day.sunsetEpoch - 3600, day.sunsetEpoch))
                        DetailRow(
                            "Blue hour (evening)",
                            epochRangeLabel(day.sunsetEpoch, dayTwi.second ?: day.sunsetEpoch + 1800)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedDay = null }) { Text("Done") } }
        )
    }

    if (showAlertsDialog) {
        val alerts = data?.alerts.orEmpty()
        AlertDialog(
            onDismissRequest = { showAlertsDialog = false },
            title = { Text("⚠️ Weather alerts") },
            text = {
                if (alerts.isEmpty()) {
                    Text("No active alerts right now.")
                } else {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        alerts.forEachIndexed { index, alert ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        alert.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (alert.severity.isNotBlank()) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.error,
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                alert.severity.uppercase(Locale.ROOT),
                                                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onError
                                            )
                                        }
                                    }
                                }
                                Text(
                                    "${epochTime(alert.startEpoch, "EEE h:mm a")} – ${epochTime(alert.endEpoch, "EEE h:mm a")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (alert.description.isNotBlank()) {
                                    Text(alert.description, style = MaterialTheme.typography.bodyMedium)
                                }
                                if (alert.areas.isNotBlank()) {
                                    Text(
                                        "Areas: ${alert.areas}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (index < alerts.lastIndex) HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAlertsDialog = false }) { Text("Done") } }
        )
    }

    if (appUpdate != null && !updateDismissed) {
        UpdateAvailableDialog(appUpdate!!) { updateDismissed = true }
    }

    if (settingsOpen) {
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text("Walker Weather settings") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        apiKeyInput, { apiKeyInput = it },
                        label = { Text("Pirate Weather API key") },
                        placeholder = { Text("Enter your API key") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Text(
                        "Get a free key at pirateweather.net — stored only on this device (encrypted).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Forecast provider", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("pirate" to "Pirate Weather", "openmeteo" to "Open-Meteo (no key)", "openweather" to "OpenWeatherMap").forEach { (value, label) ->
                            FilterChip(selected = providerInput == value, onClick = { providerInput = value }, label = { Text(label) })
                        }
                    }
                    if (providerInput == "pirate" && apiKeyInput.isBlank()) {
                        Text(
                            "No key saved — Open-Meteo will be used until you add one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    } else if (providerInput == "openmeteo") {
                        Text(
                            "Open-Meteo needs no API key. Weather alerts are Pirate-only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (providerInput == "openweather" && owmKeyInput.isBlank()) {
                        Text(
                            "No OpenWeatherMap key saved — Open-Meteo will be used until you add one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (providerInput == "openweather") {
                        OutlinedTextField(
                            owmKeyInput, { owmKeyInput = it },
                            label = { Text("OpenWeatherMap API key") },
                            placeholder = { Text("OneCall 3.0 key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Text(
                            "Get a key at openweathermap.org (OneCall 3.0) — stored only on this device (encrypted). Alerts included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            latInput, { latInput = it; pendingPlaceName = "" },
                            label = { Text("Latitude") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            lonInput, { lonInput = it; pendingPlaceName = "" },
                            label = { Text("Longitude") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    OutlinedButton(onClick = { useDeviceLocation() }, modifier = Modifier.fillMaxWidth()) {
                        Text("📍 Use my location")
                    }
                    SettingsSwitchRow("Follow my location", "Update coordinates from device location on each refresh", followOn) { on ->
                        if (on && Build.VERSION.SDK_INT >= 23 &&
                            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                        ) {
                            followLocationPending = true
                            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        } else {
                            followOn = on
                        }
                    }
                    OutlinedTextField(
                        placeSearchInput, { placeSearchInput = it },
                        label = { Text("Search city") },
                        placeholder = { Text("e.g. Toronto") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedButton(
                        enabled = !placeSearching,
                        onClick = {
                            val query = placeSearchInput.trim()
                            if (query.isBlank()) {
                                settingsError = "Type a city name to search."
                                return@OutlinedButton
                            }
                            placeSearching = true
                            scope.launch {
                                val results = searchPlaces(query)
                                placeSearching = false
                                placeResults = results
                                if (results.isEmpty()) settingsError = "No places found for “$query”."
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (placeSearching) "Searching…" else "🔍 Search places") }
                    placeResults.forEach { place ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                latInput = "%.5f".format(Locale.ROOT, place.latitude)
                                lonInput = "%.5f".format(Locale.ROOT, place.longitude)
                                pendingPlaceName = place.name
                                placeResults = emptyList()
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("📍 ${place.name}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (places.isNotEmpty()) {
                        Text("Saved places", style = MaterialTheme.typography.titleSmall)
                        places.forEach { place ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    place.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f).clickable {
                                        latInput = "%.5f".format(Locale.ROOT, place.latitude)
                                        lonInput = "%.5f".format(Locale.ROOT, place.longitude)
                                        pendingPlaceName = place.name
                                        placeResults = emptyList()
                                    }.padding(vertical = 6.dp)
                                )
                                TextButton(onClick = {
                                    places = places.filterNot { it == place }
                                    savePlaces(appContext, places)
                                }) { Text("✕") }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val la = latInput.trim().toDoubleOrNull()
                            val lo = lonInput.trim().toDoubleOrNull()
                            if (la == null || lo == null) {
                                settingsError = "Enter valid latitude/longitude first."
                                return@OutlinedButton
                            }
                            val nm = pendingPlaceName.ifBlank { "%.4f, %.4f".format(Locale.ROOT, la, lo) }
                            val newPlace = SavedPlace(nm, la, lo)
                            if (places.none { it.latitude == la && it.longitude == lo }) {
                                places = places + newPlace
                                savePlaces(appContext, places)
                            }
                            pendingPlaceName = nm
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save current coordinates as a place") }
                    Text("Units", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("si" to "°C · m/s", "us" to "°F · mph", "ca" to "°C · km/h", "uk2" to "°C · mph").forEach { (value, label) ->
                            FilterChip(selected = unitsInput == value, onClick = { unitsInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Wind unit", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "Auto", "kmh" to "km/h", "mph" to "mph", "ms" to "m/s").forEach { (value, label) ->
                            FilterChip(selected = windUnitInput == value, onClick = { windUnitInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Pressure unit", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "Auto", "hpa" to "hPa", "inhg" to "inHg", "kpa" to "kPa").forEach { (value, label) ->
                            FilterChip(selected = pressureUnitInput == value, onClick = { pressureUnitInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Precipitation unit", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "Auto", "mm" to "mm", "in" to "in").forEach { (value, label) ->
                            FilterChip(selected = precipUnitInput == value, onClick = { precipUnitInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Auto-refresh", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Off", 15 to "15 min", 30 to "30 min", 60 to "1h").forEach { (value, label) ->
                            FilterChip(selected = intervalInput == value, onClick = { intervalInput = value }, label = { Text(label) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Alert notifications", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (providerInput == "openmeteo") "Alerts are not available from Open-Meteo" else "New weather alerts (needs an auto-refresh interval above)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = notifOn,
                            onCheckedChange = { on ->
                                notifOn = on
                                if (on && Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )
                    }
                    if (notifOn) {
                        Text("Alert severity", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("all" to "All alerts", "minor" to "Minor+", "moderate" to "Moderate+", "severe" to "Severe+").forEach { (value, label) ->
                                FilterChip(selected = alertMinSevInput == value, onClick = { alertMinSevInput = value }, label = { Text(label) })
                            }
                        }
                        Text(
                            "Only notifications at this severity or above (the in-app banner still shows all).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SettingsSwitchRow("Speak alerts aloud", "Announce new alerts with the device voice", speakOn) { speakOn = it }
                    SettingsSwitchRow("Respect Do Not Disturb", "Voice announcements only speak while DND is off", honorDndOn) { honorDndOn = it }
                    SettingsSwitchRow("Morning day preview", "Daily summary at the chosen time (needs auto-refresh on)", dayPreviewOn) { dayPreviewOn = it }
                    if (dayPreviewOn) {
                        Text("Preview time", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(6, 7, 8, 9).forEach { hour ->
                                FilterChip(
                                    selected = previewHourInput == hour,
                                    onClick = { previewHourInput = hour },
                                    label = { Text("$hour AM") }
                                )
                            }
                        }
                    }
                    SettingsSwitchRow("Persistent notification", "Ongoing current-temp notification in the shade (needs auto-refresh on)", persistentOn) { persistentOn = it }
                    SettingsSwitchRow("Rain starting & stopping", "When rain is likely starting (3h) or ending soon (needs auto-refresh on)", rainOn) { on ->
                        rainOn = on
                        if (on && Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                Speaker.speak(appContext, "Walker Weather test voice. Weather alert announcements will sound like this.", userInitiated = true)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Test voice") }
                    OutlinedButton(onClick = { checkForUpdates() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Check for updates")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Dark theme", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Switch(checked = darkTheme, onCheckedChange = { onDarkThemeChange(it) })
                    }
                    SettingsSwitchRow("Flat layout (Overcast-style)", "Cards transparent — content sits directly on the gradient", flatInput) { flatInput = it }
                    Text("Weather icons", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("emoji" to "😀 Emoji", "drawn" to "✏️ Drawn", "symbols" to "☀ Symbols", "none" to "None").forEach { (value, label) ->
                            FilterChip(selected = iconStyleInput == value, onClick = { iconStyleInput = value }, label = { Text(label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("clear-day", "cloudy", "rain", "snow").forEach { sample ->
                            WeatherGlyph(icon = sample, style = iconStyleInput, size = 28.dp)
                        }
                        Text("Samples", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("Widget background", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "theme" to "Theme", "sky" to "Sky", "dark" to "Dark",
                            "light" to "Light", "translucent" to "Translucent", "transparent" to "Transparent"
                        ).forEach { (value, label) ->
                            FilterChip(selected = widgetBgInput == value, onClick = { widgetBgInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Widget forecast strip", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("off" to "Off", "hours" to "Next hours", "days" to "Next days").forEach { (value, label) ->
                            FilterChip(selected = widgetStripInput == value, onClick = { widgetStripInput = value }, label = { Text(label) })
                        }
                    }
                    Text(
                        "Shown below the temperature when the widget is tall enough.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (settingsError.isNotBlank()) {
                        Text(settingsError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val lat = latInput.trim().toDoubleOrNull()
                    val lon = lonInput.trim().toDoubleOrNull()
                    when {
                        lat == null || lat !in -90.0..90.0 -> settingsError = "Latitude must be between -90 and 90."
                        lon == null || lon !in -180.0..180.0 -> settingsError = "Longitude must be between -180 and 180."
                        else -> {
                            repository.saveSettings(apiKeyInput, latInput, lonInput, unitsInput, providerInput, owmKeyInput)
                            setCurrentPlace(appContext, pendingPlaceName)
                            currentPlace = pendingPlaceName
                            AutoRefresh.setInterval(appContext, intervalInput)
                            AutoRefresh.setNotificationsEnabled(appContext, notifOn)
                            AutoRefresh.setSpeakEnabled(appContext, speakOn)
                            AutoRefresh.setHonorDndEnabled(appContext, honorDndOn)
                            AutoRefresh.setFollowLocation(appContext, followOn)
                            AutoRefresh.setDayPreviewEnabled(appContext, dayPreviewOn)
                            AutoRefresh.setRainNotificationsEnabled(appContext, rainOn)
                            AutoRefresh.setPreviewHour(appContext, previewHourInput)
                            AutoRefresh.setAlertMinSeverity(appContext, alertMinSevInput)
                            AutoRefresh.setPersistentEnabled(appContext, persistentOn)
                            if (!persistentOn) PersistentWeatherNotification.clear(appContext)
                            iconStyle = iconStyleInput
                            flatLayoutOn = flatInput
                            windUnitOverride = windUnitInput
                            pressureUnitOverride = pressureUnitInput
                            precipUnitOverride = precipUnitInput
                            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).edit()
                                .putString("weather_icon_style", iconStyleInput)
                                .putString("widget_background", widgetBgInput)
                                .putString("widget_forecast_strip", widgetStripInput)
                                .putString("wind_unit_override", windUnitInput)
                                .putString("pressure_unit_override", pressureUnitInput)
                                .putString("precip_unit_override", precipUnitInput)
                                .putBoolean("flat_layout", flatInput).apply()
                            com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(appContext)
                            settingsOpen = false
                            scope.launch { repository.refresh() }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { settingsOpen = false }) { Text("Cancel") } }
        )
    }
}

/** Full-screen ambient gradient by condition (Overcast-style sky background). */
private fun conditionGradient(icon: String, dark: Boolean): Brush {
    val stops = when (icon) {
        "clear-day" -> if (dark) listOf(Color(0xFF0B1E3A), Color(0xFF14406E)) else listOf(Color(0xFF4A90D9), Color(0xFFBFE3FF))
        "clear-night" -> listOf(Color(0xFF070B1E), Color(0xFF17264A))
        "rain", "drizzle", "thunderstorm", "hail" ->
            if (dark) listOf(Color(0xFF101820), Color(0xFF22303E)) else listOf(Color(0xFF5B7A99), Color(0xFFB9CBD9))
        "snow", "sleet" ->
            if (dark) listOf(Color(0xFF1B2735), Color(0xFF33455A)) else listOf(Color(0xFFDCE9F5), Color(0xFFF4F9FF))
        else -> if (dark) listOf(Color(0xFF14181D), Color(0xFF1E242E)) else listOf(Color(0xFFF2F5F9), Color(0xFFE3EAF2))
    }
    return Brush.verticalGradient(stops)
}

/** Animated weather backdrop (rain streaks, drifting snow, sun glow, stars)
 *  drawn behind the current-conditions card, inspired by Overcast's effects. */
@Composable
private fun WeatherEffectLayer(icon: String, modifier: Modifier = Modifier) {
    val effect = when (icon) {
        "rain", "drizzle", "thunderstorm", "hail" -> "rain"
        "snow", "sleet" -> "snow"
        "clear-day" -> "sun"
        "clear-night" -> "stars"
        else -> "none"
    }
    if (effect == "none") return
    val duration = if (effect == "rain") 650 else 5000
    val transition = rememberInfiniteTransition(label = "weather-effect")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = duration, easing = LinearEasing), RepeatMode.Restart),
        label = "weather-effect-progress"
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (effect) {
            "sun" -> {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFFFC94D).copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(w * 0.85f, h * 0.15f),
                        radius = w * 0.55f
                    ),
                    radius = w * 0.55f,
                    center = Offset(w * 0.85f, h * 0.15f)
                )
            }
            "stars" -> {
                for (i in 0 until 60) {
                    val x = ((i * 137) % 1000) / 1000f * w
                    val y = ((i * 89) % 1000) / 1000f * h
                    drawCircle(Color.White.copy(alpha = 0.25f + (i % 5) * 0.12f), radius = 1.6f, center = Offset(x, y))
                }
            }
            "rain" -> {
                val count = (w / 14).toInt().coerceIn(40, 140)
                for (i in 0 until count) {
                    val seedX = ((i * 97) % 1000) / 1000f
                    val seedY = ((i * 57) % 1000) / 1000f
                    val x = seedX * w
                    val y = ((seedY + progress) % 1f) * h
                    drawLine(Color(0xFF7FB2E5).copy(alpha = 0.35f), Offset(x, y), Offset(x - 4f, y + 14f), strokeWidth = 2f)
                }
            }
            "snow" -> {
                val count = (w / 16).toInt().coerceIn(30, 110)
                val drift = kotlin.math.sin(progress * 6.283f)
                for (i in 0 until count) {
                    val seedX = ((i * 131) % 1000) / 1000f
                    val seedY = ((i * 71) % 1000) / 1000f
                    val x = (seedX * w + drift * 10f * (i % 3 + 1)).coerceIn(0f, w)
                    val y = ((seedY + progress) % 1f) * h
                    drawCircle(Color.White.copy(alpha = 0.75f), radius = 2f + (i % 3), center = Offset(x, y))
                }
            }
        }
    }
}

@Composable
private fun UpdateAvailableDialog(update: AppUpdate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val dialogScope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update available: v${update.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (update.notes.isNotBlank()) Text(update.notes.take(900), style = MaterialTheme.typography.bodySmall)
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Downloading…", style = MaterialTheme.typography.bodySmall)
                }
                downloadError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true
                downloadError = null
                dialogScope.launch {
                    try {
                        val file = UpdateChecker.download(context, update)
                        val opened = UpdateChecker.openInstaller(context, file)
                        if (!opened) Toast.makeText(context, "Allow installs from this app, then tap Download & install again.", Toast.LENGTH_LONG).show()
                        onDismiss()
                    } catch (e: Exception) {
                        downloadError = "Download failed: ${e.message}"
                        busy = false
                    }
                }
            }) { Text(if (busy) "Downloading…" else "Download & install") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } }
    )
}

private fun rainSoonText(hourly: List<HourEntry>): String {
    val next = hourly.take(12)
    val firstWet = next.indexOfFirst { (it.precipProbability ?: 0.0) >= 0.3 }
    return when {
        firstWet == 0 -> "Rain likely in the next hour"
        firstWet > 0 -> "Dry for about ${firstWet}h, then rain around ${epochTime(next[firstWet].epoch, "h a")}"
        else -> "Dry for the next 12 hours"
    }
}

private fun aqiColor(value: Double): Color = when {
    value <= 50 -> Color(0xFF2EAB66)
    value <= 100 -> Color(0xFFE8B93C)
    value <= 150 -> Color(0xFFF08C2E)
    value <= 200 -> Color(0xFFE05B4B)
    value <= 300 -> Color(0xFF8E5EA2)
    else -> Color(0xFF7E0023)
}

private fun aqiCategory(value: Int): String = when {
    value <= 50 -> "Good"
    value <= 100 -> "Moderate"
    value <= 150 -> "Unhealthy for sensitive groups"
    value <= 200 -> "Unhealthy"
    value <= 300 -> "Very unhealthy"
    else -> "Hazardous"
}

private fun aqiAdvice(value: Int): String = when {
    value <= 50 -> "Air quality is satisfactory — a great time to be outdoors."
    value <= 100 -> "Sensitive people should consider reducing prolonged outdoor exertion."
    value <= 150 -> "Sensitive groups may experience health effects; the general public is less likely to be affected."
    value <= 200 -> "Everyone may begin to experience health effects; sensitive groups should avoid prolonged outdoor exertion."
    value <= 300 -> "Health alert: everyone should avoid outdoor exertion where possible."
    else -> "Health warning of emergency conditions: avoid all outdoor exertion."
}

@Composable
private fun AqiCard(aqi: AirQuality) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Air quality",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                val value = aqi.aqi
                if (value != null) {
                    Surface(color = aqiColor(value.toDouble()), shape = RoundedCornerShape(50)) {
                        Text(
                            "$value",
                            Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            val value = aqi.aqi
            if (value == null) {
                Text(
                    "No AQI data for this location right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    aqiCategory(value) + (aqi.pm25?.let { " · PM2.5 ${it.roundToInt()} µg/m³" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(aqiAdvice(value), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(
                    Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth((value / 300f).coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(50))
                            .background(aqiColor(value.toDouble()))
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Good", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Hazardous", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (aqi.hourly.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().height(36.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        aqi.hourly.forEach { (_, hourAqi) ->
                            Box(
                                Modifier.weight(1f)
                                    .height(maxOf(3.0, hourAqi / 300.0 * 36).toInt().dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(aqiColor(hourAqi))
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(epochTime(aqi.hourly.first().first, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(epochTime(aqi.hourly.last().first, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** WeatherMaster/Breezy-style plain-language wrap-up of today at the top of the list. */
@Composable
private fun DaySummaryCard(data: WeatherData, aqi: AirQuality?, tempUnit: String) {
    val day = data.daily.firstOrNull() ?: return
    val parts = mutableListOf<String>()
    val high = day.tempHigh?.let { "${kotlin.math.round(it).toInt()}°" }
    val low = day.tempLow?.let { "${kotlin.math.round(it).toInt()}°" }
    if (high != null || low != null) parts += "High ${high ?: "—"} · Low ${low ?: "—"}"
    val rainHour = data.hourly.drop(1).take(12).firstOrNull { entry ->
        val p = entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
        p >= 0.5
    }
    rainHour?.let { entry ->
        val pct = ((entry.precipProbability ?: 0.0).let { if (it <= 1.0) it * 100 else it }).roundToInt()
        parts += "Rain likely around ${epochTime(entry.epoch, "h a")} ($pct%)"
    }
    if (data.alerts.isNotEmpty()) {
        parts += "${data.alerts.size} weather alert${if (data.alerts.size == 1) "" else "s"} active"
    }
    aqi?.pollenTodayMax?.maxByOrNull { it.value }?.let { (name, value) ->
        parts += "$name pollen ${pollenLevel(value).lowercase(Locale.getDefault())}"
    }
    val isUs = tempUnit == "°F"
    day.tempLow?.let { lowValue ->
        if (lowValue <= if (isUs) 32.0 else 0.0) parts += "Frost likely tonight"
    }
    if (parts.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("📋 Today's summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(parts.joinToString(". ") + ".", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun pollenLevel(value: Double): String = when {
    value < 1 -> "None"
    value < 10 -> "Low"
    value < 35 -> "Moderate"
    value < 90 -> "High"
    else -> "Very high"
}

private fun pollenAdvice(value: Double): String = when {
    value < 1 -> "No pollen detected today."
    value < 10 -> "Low pollen — minimal symptoms expected."
    value < 35 -> "Moderate pollen — sensitive people may notice symptoms."
    value < 90 -> "High pollen — allergy sufferers: keep windows closed and shower after being outdoors."
    else -> "Very high pollen — allergy sufferers should limit outdoor exposure today."
}

@Composable
private fun PollenCard(aqi: AirQuality) {
    val pollen = aqi.pollenTodayMax
    if (pollen.isEmpty()) return
    val sorted = pollen.entries.sortedByDescending { it.value }
    val top = sorted.first()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Pollen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "🌼 ${top.key} pollen: ${pollenLevel(top.value)} (${top.value.roundToInt()} grains/m³ today)",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(pollenAdvice(top.value), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            sorted.take(3).forEach { (name, value) ->
                Text(
                    "$name ${value.roundToInt()} · ${pollenLevel(value)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun epochRangeLabel(start: Long, end: Long): String =
    "${epochTime(start, "h:mm a")}–${epochTime(end, "h:mm a")}"

@Composable
private fun SunArcCard(day: DayEntry?, latitude: Double, longitude: Double, hourly: List<HourEntry>) {
    if (day == null || day.sunriseEpoch <= 0 || day.sunsetEpoch <= day.sunriseEpoch) return
    val nowSec = System.currentTimeMillis() / 1000
    val fraction = ((nowSec - day.sunriseEpoch).toFloat() / (day.sunsetEpoch - day.sunriseEpoch)).coerceIn(0f, 1f)
    val daylightMins = ((day.sunsetEpoch - day.sunriseEpoch) / 60).toInt()
    val dayDate = Instant.ofEpochSecond(day.epoch).atZone(ZoneId.systemDefault()).toLocalDate()
    val twilight = remember(day.epoch, latitude, longitude) { civilTwilight(dayDate, latitude, longitude) }
    val daylightEntries = hourly.filter { it.epoch in day.sunriseEpoch..day.sunsetEpoch && it.cloudCover != null }
    val sunshineHours = daylightEntries.count { (it.cloudCover ?: 1.0) <= 0.5 }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Sun path", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val r = minOf(size.width / 2f, size.height * 0.95f)
                val center = Offset(size.width / 2f, size.height * 0.92f)
                drawArc(
                    color = Color(0xFFFFC94D).copy(alpha = 0.5f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(center.x - r, center.y - r),
                    size = Size(r * 2, r * 2),
                    style = Stroke(width = 3f)
                )
                drawLine(Color(0xFF808080), Offset(0f, center.y), Offset(size.width, center.y), strokeWidth = 2f)
                val angleRad = Math.PI * (1 - fraction)
                val sx = center.x + (r * kotlin.math.cos(angleRad)).toFloat()
                val sy = center.y - (r * kotlin.math.sin(angleRad)).toFloat()
                drawCircle(Color(0xFFFFC94D).copy(alpha = 0.35f), radius = 16f, center = Offset(sx, sy))
                drawCircle(Color(0xFFFFC94D), radius = 9f, center = Offset(sx, sy))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("🌅 ${epochTime(day.sunriseEpoch, "h:mm a")}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "${daylightMins / 60}h ${daylightMins % 60}m daylight",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("${epochTime(day.sunsetEpoch, "h:mm a")} 🌇", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "🌄 Golden hour: ${epochRangeLabel(day.sunriseEpoch, day.sunriseEpoch + 3600)} · ${epochRangeLabel(day.sunsetEpoch - 3600, day.sunsetEpoch)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "🌆 Blue hour: ${epochRangeLabel(twilight.first ?: day.sunriseEpoch - 1800, day.sunriseEpoch)} · ${epochRangeLabel(day.sunsetEpoch, twilight.second ?: day.sunsetEpoch + 1800)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (daylightEntries.isNotEmpty()) {
                Text(
                    "☀️ Estimated sunshine ~${sunshineHours}h today",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MinutelyRainCard(minutely: List<MinuteEntry>, units: String) {
    val points = minutely.take(61)
    if (points.size < 10) return
    val threshold = if (units == "us") 0.005 else 0.05
    fun isRain(entry: MinuteEntry): Boolean {
        val intensity = entry.precipIntensity ?: 0.0
        val prob = entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
        return intensity >= threshold || (intensity > 0.0 && prob >= 0.5)
    }
    val firstRain = points.indexOfFirst { isRain(it) }
    val lastRain = points.indices.lastOrNull { isRain(points[it]) }
    val summary = when {
        firstRain < 0 -> "No rain expected in the next hour."
        firstRain == 0 -> "Rain now" + (lastRain?.let { idx ->
            if (idx < points.lastIndex) ", easing around ${epochTime(points[idx].epoch, "h:mm a")}" else ""
        } ?: "")
        else -> "Rain starting in ~$firstRain min (around ${epochTime(points[firstRain].epoch, "h:mm a")})" + (lastRain?.let { idx ->
            if (idx < points.lastIndex) ", easing by ${epochTime(points[idx].epoch, "h:mm a")}" else ""
        } ?: "")
    }
    val maxIntensity = points.maxOfOrNull { it.precipIntensity ?: 0.0 } ?: 0.0
    val primary = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Next hour rain", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(summary, style = MaterialTheme.typography.bodyMedium)
            Canvas(Modifier.fillMaxWidth().height(64.dp)) {
                if (points.isNotEmpty()) {
                    val barWidth = size.width / points.size
                    points.forEachIndexed { idx, entry ->
                        val v = entry.precipIntensity ?: 0.0
                        val h = if (maxIntensity > 0) (v / maxIntensity * size.height).toFloat().coerceAtLeast(if (v > 0) 3f else 0f) else 0f
                        if (h > 0f) {
                            drawRect(
                                color = primary,
                                topLeft = Offset(idx * barWidth, size.height - h),
                                size = Size(barWidth * 0.7f, h)
                            )
                        }
                    }
                }
                drawLine(primary, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 2f)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Now", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("+30 min", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("+1 hour", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TempHistoryCard(context: Context) {
    val cutoff = System.currentTimeMillis() / 1000 - 7 * 24 * 3600
    val history = remember(context) {
        WeatherApi.loadTempHistory(context).filter { it.first >= cutoff }
    }
    if (history.size < 12) return
    val minTemp = history.minOf { it.second }
    val maxTemp = history.maxOf { it.second }
    val primary = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Temperature history · 7 days", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                val range = (maxTemp - minTemp).coerceAtLeast(1.0)
                val stepX = if (history.size > 1) size.width / (history.size - 1) else size.width
                val path = Path()
                history.forEachIndexed { idx, (_, temp) ->
                    val x = idx * stepX
                    val y = size.height - ((temp - minTemp) / range * size.height).toFloat()
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = primary, style = Stroke(width = 3f))
                drawLine(primary.copy(alpha = 0.4f), Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 1f)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Low ${minTemp.roundToInt()}°", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("High ${maxTemp.roundToInt()}°", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Breezy-style synchronized hourly table: one scrolling row of columns,
 *  each hour showing temp/feels/precip/wind/gust/humidity/UV/dewpoint. */
@Composable
private fun HourlyTableCard(
    hourly: List<HourEntry>,
    units: String,
    provider: String,
    windOverride: String,
    pressureOverride: String,
    precipOverride: String,
    iconStyle: String
) {
    if (hourly.size < 3) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Hourly table · next 24h", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(hourly.take(24)) { hour ->
                    Card(Modifier.width(88.dp)) {
                        Column(
                            Modifier.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(epochTime(hour.epoch, "h a"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                            WeatherGlyph(icon = hour.icon, style = iconStyle, size = 22.dp)
                            Text("${hour.temperature?.roundToInt() ?: "—"}°", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            Text("Feels ${hour.apparentTemperature?.roundToInt() ?: "—"}°", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            val pct = hour.precipProbability?.let { if (it <= 1.0) (it * 100).roundToInt() else it.roundToInt() }
                            Text("💧${pct ?: "—"}%", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            Text("💨${windText(hour.windSpeed?.toString(), units, windOverride, provider)}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            Text("Gust ${windText(hour.windGust?.toString(), units, windOverride, provider)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            Text("Humidity ${percentText(hour.humidity?.toString())}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            Text("UV ${hour.uvIndex?.roundToInt() ?: "—"}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            Text("Dew ${hour.dewPoint?.roundToInt() ?: "—"}°", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TemperatureChartCard(
    hourly: List<HourEntry>,
    units: String,
    provider: String,
    windOverride: String,
    pressureOverride: String,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit
) {
    var metric by remember { mutableStateOf("temp") }
    fun metricValue(entry: HourEntry): Double? = when (metric) {
        "feels" -> entry.apparentTemperature ?: entry.temperature
        "wind" -> entry.windSpeed?.let { convertWind(it, units, windOverride, provider).first }
        "pressure" -> entry.pressure?.let { convertPressure(it, units, pressureOverride, provider).first }
        else -> entry.temperature
    }
    val points = hourly.take(24).mapNotNull { entry -> metricValue(entry)?.let { entry.epoch to it } }
    if (points.size < 2) return
    val lineColor = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val metricLabel = when (metric) {
                "feels" -> "Feels like"
                "wind" -> "Wind"
                "pressure" -> "Pressure"
                else -> "Temperature"
            }
            Text("$metricLabel — next 24 hours", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("temp" to "Temp", "feels" to "Feels like", "wind" to "Wind", "pressure" to "Pressure").forEach { (value, label) ->
                    FilterChip(selected = metric == value, onClick = { metric = value; onSelectedIndexChange(-1) }, label = { Text(label) })
                }
            }
            Canvas(
                Modifier.fillMaxWidth().height(110.dp).pointerInput(points.size) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            onSelectedIndexChange((offset.x / size.width * (points.size - 1)).roundToInt().coerceIn(0, points.size - 1))
                        },
                        onDrag = { change, _ ->
                            onSelectedIndexChange((change.position.x / size.width * (points.size - 1)).roundToInt().coerceIn(0, points.size - 1))
                            change.consume()
                        }
                    )
                }
            ) {
                val minT = points.minOf { it.second }
                val maxT = points.maxOf { it.second }
                val range = maxOf(maxT - minT, 1.0)
                val barSlot = size.width / 24f
                hourly.take(24).forEachIndexed { index, entry ->
                    val p = (entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0).coerceIn(0.0, 1.0)
                    if (p > 0) {
                        val barHeight = (p * size.height * 0.35f).toFloat()
                        drawRect(
                            Color(0xFF7FB2E5).copy(alpha = 0.45f),
                            topLeft = Offset(index * barSlot, size.height - barHeight),
                            size = androidx.compose.ui.geometry.Size(barSlot * 0.7f, barHeight)
                        )
                    }
                }
                val scaled = points.mapIndexed { index, (_, temp) ->
                    Offset(
                        if (points.size == 1) 0f else index * size.width / (points.size - 1),
                        (1.0 - (temp - minT) / range).toFloat() * size.height * 0.62f + size.height * 0.08f
                    )
                }
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(scaled.first().x, scaled.first().y)
                    scaled.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(path, lineColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
                scaled.filterIndexed { index, _ -> index % 3 == 0 }.forEach { point ->
                    drawCircle(lineColor, radius = 4f, center = point)
                }
                if (selectedIndex in scaled.indices) {
                    val p = scaled[selectedIndex]
                    drawLine(lineColor.copy(alpha = 0.5f), Offset(p.x, 0f), Offset(p.x, size.height), strokeWidth = 2f)
                    drawCircle(lineColor, radius = 6f, center = p)
                    drawCircle(Color.White, radius = 3f, center = p)
                }
            }
            Text(
                if (selectedIndex in points.indices) {
                    val (epoch, value) = points[selectedIndex]
                    val precip = hourly.firstOrNull { it.epoch == epoch }?.precipProbability
                        ?.let { if (it <= 1.0) (it * 100).roundToInt() else it.roundToInt() }
                    val valueText = when (metric) {
                        "wind" -> "${value.roundToInt()} ${windLabelFor(units, windOverride, provider)}"
                        "pressure" -> "${value.roundToInt()} ${pressureLabelFor(pressureOverride)}"
                        else -> "${value.roundToInt()}°"
                    }
                    "${epochTime(epoch, "h a")} · $valueText" + (precip?.let { " · 💧$it%" } ?: "")
                } else {
                    "Drag to scrub · bars: precipitation chance · ${rainSoonText(hourly)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WeatherGlyph(icon: String, style: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    when (style) {
        "none" -> Spacer(modifier.size(size))
        "symbols" -> Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Text(symbolFor(icon), fontSize = (size.value * 0.8f).sp, color = MaterialTheme.colorScheme.onSurface)
        }
        "drawn" -> Canvas(modifier.size(size)) { drawWeatherGlyph(icon) }
        else -> Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Text(conditionDisplay(icon).first, fontSize = (size.value * 0.85f).sp)
        }
    }
}

private fun symbolFor(icon: String): String = when (icon) {
    "clear-day" -> "☀"
    "clear-night" -> "☾"
    "partly-cloudy-day", "partly-cloudy-night" -> "⛅"
    "cloudy", "overcast" -> "☁"
    "rain", "drizzle" -> "☂"
    "snow", "sleet" -> "❄"
    "fog" -> "≋"
    "wind" -> "≋"
    "hail" -> "❄"
    "thunderstorm" -> "⚡"
    else -> "◎"
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWeatherGlyph(icon: String) {
    val s = size.minDimension
    val sunColor = Color(0xFFFFC94D)
    val cloudColor = Color.White
    val rainColor = Color(0xFF7FB2E5)

    fun drawSun(cx: Float, cy: Float, r: Float) {
        drawCircle(sunColor, radius = r, center = Offset(cx, cy))
        for (i in 0 until 8) {
            val a = i * Math.PI / 4
            val x1 = cx + (r * 1.3f) * kotlin.math.cos(a).toFloat()
            val y1 = cy + (r * 1.3f) * kotlin.math.sin(a).toFloat()
            val x2 = cx + (r * 1.65f) * kotlin.math.cos(a).toFloat()
            val y2 = cy + (r * 1.65f) * kotlin.math.sin(a).toFloat()
            drawLine(sunColor, Offset(x1, y1), Offset(x2, y2), strokeWidth = s * 0.045f, cap = StrokeCap.Round)
        }
    }

    fun drawCloud(cx: Float, cy: Float, scale: Float) {
        drawCircle(cloudColor, radius = s * 0.16f * scale, center = Offset(cx - s * 0.14f * scale, cy))
        drawCircle(cloudColor, radius = s * 0.21f * scale, center = Offset(cx, cy - s * 0.05f * scale))
        drawCircle(cloudColor, radius = s * 0.13f * scale, center = Offset(cx + s * 0.15f * scale, cy))
        drawRoundRect(
            cloudColor,
            topLeft = Offset(cx - s * 0.26f * scale, cy - s * 0.02f * scale),
            size = Size(s * 0.52f * scale, s * 0.16f * scale),
            cornerRadius = CornerRadius(s * 0.08f * scale)
        )
    }

    fun drawMoon(cx: Float, cy: Float, r: Float) {
        val moon = Path().apply {
            arcTo(Rect(Offset(cx - r, cy - r), Size(r * 2, r * 2)), -90f, -180f, false)
            arcTo(Rect(Offset(cx - r * 0.35f, cy - r), Size(r * 2, r * 2)), 90f, -180f, false)
            close()
        }
        drawPath(moon, Color(0xFFFFE9A8))
    }

    fun drawRainLines(cy: Float) {
        for (i in -1..1) {
            val x = s * 0.5f + i * s * 0.16f
            drawLine(rainColor, Offset(x, cy), Offset(x - s * 0.04f, cy + s * 0.16f), strokeWidth = s * 0.035f, cap = StrokeCap.Round)
        }
    }

    fun drawSnowDots(cy: Float) {
        for (i in -1..1) {
            drawCircle(Color.White, radius = s * 0.035f, center = Offset(s * 0.5f + i * s * 0.16f, cy))
            drawCircle(Color.White, radius = s * 0.028f, center = Offset(s * 0.5f + i * s * 0.16f + s * 0.05f, cy + s * 0.12f))
        }
    }

    when (icon) {
        "clear-day" -> drawSun(s * 0.5f, s * 0.5f, s * 0.22f)
        "clear-night" -> drawMoon(s * 0.5f, s * 0.5f, s * 0.24f)
        "partly-cloudy-day" -> {
            drawSun(s * 0.38f, s * 0.38f, s * 0.16f)
            drawCloud(s * 0.58f, s * 0.62f, 0.8f)
        }
        "partly-cloudy-night" -> {
            drawMoon(s * 0.38f, s * 0.38f, s * 0.17f)
            drawCloud(s * 0.58f, s * 0.62f, 0.8f)
        }
        "rain", "drizzle" -> {
            drawCloud(s * 0.5f, s * 0.42f, 1f)
            drawRainLines(s * 0.62f)
        }
        "snow", "sleet" -> {
            drawCloud(s * 0.5f, s * 0.42f, 1f)
            drawSnowDots(s * 0.68f)
        }
        "thunderstorm" -> {
            drawCloud(s * 0.5f, s * 0.4f, 1f)
            val bolt = Path().apply {
                moveTo(s * 0.55f, s * 0.55f)
                lineTo(s * 0.44f, s * 0.74f)
                lineTo(s * 0.52f, s * 0.74f)
                lineTo(s * 0.4f, s * 0.92f)
                lineTo(s * 0.62f, s * 0.68f)
                lineTo(s * 0.53f, s * 0.68f)
                close()
            }
            drawPath(bolt, Color(0xFFFFC94D))
        }
        "hail" -> {
            drawCloud(s * 0.5f, s * 0.42f, 1f)
            drawSnowDots(s * 0.68f)
        }
        "fog" -> {
            drawCloud(s * 0.5f, s * 0.38f, 0.9f)
            for (i in 0..2) {
                val y = s * (0.62f + i * 0.11f)
                drawLine(Color.White.copy(alpha = 0.8f), Offset(s * 0.28f, y), Offset(s * 0.72f, y), strokeWidth = s * 0.04f, cap = StrokeCap.Round)
            }
        }
        "wind" -> {
            for (i in 0..2) {
                val y = s * (0.35f + i * 0.18f)
                drawLine(Color.White.copy(alpha = 0.85f), Offset(s * 0.2f, y), Offset(s * 0.72f, y), strokeWidth = s * 0.045f, cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.85f), Offset(s * 0.72f, y), Offset(s * 0.62f, y - s * 0.08f), strokeWidth = s * 0.045f, cap = StrokeCap.Round)
            }
        }
        else -> drawCloud(s * 0.5f, s * 0.52f, 1.15f)
    }
}

@Composable
private fun MarineCard(marine: MarineData, units: String) {
    val heightM = marine.heightM ?: return
    val heightText = if (units == "us") "${(heightM * 3.281).roundToInt()} ft" else "${"%.1f".format(heightM)} m"
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("🌊 Lake waves", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(heightText, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "Period ${marine.periodS?.roundToInt() ?: "—"}s",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        compass(marine.directionDeg),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (marine.hourly.isNotEmpty()) {
                val maxH = maxOf(marine.hourly.maxOf { it.second }, 0.1)
                Row(
                    Modifier.fillMaxWidth().height(36.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    marine.hourly.forEach { (_, h) ->
                        Box(
                            Modifier.weight(1f)
                                .height(maxOf(3.0, h / maxH * 36).toInt().dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(epochTime(marine.hourly.first().first, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(epochTime(marine.hourly.last().first, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "Waves: Open-Meteo Marine",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ActivitiesCard(hourly: List<HourEntry>, today: DayEntry?, units: String) {
    if (hourly.size < 3) return
    fun toCelsius(v: Double?): Double? = v?.let { if (units == "us") (it - 32) * 5.0 / 9.0 else it }
    fun toKmh(v: Double?): Double? = v?.let {
        when (units) {
            "us", "uk2" -> it * 1.60934
            "ca" -> it
            else -> it * 3.6
        }
    }
    fun normProb(v: Double?): Double = v?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
    data class Act(val name: String, val emoji: String, val window: Int)
    val acts = listOf(
        Act("Running", "🏃", 3),
        Act("Cycling", "🚴", 3),
        Act("Laundry", "🧺", 6),
        Act("Stargazing", "✨", 3)
    )

    fun score(act: Act, start: Int): Double? {
        val window = hourly.drop(start).take(act.window)
        if (window.size < act.window) return null
        fun avg(sel: (HourEntry) -> Double?): Double? =
            window.mapNotNull(sel).takeIf { it.isNotEmpty() }?.average()
        val temp = avg { toCelsius(it.temperature) } ?: return null
        val rainChance = window.maxOf { normProb(it.precipProbability) } * 100
        val rainMm = window.sumOf { (it.precipIntensity ?: 0.0) * if (units == "us") 25.4 else 1.0 }
        val wind = avg { toKmh(it.windSpeed) } ?: 0.0
        val humidity = (avg { it.humidity } ?: 0.6) * 100
        val uv = avg { it.uvIndex } ?: 0.0
        val cloud = (avg { it.cloudCover } ?: 0.5) * 100
        var score = 10.0
        fun outside(v: Double, lo: Double, hi: Double, per: Double) {
            if (v < lo) score -= (lo - v) * per
            if (v > hi) score -= (v - hi) * per
        }
        val first = window.first()
        val isDay = today != null && today.sunriseEpoch > 0 && first.epoch in today.sunriseEpoch until today.sunsetEpoch
        when (act.name) {
            "Running" -> {
                outside(temp, 6.0, 20.0, 0.4)
                score -= rainChance / 15 + rainMm * 1.5
                if (wind > 25) score -= (wind - 25) / 5
                if (humidity > 80) score -= (humidity - 80) / 8
                if (uv > 6) score -= (uv - 6) * 0.6
            }
            "Cycling" -> {
                outside(temp, 10.0, 25.0, 0.35)
                score -= rainChance / 12 + rainMm * 2
                if (wind > 15) score -= (wind - 15) / 4
            }
            "Laundry" -> {
                score -= rainChance / 8 + rainMm * 3
                if (humidity > 60) score -= (humidity - 60) / 6
                if (wind < 5) score -= 1.5
                if (temp < 10) score -= (10 - temp) * 0.3
                score -= cloud / 40
                if (!isDay) score -= 3
            }
            "Stargazing" -> {
                score -= cloud / 10
                score -= rainChance / 15
                score -= moonIllumination(LocalDate.now()) * 3
                if (isDay) score -= 2
            }
        }
        return score.coerceIn(0.0, 10.0)
    }

    fun ratingColor(s: Double): Color = when {
        s >= 8 -> Color(0xFF2EAB66)
        s >= 6 -> Color(0xFF7ED491)
        s >= 4 -> Color(0xFFFFD166)
        else -> Color(0xFFFF8A6B)
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Activities", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            acts.forEach { act ->
                val current = score(act, 0)
                var bestStart = 0
                var bestScore = -1.0
                for (start in 0..minOf(24 - act.window, hourly.size - act.window)) {
                    val s = score(act, start) ?: continue
                    if (s > bestScore) {
                        bestScore = s
                        bestStart = start
                    }
                }
                if (current != null && bestScore >= 0) {
                    val bestHour = hourly.getOrNull(bestStart)
                    val bestEnd = hourly.getOrNull(bestStart + act.window - 1)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "${act.emoji} ${act.name}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "${current.roundToInt()}/10",
                                color = ratingColor(current),
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (bestHour != null && bestEnd != null) {
                                Text(
                                    "Best ${epochTime(bestHour.epoch, "h a")}–${epochTime(bestEnd.epoch, "h a")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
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

private data class SavedPlace(val name: String, val latitude: Double, val longitude: Double)

private fun loadPlaces(context: Context): List<SavedPlace> {
    val json = context.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE)
        .getString("places_json", null) ?: return emptyList()
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        SavedPlace(item.optString("name"), item.optDouble("latitude"), item.optDouble("longitude"))
    }
}

private fun savePlaces(context: Context, places: List<SavedPlace>) {
    val array = JSONArray()
    places.forEach { place ->
        array.put(JSONObject().apply {
            put("name", place.name)
            put("latitude", place.latitude)
            put("longitude", place.longitude)
        })
    }
    context.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE).edit()
        .putString("places_json", array.toString()).apply()
}

private fun currentPlaceName(context: Context): String =
    context.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE).getString("current_place", "") ?: ""

private fun setCurrentPlace(context: Context, name: String) {
    context.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE).edit()
        .putString("current_place", name).apply()
}

/** City search via the free Open-Meteo geocoding API (same source Overcast credits). */
private suspend fun searchPlaces(query: String): List<SavedPlace> = withContext(Dispatchers.IO) {
    val url = "https://geocoding-api.open-meteo.com/v1/search" +
        "?name=${URLEncoder.encode(query, "UTF-8")}&count=6&language=en&format=json"
    val text = httpGetText(url) ?: return@withContext emptyList()
    val results = runCatching { JSONObject(text).optJSONArray("results") }.getOrNull() ?: return@withContext emptyList()
    (0 until results.length()).mapNotNull { index ->
        val item = results.optJSONObject(index) ?: return@mapNotNull null
        val displayName = listOf(item.optString("name"), item.optString("admin1"), item.optString("country"))
            .filter { it.isNotBlank() }.distinct().joinToString(", ")
        if (displayName.isBlank()) null else SavedPlace(displayName, item.optDouble("latitude"), item.optDouble("longitude"))
    }
}

private fun httpGetText(url: String): String? = try {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/json")
    }
    if (connection.responseCode !in 200..299) null
    else connection.inputStream.bufferedReader().use { it.readText() }
} catch (e: Exception) {
    null
}

private fun moonIllumination(date: LocalDate): Double {
    val synodic = 29.53058867
    val knownNewMoon = LocalDate.of(2000, 1, 6).toEpochDay().toDouble()
    val age = (((date.toEpochDay() - knownNewMoon) % synodic) + synodic) % synodic
    return (1 - kotlin.math.cos(2 * Math.PI * age / synodic)) / 2
}

private fun stormRiskLabel(storm: StormRiskData): String? {
    val cape = storm.cape
    val lightning = storm.lightning ?: 0.0
    if (cape == null && storm.lightning == null) return null
    val base = when {
        cape == null || cape < 300 -> "Low"
        cape < 1000 -> "Moderate"
        cape < 2500 -> "High"
        else -> "Very high"
    }
    val label = if (lightning > 0 && base == "Low") "Moderate" else base
    return if (cape != null) "$label (CAPE ${cape.roundToInt()})" else label
}

private fun windUnitFor(units: String): String = when (units) {
    "us", "uk2" -> "mph"
    "ca" -> "km/h"
    else -> "m/s"
}

/** Per-element display-unit overrides (Settings). Values arriving from the
 *  APIs are in the preset's canonical units: wind mph for us/uk2 else km/h
 *  (si-labelled fetch values are treated as km/h per Pirate/OWM conventions
 *  here — see windText), pressure hPa (kPa for ca), precip mm (in for us). */
private fun windCanonicalUnit(preset: String, provider: String): String = when {
    preset == "us" || preset == "uk2" -> "mph"
    preset == "ca" -> "kmh"
    provider == "pirate" -> "kmh" // Pirate SI windSpeed is km/h
    else -> "ms" // Open-Meteo / OpenWeatherMap SI wind is m/s
}

private fun convertWind(value: Double, preset: String, override: String, provider: String = ""): Pair<Double, String> {
    val baseUnit = windCanonicalUnit(preset, provider)
    val target = override.ifBlank { baseUnit }
    val kmh = when (baseUnit) {
        "mph" -> value * 1.609344
        "ms" -> value * 3.6
        else -> value
    }
    val converted = when (target) {
        "mph" -> kmh / 1.609344
        "ms" -> kmh / 3.6
        else -> kmh
    }
    val label = when (target) {
        "mph" -> "mph"
        "ms" -> "m/s"
        else -> "km/h"
    }
    return converted to label
}

private fun windLabelFor(preset: String, override: String, provider: String = ""): String =
    convertWind(0.0, preset, override, provider).second

private fun windText(raw: String?, preset: String, override: String, provider: String = "", bearingRaw: String? = null): String {
    val v = raw?.toDoubleOrNull() ?: return "—"
    val (converted, label) = convertWind(v, preset, override, provider)
    val compassText = bearingRaw?.toDoubleOrNull()?.let { compass(it) }.orEmpty()
    return "${formatNum(converted.toString())} $label $compassText".trim()
}

private fun convertPressure(value: Double, preset: String, override: String, provider: String = ""): Pair<Double, String> {
    val hpa = if (preset == "ca" && provider == "pirate") value * 10.0 else value
    val converted = when (override) {
        "inhg" -> hpa / 33.8639
        "kpa" -> hpa / 10.0
        else -> hpa
    }
    val label = when (override) {
        "inhg" -> "inHg"
        "kpa" -> "kPa"
        else -> "hPa"
    }
    return converted to label
}

private fun pressureLabelFor(override: String): String =
    convertPressure(0.0, "si", override).second

private fun pressureText(raw: String?, preset: String, override: String, provider: String = ""): String {
    val v = raw?.toDoubleOrNull() ?: return "—"
    val (converted, label) = convertPressure(v, preset, override, provider)
    return "${formatNum(converted.toString())} $label"
}

private fun convertPrecip(value: Double, preset: String, override: String): Pair<Double, String> {
    val baseUnit = if (preset == "us") "in" else "mm"
    val target = override.ifBlank { baseUnit }
    val mm = if (baseUnit == "in") value * 25.4 else value
    val converted = if (target == "in") mm / 25.4 else mm
    return converted to target
}

private fun precipAmountText(value: Double?, preset: String, override: String): String {
    val v = value ?: return "—"
    val (converted, label) = convertPrecip(v, preset, override)
    return "${formatNum(converted.toString(), 2)} $label"
}

private fun precipRateText(value: Double?, preset: String, override: String): String {
    val v = value ?: return "—"
    val (converted, label) = convertPrecip(v, preset, override)
    return "${formatNum(converted.toString(), 2)} $label/h"
}

/** Apparent solar altitude (degrees) at an epoch for lat/lon (low-precision
 *  geocentric sun position, same algorithm family as moonRiseSet below). */
private fun sunAltitudeAt(epoch: Long, latitude: Double, longitude: Double): Double {
    fun norm360(x: Double): Double {
        var v = x % 360.0
        if (v < 0) v += 360.0
        return v
    }
    val jd = epoch / 86400.0 + 2440587.5
    val d = jd - 2451543.5
    val w = 282.9404 + 4.70935E-5 * d
    val e = 0.016709 - 1.151E-9 * d
    val mDeg = norm360(356.0470 + 0.9856002585 * d)
    val mRad = Math.toRadians(mDeg)
    var eRad = mRad + e * kotlin.math.sin(mRad) * (1 + e * kotlin.math.cos(mRad))
    repeat(3) {
        eRad -= (eRad - e * kotlin.math.sin(eRad) - mRad) / (1 - e * kotlin.math.cos(eRad))
    }
    val xv = kotlin.math.cos(eRad) - e
    val yv = kotlin.math.sqrt(1 - e * e) * kotlin.math.sin(eRad)
    val lonDeg = norm360(Math.toDegrees(kotlin.math.atan2(yv, xv)) + w)
    val eps = Math.toRadians(23.4393 - 3.563E-7 * d)
    val lonRad = Math.toRadians(lonDeg)
    val sinDec = kotlin.math.sin(eps) * kotlin.math.sin(lonRad)
    val decRad = kotlin.math.asin(sinDec.coerceIn(-1.0, 1.0))
    val raDeg = norm360(Math.toDegrees(kotlin.math.atan2(
        kotlin.math.sin(lonRad) * kotlin.math.cos(eps),
        kotlin.math.cos(lonRad)
    )))
    val gmst0Hours = ((lonDeg + 180.0) / 15.0) % 24.0
    val utHours = (epoch % 86400) / 3600.0
    var lst = (gmst0Hours + utHours + longitude / 15.0) % 24.0
    if (lst < 0) lst += 24.0
    var hourAngle = lst - raDeg / 15.0
    hourAngle = ((hourAngle + 12.0) % 24.0 + 24.0) % 24.0 - 12.0
    val latObs = Math.toRadians(latitude)
    val sinAlt = kotlin.math.sin(decRad) * kotlin.math.sin(latObs) +
        kotlin.math.cos(decRad) * kotlin.math.cos(latObs) * kotlin.math.cos(Math.toRadians(hourAngle * 15.0))
    return Math.toDegrees(kotlin.math.asin(sinAlt.coerceIn(-1.0, 1.0)))
}

/** Civil twilight for a local date: (dawn, dusk) epochs when the sun's centre
 *  crosses −6° altitude. Either may be null (e.g. high-latitude summer days). */
private fun civilTwilight(date: LocalDate, latitude: Double, longitude: Double): Pair<Long?, Long?> {
    val dayStart = date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    var dawn: Long? = null
    var dusk: Long? = null
    var prevEpoch = dayStart
    var prevAlt = sunAltitudeAt(prevEpoch, latitude, longitude)
    var epoch = dayStart + 300
    while (epoch <= dayStart + 86400) {
        val alt = sunAltitudeAt(epoch, latitude, longitude)
        if (dawn == null && prevAlt < -6.0 && alt >= -6.0) {
            val frac = (-6.0 - prevAlt) / (alt - prevAlt)
            dawn = prevEpoch + ((epoch - prevEpoch) * frac).toLong()
        }
        if (dusk == null && prevAlt >= -6.0 && alt < -6.0) {
            val frac = (prevAlt + 6.0) / (prevAlt - alt)
            dusk = prevEpoch + ((epoch - prevEpoch) * frac).toLong()
        }
        prevEpoch = epoch
        prevAlt = alt
        epoch += 300
    }
    return dawn to dusk
}

/** Approximate moonrise/moonset for a local date (low-precision geocentric
 *  lunar position, altitude crossing zero). Returns (rise, set) epoch seconds. */
private fun moonRiseSet(date: LocalDate, latitude: Double, longitude: Double): Pair<Long?, Long?> {
    val zone = ZoneId.systemDefault()
    val dayStart = date.atStartOfDay(zone).toEpochSecond()
    fun norm360(x: Double): Double {
        var v = x % 360.0
        if (v < 0) v += 360.0
        return v
    }
    fun eccentricAnomaly(meanAnomalyDeg: Double, eccentricity: Double): Double {
        val mRad = Math.toRadians(norm360(meanAnomalyDeg))
        var eRad = mRad + eccentricity * kotlin.math.sin(mRad) * (1 + eccentricity * kotlin.math.cos(mRad))
        repeat(3) {
            eRad -= (eRad - eccentricity * kotlin.math.sin(eRad) - mRad) /
                (1 - eccentricity * kotlin.math.cos(eRad))
        }
        return eRad
    }
    fun altitudeAt(epoch: Long): Double {
        val jd = epoch / 86400.0 + 2440587.5
        val d = jd - 2451543.5
        // Sun true longitude (for sidereal time).
        val sunW = 282.9404 + 4.70935E-5 * d
        val sunE = 0.016709 - 1.151E-9 * d
        val sunM = norm360(356.0470 + 0.9856002585 * d)
        val sunERad = eccentricAnomaly(sunM, sunE)
        val sunXv = kotlin.math.cos(sunERad) - sunE
        val sunYv = kotlin.math.sqrt(1 - sunE * sunE) * kotlin.math.sin(sunERad)
        val sunLon = norm360(Math.toDegrees(kotlin.math.atan2(sunYv, sunXv)) + sunW)
        // Moon geocentric ecliptic coordinates.
        val moonN = norm360(125.1228 - 0.0529538083 * d)
        val moonI = 5.1454
        val moonW = norm360(318.0634 + 0.1643573223 * d)
        val moonERad = eccentricAnomaly(norm360(115.4608 + 13.065350420 * d), 0.0549)
        val xv = 60.2666 * (kotlin.math.cos(moonERad) - 0.0549)
        val yv = 60.2666 * kotlin.math.sqrt(1 - 0.0549 * 0.0549) * kotlin.math.sin(moonERad)
        val v = kotlin.math.atan2(yv, xv)
        val r = kotlin.math.hypot(xv, yv)
        val u = v + Math.toRadians(moonW)
        val cosN = kotlin.math.cos(Math.toRadians(moonN))
        val sinN = kotlin.math.sin(Math.toRadians(moonN))
        val cosI = kotlin.math.cos(Math.toRadians(moonI))
        val sinI = kotlin.math.sin(Math.toRadians(moonI))
        val xh = r * (cosN * kotlin.math.cos(u) - sinN * kotlin.math.sin(u) * cosI)
        val yh = r * (sinN * kotlin.math.cos(u) + cosN * kotlin.math.sin(u) * cosI)
        val zh = r * (kotlin.math.sin(u) * sinI)
        val lonDeg = norm360(Math.toDegrees(kotlin.math.atan2(yh, xh)))
        val latDeg = Math.toDegrees(kotlin.math.atan2(zh, kotlin.math.hypot(xh, yh)))
        // Equatorial coordinates.
        val eps = Math.toRadians(23.4393 - 3.563E-7 * d)
        val lonRad = Math.toRadians(lonDeg)
        val latRad = Math.toRadians(latDeg)
        val sinDec = kotlin.math.sin(latRad) * kotlin.math.cos(eps) +
            kotlin.math.cos(latRad) * kotlin.math.sin(lonRad) * kotlin.math.sin(eps)
        val decRad = kotlin.math.asin(sinDec.coerceIn(-1.0, 1.0))
        val raDeg = norm360(Math.toDegrees(kotlin.math.atan2(
            kotlin.math.sin(lonRad) * kotlin.math.cos(eps) - kotlin.math.tan(latRad) * kotlin.math.sin(eps),
            kotlin.math.cos(lonRad)
        )))
        val gmst0Hours = ((sunLon + 180.0) / 15.0) % 24.0
        val utHours = (epoch % 86400) / 3600.0
        var lst = (gmst0Hours + utHours + longitude / 15.0) % 24.0
        if (lst < 0) lst += 24.0
        var hourAngle = lst - raDeg / 15.0
        hourAngle = ((hourAngle + 12.0) % 24.0 + 24.0) % 24.0 - 12.0
        val latObs = Math.toRadians(latitude)
        val sinAlt = kotlin.math.sin(decRad) * kotlin.math.sin(latObs) +
            kotlin.math.cos(decRad) * kotlin.math.cos(latObs) * kotlin.math.cos(Math.toRadians(hourAngle * 15.0))
        return Math.toDegrees(kotlin.math.asin(sinAlt.coerceIn(-1.0, 1.0)))
    }
    var rise: Long? = null
    var set: Long? = null
    var prevEpoch = dayStart
    var prevAlt = altitudeAt(prevEpoch)
    var epoch = dayStart + 300
    while (epoch <= dayStart + 86400) {
        val alt = altitudeAt(epoch)
        if (rise == null && prevAlt < 0 && alt >= 0) {
            val frac = -prevAlt / (alt - prevAlt)
            rise = prevEpoch + ((epoch - prevEpoch) * frac).toLong()
        }
        if (set == null && prevAlt >= 0 && alt < 0) {
            val frac = prevAlt / (prevAlt - alt)
            set = prevEpoch + ((epoch - prevEpoch) * frac).toLong()
        }
        prevEpoch = epoch
        prevAlt = alt
        epoch += 300
    }
    return rise to set
}

private fun moonPhaseText(date: LocalDate): String {
    val synodic = 29.53058867
    val knownNewMoon = LocalDate.of(2000, 1, 6).toEpochDay().toDouble()
    val age = (((date.toEpochDay() - knownNewMoon) % synodic) + synodic) % synodic
    val illumination = (1 - kotlin.math.cos(2 * Math.PI * age / synodic)) / 2
    val emoji = when {
        age < 1.84 -> "🌑"
        age < 5.53 -> "🌒"
        age < 9.22 -> "🌓"
        age < 12.91 -> "🌔"
        age < 16.61 -> "🌕"
        age < 20.30 -> "🌖"
        age < 23.99 -> "🌗"
        age < 27.68 -> "🌘"
        else -> "🌑"
    }
    return "$emoji ${(illumination * 100).roundToInt()}% lit"
}

private fun formatNum(raw: String?, decimals: Int = 0): String {
    val value = raw?.toDoubleOrNull() ?: return "—"
    return "%.${decimals}f".format(Locale.ROOT, value)
}

private fun percentText(raw: String?): String {
    val value = raw?.toDoubleOrNull() ?: return "—"
    val pct = if (value <= 1.0) value * 100 else value
    return "${pct.roundToInt()}%"
}

private fun compass(degrees: Double?): String {
    if (degrees == null) return ""
    val names = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
    val index = ((degrees / 22.5).roundToInt() % 16 + 16) % 16
    return names[index]
}

private fun epochTime(epochSeconds: Long, pattern: String): String =
    Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(pattern, Locale.ROOT))

private fun formatClock(millis: Long?): String {
    if (millis == null || millis <= 0) return "never"
    return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.ROOT))
}

private fun ageText(millis: Long): String {
    val seconds = ((System.currentTimeMillis() - millis) / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60} min ago"
        seconds < 86400 -> "${seconds / 3600}h ago"
        else -> "${seconds / 86400}d ago"
    }
}

/** Per-widget configuration: pick the main location or any saved place for this widget instance. */
class ConfigureWidgetActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val places = loadPlaces(this)
        val securePrefs = androidx.security.crypto.EncryptedSharedPreferences.create(
            "walker_weather_secure",
            androidx.security.crypto.MasterKeys.getOrCreate(androidx.security.crypto.MasterKeys.AES256_GCM_SPEC),
            this,
            androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        val mainLat = securePrefs.getString("latitude", "")?.toDoubleOrNull()
        val mainLon = securePrefs.getString("longitude", "")?.toDoubleOrNull()
        val mainName = currentPlaceName(this).ifBlank { "Main location" }
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Column(
                    Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Choose widget location", style = MaterialTheme.typography.headlineSmall)
                    Text("This widget instance will show weather for:", style = MaterialTheme.typography.bodyMedium)
                    if (mainLat != null && mainLon != null) {
                        Button(
                            onClick = { choose(mainName, mainLat, mainLon) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("📍 $mainName (main)") }
                    }
                    places.forEach { place ->
                        OutlinedButton(
                            onClick = { choose(place.name, place.latitude, place.longitude) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("📍 ${place.name}") }
                    }
                    if (places.isEmpty()) {
                        Text(
                            "No saved places yet — add some in Walker Weather Settings (city search), then re-add the widget.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { finish() }) { Text("Cancel") }
                }
            }
        }
    }

    private fun choose(name: String, latitude: Double, longitude: Double) {
        lifecycleScope.launch {
            runCatching {
                val manager = GlanceAppWidgetManager(this@ConfigureWidgetActivity)
                val glanceId = manager.getGlanceIdBy(appWidgetId)
                updateAppWidgetState(this@ConfigureWidgetActivity, glanceId) { prefs ->
                    prefs[WidgetPlaceNameKey] = name
                    prefs[WidgetPlaceLatitudeKey] = latitude.toString()
                    prefs[WidgetPlaceLongitudeKey] = longitude.toString()
                }
                val providerClass = AppWidgetManager.getInstance(this@ConfigureWidgetActivity)
                    .getAppWidgetInfo(appWidgetId)?.provider?.className
                val widget: androidx.glance.appwidget.GlanceAppWidget = runCatching {
                    Class.forName(providerClass ?: "").getDeclaredConstructor().newInstance()
                        as androidx.glance.appwidget.GlanceAppWidget
                }.getOrDefault(com.walker.walkerweather.widget.WalkerWeatherWidget())
                widget.update(this@ConfigureWidgetActivity, glanceId)
            }
            setResult(
                RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            )
            finish()
        }
    }
}
