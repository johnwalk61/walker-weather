package com.walker.walkerweather

import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Speaks [text] with the system TTS voice, suspending until the utterance
 *  finishes (or fails/times out). Fails silently if no voice is available.
 *  Unless [userInitiated], speech is suppressed while Do Not Disturb is on
 *  when the Respect Do Not Disturb preference is enabled. */
object Speaker {
    fun isDndOn(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java)
        val filterDnd = runCatching {
            nm?.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        }.getOrDefault(false)
        if (filterDnd) return true
        // Fallback: silent/vibrate ringer modes don't always raise the
        // interruption filter on every OEM/version.
        val am = context.getSystemService(android.media.AudioManager::class.java)
        return runCatching { am?.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL }.getOrDefault(false)
    }

    fun honorDndEnabled(context: Context): Boolean =
        context.getSharedPreferences(AutoRefresh.PREFS, Context.MODE_PRIVATE).getBoolean("honor_dnd", true)

    suspend fun speak(context: Context, text: String, userInitiated: Boolean = false) {
        if (text.isBlank()) return
        if (!userInitiated && honorDndEnabled(context) && isDndOn(context)) return
        withTimeoutOrNull(25_000) {
            suspendCancellableCoroutine<Unit> { cont ->
                var tts: TextToSpeech? = null
                var finished = false
                fun finish() {
                    if (finished) return
                    finished = true
                    runCatching { tts?.stop() }
                    runCatching { tts?.shutdown() }
                    if (cont.isActive) cont.resume(Unit)
                }
                tts = TextToSpeech(context.applicationContext) { status ->
                    if (finished) return@TextToSpeech
                    if (status != TextToSpeech.SUCCESS) {
                        finish()
                        return@TextToSpeech
                    }
                    val langResult = tts?.setLanguage(Locale.getDefault())
                    if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        finish()
                        return@TextToSpeech
                    }
                    val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "walker-weather-alert") }
                    val res = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "walker-weather-alert")
                    if (res != TextToSpeech.SUCCESS) finish()
                }
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = finish()
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = finish()
                    override fun onError(utteranceId: String?, errorCode: Int) = finish()
                })
                cont.invokeOnCancellation {
                    runCatching { tts?.stop() }
                    runCatching { tts?.shutdown() }
                }
            }
        }
    }
}
