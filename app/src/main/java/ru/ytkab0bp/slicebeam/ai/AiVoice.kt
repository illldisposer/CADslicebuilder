package ru.ytkab0bp.slicebeam.ai

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.util.Locale

/** Cadi's ears and voice: Android speech recognition (offline when the German pack is installed) and TTS. */
object AiVoice {
    const val PREF_WAKE = "cadi_wake_word"
    const val PREF_HANDS_FREE = "cadi_hands_free"
    const val REQUEST_MIC = 7311

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val pendingSpeech = ArrayList<Pair<String, (() -> Unit)?>>()
    private var recognizer: SpeechRecognizer? = null

    @Volatile var speaking = false
        private set

    fun hasMic(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun requestMic(activity: Activity) {
        activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
    }

    fun isAvailable(context: Context) = SpeechRecognizer.isRecognitionAvailable(context)

    fun pref(key: String, def: Boolean = false): Boolean = Prefs.getPrefs()?.getBoolean(key, def) ?: def
    fun setPref(key: String, value: Boolean) { Prefs.getPrefs()?.edit()?.putBoolean(key, value)?.apply() }

    var voiceName: String
        get() = Prefs.getPrefs()?.getString("cadi_voice", "") ?: ""
        set(v) { Prefs.getPrefs()?.edit()?.putString("cadi_voice", v)?.apply(); applyVoice() }
    var rate: Float
        get() = Prefs.getPrefs()?.getFloat("cadi_rate", 1f) ?: 1f
        set(v) { Prefs.getPrefs()?.edit()?.putFloat("cadi_rate", v)?.apply(); applyVoice() }
    var pitch: Float
        get() = Prefs.getPrefs()?.getFloat("cadi_pitch", 1f) ?: 1f
        set(v) { Prefs.getPrefs()?.edit()?.putFloat("cadi_pitch", v)?.apply(); applyVoice() }

    /** German voices of the installed TTS engine (initialises it if needed). */
    fun voices(context: Context, onResult: (List<android.speech.tts.Voice>) -> Unit) {
        if (tts == null || !ttsReady) { speak(context, "") { onResult(voicesNow()) }; return }
        onResult(voicesNow())
    }

    private fun voicesNow(): List<android.speech.tts.Voice> = runCatching {
        tts?.voices.orEmpty().filter { it.locale.language == "de" }.sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.name }))
    }.getOrDefault(emptyList())

    private fun applyVoice() {
        val engine = tts ?: return
        if (!ttsReady) return
        engine.setSpeechRate(rate)
        engine.setPitch(pitch)
        val name = voiceName
        val v = if (name.isNotEmpty()) runCatching { engine.voices?.firstOrNull { it.name == name } }.getOrNull() else null
        if (v != null) engine.voice = v else engine.language = Locale.GERMANY
    }

    fun speak(context: Context, text: String, onDone: (() -> Unit)? = null) {
        val engine = tts
        if (engine == null) {
            pendingSpeech += text to onDone
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                tts?.language = Locale.GERMANY
                applyVoice()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { speaking = true }
                    override fun onDone(utteranceId: String?) { finished(utteranceId) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { finished(utteranceId) }
                })
                val queued = ArrayList(pendingSpeech)
                pendingSpeech.clear()
                for ((t, d) in queued) speak(context, t, d)
            }
            return
        }
        if (!ttsReady) { pendingSpeech += text to onDone; return }
        if (text.isBlank()) { onDone?.let { ViewUtils.postOnMainThread { it() } }; return }
        val id = "cadi-" + System.nanoTime()
        callbacks[id] = onDone
        speaking = true
        engine.speak(text.substringBefore("\nQuellen:").replace("Ø", "Durchmesser ").replace("°", " Grad").replace("×", " mal "), TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private val callbacks = HashMap<String, (() -> Unit)?>()

    private fun finished(id: String?) {
        speaking = false
        val cb = id?.let { callbacks.remove(it) }
        if (cb != null) ViewUtils.postOnMainThread { cb() }
    }

    fun stopSpeaking() { runCatching { tts?.stop() }; speaking = false }

    /** Listens once (main thread). [onPartial] gets live text; [onResult] null on silence/error. */
    fun listen(
        context: Context,
        onPartial: (String) -> Unit = {},
        onResult: (String?) -> Unit,
    ) {
        stopListening()
        if (!isAvailable(context) || !hasMic(context)) { onResult(null); return }
        val r = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
        recognizer = r
        var delivered = false
        fun deliver(text: String?) {
            if (delivered) return
            delivered = true
            runCatching { r.destroy() }
            if (recognizer === r) recognizer = null
            onResult(text)
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) = deliver(null)
            override fun onResults(results: Bundle?) =
                deliver(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (Build.VERSION.SDK_INT >= 23) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching { r.startListening(intent) }.onFailure { deliver(null) }
    }

    fun stopListening() {
        recognizer?.let { runCatching { it.cancel(); it.destroy() } }
        recognizer = null
    }

    private val WAKE = Regex("""\b(?:hey|hei|he|hallo|okay|ok)\s*(?:cadi|cady|kadi|kady|katy|kati|caddy|caddie|cadie|katie|kathy|cathy|kadie)\b""", RegexOption.IGNORE_CASE)

    /** Returns the text after the wake word, "" if only the wake word was said, or null if none. */
    fun afterWakeWord(text: String): String? {
        val m = WAKE.find(text) ?: return null
        return text.substring(m.range.last + 1).trim().trimStart(',', '.', '!').trim()
    }
}

/** Listens for „Hey Cadi“ in a loop while the app is in the foreground. */
class CadiWakeListener(private val activity: Activity, private val onWake: (String) -> Unit) {
    private var running = false
    private var paused = false

    fun start() {
        if (running) return
        running = true
        loop()
    }

    fun stop() {
        running = false
        AiVoice.stopListening()
    }

    /** While Cadi's window is open, the window listens itself. */
    fun pause(value: Boolean) {
        paused = value
        if (value) AiVoice.stopListening() else if (running) loop()
    }

    private fun loop() {
        if (!running || paused || activity.isFinishing) return
        if (AiVoice.speaking) { ViewUtils.postOnMainThread({ loop() }, 800); return }
        AiVoice.listen(activity, onResult = { text ->
            if (!running || paused) return@listen
            val rest = text?.let { AiVoice.afterWakeWord(it) }
            if (rest != null) {
                onWake(rest)
            } else {
                ViewUtils.postOnMainThread({ loop() }, 300)
            }
        })
    }
}
