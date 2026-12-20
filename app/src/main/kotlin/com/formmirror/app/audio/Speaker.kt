package com.formmirror.app.audio

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.util.Log
import com.formmirror.core.exercise.audio.Cue
import java.util.Locale

/**
 * Голос (офлайн TTS, русский) и короткие сигналы. Частоту речи ограничивает CueArbiter в ядре,
 * здесь только воспроизведение. Полноценный аудио-движок с сэмплами и AudioFocus — S1-09.
 */
class Speaker(context: Context) : AutoCloseable {
    @Volatile private var ready = false
    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status -> if (status == TextToSpeech.SUCCESS) onReady() }
    }

    private fun onReady() {
        val res = tts.setLanguage(Locale.forLanguageTag("ru-RU"))
        ready = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
        tts.voices?.firstOrNull { it.locale.language == "ru" && !it.isNetworkConnectionRequired }?.let { tts.voice = it }
        if (!ready) Log.w("Speaker", "Russian TTS is not available on this device")
    }
    private val tones = ToneGenerator(AudioManager.STREAM_MUSIC, 70)

    fun speak(cue: Cue) {
        if (ready) tts.speak(cue.text, TextToSpeech.QUEUE_FLUSH, null, cue.id)
    }

    fun repSound(counted: Boolean) {
        if (counted) tones.startTone(ToneGenerator.TONE_PROP_ACK, 120)
        else tones.startTone(ToneGenerator.TONE_PROP_NACK, 200)
    }

    override fun close() {
        tts.stop(); tts.shutdown(); tones.release()
    }
}
