package com.example.aria

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class Voice(private val c: Context, private val cb: Callbacks) {
    interface Callbacks {
        fun onPartial(t: String); fun onFinal(t: String); fun onError(m: String?)
        fun onLevel(l: Float); fun onSpeakingDone()
    }
    private val main = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(c) { ready = it == TextToSpeech.SUCCESS }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { main.post { if (!tts.isSpeaking) cb.onSpeakingDone() } }
            override fun onError(id: String?) { main.post { cb.onSpeakingDone() } }
        })
    }

    fun listen(lang: String) {
        stopSpeaking()
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { cb.onError("Speech recognition isn't available on this device"); return }
        sr?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(c)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) { cb.onLevel(((v + 2) / 12).coerceIn(0f, 1f)) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(e: Int) { cb.onError(if (e == 6 || e == 7) null else if (e == 9) "Microphone permission missing" else "Speech error $e") }
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (t.isNullOrBlank()) cb.onError(null) else cb.onFinal(t)
            }
            override fun onPartialResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { cb.onPartial(it) }
            }
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        sr = r
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }

    fun stopListening() { sr?.cancel() }
    fun stopSpeaking() { tts.stop() }
    fun speak(t: String, lang: String) {
        if (!ready) { cb.onSpeakingDone(); return }
        tts.language = Locale.forLanguageTag(lang)
        tts.speak(t, TextToSpeech.QUEUE_ADD, null, System.nanoTime().toString())
    }
}
