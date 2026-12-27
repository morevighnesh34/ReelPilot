package com.reelpilot.app.speech

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.reelpilot.app.commands.CommandProcessor
import com.reelpilot.app.settings.ListeningMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VoiceState(val active: Boolean = false, val listening: Boolean = false,
    val message: String = "Microphone is off", val transcript: String = "", val onDevice: Boolean = false)

/** All operations run on Android's main thread. No audio is retained by ReelPilot. */
class VoiceRecognitionManager(
    context: Context,
    private val onCommand: (SpeechCommandResult) -> Unit,
    private val parser: CommandProcessor = CommandProcessor(),
    private val fastCommands: () -> Boolean = { true }
) {
    private val context = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var generation = 0L
    private var errors = 0
    private var deadline = 0L
    private var mode = ListeningMode.PUSH_TO_TALK
    private var language = "en-IN"
    private var preferDevice = true
    private var engineOnDevice: Boolean? = null
    private var watchdog: Runnable? = null
    private val _state = MutableStateFlow(VoiceState())
    val state = _state.asStateFlow()
    var onStopped: (() -> Unit)? = null

    fun start(mode: ListeningMode, language: String) {
        check(Looper.myLooper() == Looper.getMainLooper())
        stop(notify = false)
        this.mode = mode; this.language = language; errors = 0; preferDevice = true
        deadline = SystemClock.elapsedRealtime() + MAX_HANDS_FREE_MS
        _state.value = VoiceState(active = true, message = "Starting microphone…")
        if (mode == ListeningMode.HANDS_FREE) handler.postDelayed({ if (_state.value.active) stop("Hands-free session ended after 15 minutes. Tap the microphone to start another session.") }, MAX_HANDS_FREE_MS)
        startSession()
    }

    fun stop(message: String = "Microphone is off", notify: Boolean = true) {
        generation++
        handler.removeCallbacksAndMessages(null)
        releaseRecognizer()
        _state.value = _state.value.copy(active = false, listening = false, message = message)
        if (notify) onStopped?.invoke()
    }
    fun close() { stop(notify = false); onStopped = null }

    private fun startSession() {
        if (!_state.value.active) return
        if (SystemClock.elapsedRealtime() >= deadline) { stop("Session ended. Tap microphone to restart."); return }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stop("Microphone permission is required. Grant it in Setup."); return
        }
        val id = ++generation
        var delivered = false
        val gate = UtteranceCommandGate(parser)
        try {
            val local = Build.VERSION.SDK_INT >= 31 && preferDevice && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            if (!local && !SpeechRecognizer.isRecognitionAvailable(context)) {
                stop("Speech recognition is unavailable. Install or enable an Android speech recognition provider; touch controls still work."); return
            }
            if (engineOnDevice != local) releaseRecognizer()
            val engine = recognizer ?: (if (local && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                else SpeechRecognizer.createSpeechRecognizer(context)).also { recognizer = it; engineOnDevice = local }
            _state.value = _state.value.copy(listening = false, message = "Preparing recognition…", onDevice = local)
            fun valid() = id == generation && _state.value.active
            engine.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (valid()) _state.value = _state.value.copy(listening = true,
                        message = if (local) "Listening · on-device" else "Listening · Android provider", transcript = "")
                }
                override fun onBeginningOfSpeech() { if (valid()) _state.value = _state.value.copy(message = "Hearing you…") }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { if (valid()) _state.value = _state.value.copy(listening = false, message = "Recognizing…") }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (!valid() || delivered) return
                    val received = SystemClock.elapsedRealtimeNanos()
                    val phrase = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    _state.value = _state.value.copy(transcript = phrase)
                    val confidence = partialResults?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()
                    val command = gate.partial(phrase, confidence, SystemClock.elapsedRealtime(), fastCommands()) ?: return
                    onCommand(SpeechCommandResult(parser.normalize(phrase), command, received, SystemClock.elapsedRealtimeNanos(), partial = true))
                }
                override fun onResults(results: Bundle?) {
                    if (!valid() || delivered) return
                    val received = SystemClock.elapsedRealtimeNanos()
                    delivered = true
                    val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val phrase = candidates.firstOrNull { parser.parse(it) != null } ?: candidates.firstOrNull().orEmpty()
                    if (phrase.isBlank()) { recognitionError(SpeechRecognizer.ERROR_NO_MATCH); return }
                    errors = 0
                    _state.value = _state.value.copy(listening = false, transcript = parser.normalize(phrase), message = "Command received")
                    if (!gate.hasCommitted) {
                        val command = gate.final(phrase)
                        onCommand(SpeechCommandResult(parser.normalize(phrase), command, received, SystemClock.elapsedRealtimeNanos(), partial = false))
                    }
                    if (!valid()) return
                    finishOrRestart(200L, "Ready for another command…")
                }
                override fun onError(error: Int) {
                    if (!valid() || delivered) return
                    delivered = true
                    if (local && (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) preferDevice = false
                    recognitionError(error)
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 350L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 250L)
            }
            engine.startListening(intent)
            // A misbehaving provider cannot retain the session forever.
            watchdog?.let(handler::removeCallbacks)
            watchdog = Runnable { if (valid() && !delivered) { delivered = true; recognitionError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) } }
            handler.postDelayed(watchdog!!, 20_000L)
        } catch (_: SecurityException) { stop("Android blocked microphone access. Return to ReelPilot, grant microphone access and start again.") }
        catch (_: Exception) { recognitionError(SpeechRecognizer.ERROR_CLIENT) }
    }

    private fun recognitionError(error: Int) {
        val description = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio is unavailable. Check Android's microphone privacy switch."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Android's recognition provider cannot reach its network. Try on-device recognition or check connectivity."
            SpeechRecognizer.ERROR_NO_MATCH -> "No command recognized. Speak one command after the indicator."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognition provider is busy."
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Android limited recognition requests."
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "English recognition model is unavailable; trying the Android provider."
            SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Recognition provider disconnected."
            else -> "Recognition session failed (Android error $error)."
        }
        errors++
        releaseRecognizer() // Busy/disconnected/error sessions get a fresh provider; healthy sessions reuse their binding.
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || error == SpeechRecognizer.ERROR_AUDIO || errors >= MAX_ERRORS) {
            stop("$description Listening stopped. Tap microphone to try again."); return
        }
        val delay = (1000L * (1L shl (errors - 1).coerceAtMost(4))).coerceAtMost(16_000L)
        finishOrRestart(delay, "$description Retry $errors/$MAX_ERRORS in ${delay / 1000}s.")
    }

    private fun finishOrRestart(delay: Long, message: String) {
        generation++ // Invalidate all callbacks and the old watchdog before restarting.
        watchdog?.let(handler::removeCallbacks); watchdog = null
        if (mode == ListeningMode.PUSH_TO_TALK) { stop(if (errors == 0) "Microphone is off · tap to speak again" else message.substringBefore(" Retry")); return }
        _state.value = _state.value.copy(listening = false, message = message)
        handler.postDelayed({ startSession() }, delay)
    }

    private fun releaseRecognizer() {
        recognizer?.let { engine -> runCatching { engine.cancel() }; runCatching { engine.destroy() } }
        recognizer = null
        engineOnDevice = null
    }
    companion object {
        const val MAX_ERRORS = 6
        const val MAX_HANDS_FREE_MS = 15 * 60 * 1000L
    }
}
