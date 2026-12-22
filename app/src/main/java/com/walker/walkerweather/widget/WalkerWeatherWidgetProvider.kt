package com.walker.walkerweather.widget

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Fire-and-forget widget updates on a detached scope (survives the caller
 *  finishing, e.g. closing the app right after tapping Update). */
object WalkerWeatherWidgetProvider {
    fun updateAll(context: Context) {
        CoroutineScope(Dispatchers.Default).launch {
            runCatching { WalkerWeatherWidget.updateAllWidgets(context) }
                .onFailure { Log.e("WalkerWeatherWidget", "Widget update failed", it) }
        }
    }
}
