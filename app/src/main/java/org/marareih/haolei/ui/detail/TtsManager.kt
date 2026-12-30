package org.marareih.haolei.ui.detail

import android.content.Context
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.domain.text.DictLang
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** An installed, offline English voice the user can pick. [name] is the engine's id; [label] is for people. */
data class VoiceOption(val name: String, val label: String, val highQuality: Boolean)

/**
 * Mara has no text-to-speech voice yet - one is being developed. Until it exists Haolei offers no Mara speech anywhere (word
 * page, Home, Settings, Quick Lookup): not a fake button, and never Mara read aloud in another language's voice. When the voice
 * ships, set [MARA_VOICE_AVAILABLE] to true and every surface follows.
 */
object SpeechFeatures {
    val MARA_VOICE_AVAILABLE: Boolean = false

    fun canSpeak(lang: DictLang): Boolean = lang != DictLang.MRH || MARA_VOICE_AVAILABLE
}

sealed interface SpeakResult {
    data object Spoken : SpeakResult

    /** Mara speech is switched off while the voice is being developed (see [SpeechFeatures]). Nothing is spoken. */
    data object MaraInDevelopment : SpeakResult

    /** The device has a speech engine but no voice for this language (typically Mara). Nothing is spoken. */
    data class VoiceMissing(val lang: DictLang) : SpeakResult

    /** No text-to-speech engine could be started at all. */
    data object NoEngine : SpeakResult
}

/**
 * Text-to-speech that never pretends. English is spoken with a voice the engine reports as available; Mara (`mrh`)
 * is spoken only if the device really has a Mara voice - which almost no device does - and otherwise the caller gets
 * [SpeakResult.VoiceMissing] to explain it to the user, rather than Mara read aloud with an English voice.
 *
 * The engine is created on first use (not at app start) and released with [release] when the app closes.
 */
@Singleton
class TtsManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
) {
    private val lock = Mutex()
    private var tts: TextToSpeech? = null
    private var engineReady = false

    private suspend fun engine(): TextToSpeech? = lock.withLock {
        if (engineReady) return@withLock tts
        val ready = CompletableDeferred<Boolean>()
        val created = TextToSpeech(context) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
        val ok = withTimeoutOrNull(INIT_TIMEOUT_MS) { ready.await() } ?: false
        if (!ok) {
            created.shutdown()
            return@withLock null
        }
        tts = created
        engineReady = true
        created
    }

    /** Whether [lang] can be spoken on this device. Initialises the engine if needed. */
    suspend fun canSpeak(lang: DictLang): Boolean {
        if (!SpeechFeatures.canSpeak(lang)) return false
        val engine = engine() ?: return false
        return localeFor(engine, lang) != null
    }

    suspend fun speak(text: String, lang: DictLang): SpeakResult {
        if (!SpeechFeatures.canSpeak(lang)) return SpeakResult.MaraInDevelopment
        if (text.isBlank()) return SpeakResult.Spoken
        val engine = engine() ?: return SpeakResult.NoEngine
        val locale = localeFor(engine, lang) ?: return SpeakResult.VoiceMissing(lang)
        val chosen = if (lang == DictLang.EN) preferences.englishVoiceFlow.first() else null
        applyVoice(engine, locale, chosen)
        engine.setSpeechRate(preferences.speechRateFlow.first())
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "haolei-${System.nanoTime()}")
        return SpeakResult.Spoken
    }

    /**
     * English voices that are installed and work without a connection (Haolei is offline-first, so voices that
     * stream from the network are not offered). Empty when no engine is available.
     */
    suspend fun englishVoices(): List<VoiceOption> {
        val engine = engine() ?: return emptyList()
        val installed = runCatching { engine.voices }.getOrNull().orEmpty().filter { voice ->
            voice.locale.language == "en" &&
                !voice.isNetworkConnectionRequired &&
                voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
        }
        return installed
            .sortedWith(compareBy({ it.locale.displayName }, { -it.quality }, { it.name }))
            .groupBy { it.locale }
            .flatMap { (locale, voices) ->
                voices.mapIndexed { index, voice ->
                    VoiceOption(
                        name = voice.name,
                        label = "${locale.getDisplayName(Locale.getDefault())} · voice ${index + 1}",
                        highQuality = voice.quality >= android.speech.tts.Voice.QUALITY_HIGH,
                    )
                }
            }
    }

    /** Says a short sample with [voiceName] (or the engine default when null) without changing the saved choice. */
    suspend fun previewEnglish(voiceName: String?): SpeakResult {
        val engine = engine() ?: return SpeakResult.NoEngine
        val locale = localeFor(engine, DictLang.EN) ?: return SpeakResult.VoiceMissing(DictLang.EN)
        applyVoice(engine, locale, voiceName)
        engine.setSpeechRate(preferences.speechRateFlow.first())
        engine.speak(PREVIEW_TEXT, TextToSpeech.QUEUE_FLUSH, null, "haolei-preview-${System.nanoTime()}")
        return SpeakResult.Spoken
    }

    /** Uses the saved voice if the engine still has it (voices can be uninstalled); otherwise the plain language. */
    private fun applyVoice(engine: TextToSpeech, locale: Locale, voiceName: String?) {
        val voice = voiceName?.let { wanted -> runCatching { engine.voices }.getOrNull()?.firstOrNull { it.name == wanted } }
        if (voice != null) engine.voice = voice else engine.language = locale
    }

    fun stop() {
        tts?.stop()
    }

    /** Frees the engine's service connection. The next [speak] recreates it. */
    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        engineReady = false
    }

    private fun localeFor(engine: TextToSpeech, lang: DictLang): Locale? {
        val candidates = when (lang) {
            DictLang.EN -> listOf(Locale.US, Locale.UK, Locale.ENGLISH)
            DictLang.MRH -> listOf(Locale("mrh"))
        }
        return candidates.firstOrNull { isUsable(engine.isLanguageAvailable(it)) }
    }

    private fun isUsable(code: Int) =
        code == TextToSpeech.LANG_AVAILABLE || code == TextToSpeech.LANG_COUNTRY_AVAILABLE || code == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE

    private companion object {
        const val INIT_TIMEOUT_MS = 4_000L
        const val PREVIEW_TEXT = "Hello. This is how I sound."
    }
}
