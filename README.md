# Walker Weather

Developed by John Walker.

> **Classic edition:** active development has moved to **[Walker Climate](https://github.com/johnwalk61/walker-climate)** — the flat, Overcast-inspired mainline app, where new features land first. Walker Weather remains available here with its card layout and will still receive fixes.

Android app (Kotlin/Jetpack Compose, Android 12+) showing current-location weather directly from the **Pirate Weather API** — no Home Assistant required. Inspired by [Overcast](https://github.com/sameerasw/Overcast), including its animated weather effects (rain streaks, drifting snow, sun glow, stars) behind the current-conditions card.

## Setup

1. Get a free API key at [pirateweather.net](https://pirateweather.net).
2. Open the gear (⚙) in the app and enter:
   - your **Pirate Weather API key** (stored only on-device, encrypted),
   - **latitude/longitude** — or tap *📍 Use my location* (device location permission; falls back to manual entry), or search by city name (Open-Meteo geocoding) and save places for one-tap switching from the home screen,
   - **units** (si / us / ca / uk2),
   - **auto-refresh interval** (off / 15 / 30 / 60 minutes, background worker),
   - optionally **alert notifications** (+ speak-aloud and Respect-Do-Not-Disturb voice toggles).
3. Tap **⟳ Update** (or pull to refresh).

## Features

- **Current conditions card** with animated backdrop by condition (rain/drizzle/thunderstorm streaks, snow/sleet drift, clear-day sun glow, clear-night stars), temperature, feels-like, and detail rows (humidity, wind + compass direction, gusts, dew point, pressure, UV, visibility, cloud cover, precip chance, sunrise/sunset).
- **Alerts** — active Pirate Weather alerts behind a compact banner that opens a popup dialog (title, severity, valid window, description, areas); tapping an alert notification opens the popup directly. Optional background notifications when the alert set changes (with a minimum-severity filter), optionally spoken aloud (system text-to-speech), suppressible while Do Not Disturb is on. A plain-language **Today's summary** card sits under current conditions.
- **Side-scrolling hourly strip** (next 48 hours: time, icon, temperature, precip chance) and **daily strip** (next 10 days: weekday/date, icon, high/low, precip chance, wind).
- **Overcast-inspired presentation:** tall condensed Google Sans Flex for the big temperature, dynamic Material You colors, and a full-screen ambient gradient + animated effects (rain/snow/sun/stars) behind the content, keyed to the current condition. Optional **Flat layout** (Settings) makes all cards transparent so content sits directly on the gradient, Overcast-style (dialogs/settings keep normal containers). Scrolling shrinks the hero temperature (Overcast-style), progressively blurs the backdrop, and pins a compact one-line summary (temp · condition · H/L) at the top once the hero scrolls away. A 24-hour temperature chart with precipitation bars and a moon-phase row are included too.
- **Radar:** animated RainViewer precipitation radar (last 6 past frames + nowcast at zoom 7, play/pause with frame dots and timestamps, location dot) — the same source Overcast uses. A Rain/Satellite toggle switches to the satellite layer (RainViewer infrared when the feed provides it, EOX Sentinel-2 cloudless fallback).
- **Home-screen widget:** tall condensed temperature (scaled to the widget height) with condition, today's high/low, and next precip chance, following the system theme and refreshed whenever new data arrives. Background is optional — Theme / Sky gradient / Dark / Light / Translucent / Transparent in Settings. Tall widgets can also show the next 3 hours or next 2 days (icon + temperature + precip chance, or icon + high/low) below the data when enabled in Settings, and tapping the strip deep-links into that section of the app; the hourly strip is headed by a 12-hour temperature sparkline. Each widget instance can be assigned its own saved place in the widget configuration screen (with a place label on the widget). A compact **lock-screen widget** (temp, condition, H/L, precip, optional place) is available on devices with lock-screen widget support, with the same per-instance place configuration.
- **Extras:** tap an hour/day card for full details; drag the temperature chart to preview that hour in the hero; activity scores (running/cycling/laundry/stargazing) with best windows; marine wave heights for nearby water; a storm-risk row (CAPE/lightning); an Open-Meteo provider option (no key needed — used automatically whenever no Pirate key is saved), and OpenWeatherMap OneCall as a third source (its own key in Settings). Weather icons are choosable in Settings (Emoji / Drawn canvas glyphs / Symbols / None, with live samples), applying to the hero and forecast strips.
- **Air quality & pollen cards** (US AQI + PM2.5 with color scale and next-12-hours bars, plus today's dominant pollen type/level, from the free Open-Meteo air-quality API), a **sun-path dial** card with golden/blue hours, a "warmer/cooler than yesterday at this hour" hero chip from on-device temperature history, a **drag-to-scrub chart with Temp / Feels-like / Wind / Pressure metrics** and precipitation bars, a synchronized **hourly table** (24-hour columns of temp/feels/precip/wind/gust/humidity/UV/dewpoint), **per-element unit overrides** (wind, pressure and precipitation units independent of the °C/°F preset), a rain-soon summary line and a prominent rain-starting card (first upcoming hour at ≥50% precip chance, like Walker Info), day/night halves and civil-twilight blue hours in the daily detail, UV-peak time and estimated sunshine hours, a **morning day-preview notification** (Settings toggle, choosable 6–9 AM), a **next-hour rain graph** from minutely data (synthesized from hourly on Open-Meteo), a **7-day temperature history graph**, **moonrise/moonset** times, and an **alternate-source temperature** comparison row (Pirate vs Open-Meteo), a **Follow my location** mode (coordinates refresh from the device on each update), and a **Share** button for a text weather summary.
- **Auto-refresh on a schedule** via WorkManager; the worker also refreshes the on-device cache so the app opens with recent data, alerts you to changes, and can notify when rain is likely starting within 3 hours or ending soon (Settings toggle, on by default), when a weather alert window opens within the hour or clears, and for frost/heat threshold days; the morning preview time is choosable (6–9 AM). An optional ongoing current-weather notification (temp, condition, H/L, next rain) can be pinned in the shade. Manual ⟳ Update / pull-to-refresh any time; also refreshes on resume if no data yet. The widget repaints on a 30-minute backstop and immediately when its background/theme settings change, with foreground colors matched to the chosen widget background (dark text/icons on Light).
- **Offline-friendly:** last successful response is cached locally; failures keep showing the last good data with an error banner. Dark/light theme follows your system by default (toggle in Settings).

## Inspiration & credits

Walker Weather openly borrows ideas from three excellent weather apps:

- **[Overcast](https://overcast.fm/)** (by Marco Arment) — the tall condensed temperature, shrink-on-scroll hero with a sticky collapsed summary line, backdrop blur while scrolling, and the precipitation-chart / rain-notification approach.
- **[Breezy Weather](https://github.com/breezy-weather/breezy-weather)** (open source) — minutely precipitation nowcasting and rain start/stop alerts, the synchronized hourly table, per-element unit overrides, day/night forecast halves, pollen & air-quality health advice, the persistent current-weather notification, and the multi-source architecture.
- **[WeatherMaster](https://github.com/PranshulGG/WeatherMaster)** (open source) — the multi-source provider model (Pirate Weather / Open-Meteo / OpenWeatherMap), chart metric switching, the plain-language day summary, and side-by-side alternate-source comparison.

All three made weather apps better; Walker Weather is an independent implementation that stands on their shoulders. Weather data comes from the providers above plus RainViewer radar and Open-Meteo air-quality — see each provider's terms for attribution requirements.

## Build and install

Use JDK 21 and the Android SDK, then run:

```bash
./gradlew assembleRelease
```

The signed release APK is `app/build/outputs/apk/release/app-release.apk`. This checkout contains a local release signing key at `signing/walker-weather-release.jks` and its ignored password file at `keystore.properties`. Back up both securely and keep them private; the same key is required to sign future updates. They are excluded from Git.

## Notes

- Data: [Pirate Weather API](https://pirateweather.net) (Dark Sky–compatible forecast API). Please attribute Pirate Weather when sharing data from the app.
- The API key never leaves the device except to call `api.pirateweather.net`.
