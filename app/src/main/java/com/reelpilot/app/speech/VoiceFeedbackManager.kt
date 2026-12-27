package com.reelpilot.app.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Optional spoken status, never a scrolling tone; skipped while the recognizer is active. */
class VoiceFeedbackManager(private val context: Context) {
    private var engine: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    fun speak(message: String) {
        pending = message
        if (engine == null) engine = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) { engine?.language = Locale.ENGLISH; flush() } else pending = null
        }
        else if (ready) flush()
    }
    private fun flush() { pending?.let { engine?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "reelpilot_status") }; pending = null }
    fun stop() { pending = null; engine?.stop() }
    fun close() { stop(); engine?.shutdown(); engine = null; ready = false }
}
