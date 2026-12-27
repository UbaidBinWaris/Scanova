package app.scanova.feature.tools.text

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.scanova.core.common.log.ScanovaLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class ReadAloudStatus { OFF, STARTING, READING, PAUSED, NO_VOICE }

internal data class ReadAloudState(
    val status: ReadAloudStatus = ReadAloudStatus.OFF,
    val parts: List<SpeechPart> = emptyList(),
    /** The part being read, or the one reading goes on with. */
    val index: Int = 0,
    val speed: Float = 1f,
) {
    /** The voice is heard, or about to be. */
    val isTalking: Boolean get() = status == ReadAloudStatus.READING || status == ReadAloudStatus.STARTING

    val isOpen: Boolean get() = status != ReadAloudStatus.OFF && status != ReadAloudStatus.NO_VOICE

    val current: SpeechPart? get() = if (isOpen) parts.getOrNull(index) else null
}

/**
 * Reads text aloud with the phone's own speech engine, one [SpeechPart] at a
 * time: engines can only stop, not pause, so pausing remembers the part and
 * reading goes on from its start. Only voices that work without a connection
 * are used; the text of a document is never sent to an online voice. Goes on
 * with the screen off or another app open ([ReadAloudService]).
 *
 * Call from the main thread; [release] when the screen is gone.
 */
internal class ReadAloud @Inject constructor(
    @ApplicationContext private val context: Context,
    private val session: ReadAloudSession,
) {

    private val mutableState = MutableStateFlow(ReadAloudState())
    val state: StateFlow<ReadAloudState> = mutableState.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private var engine: TextToSpeech? = null

    /** Grows with every start, stop and jump, so late reports about older speech are ignored. */
    private var run = 0

    private val speech = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    // A call or another player: stop talking, and wait to be asked again.
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(speech)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ change -> if (change < 0) pause() }, main)
        .build()

    fun start(parts: List<SpeechPart>) {
        if (parts.isEmpty()) return
        mutableState.update { it.copy(status = ReadAloudStatus.STARTING, parts = parts, index = 0) }
        session.begin(this)
        val ready = engine
        if (ready != null) {
            readFrom(0)
            return
        }
        var created: TextToSpeech? = null
        created = TextToSpeech(context) { status -> main.post { onEngine(created, status) } }
        engine = created
    }

    private fun onEngine(created: TextToSpeech?, status: Int) {
        // Closed while the engine was starting.
        if (created == null || engine !== created) return
        if (status != TextToSpeech.SUCCESS || !chooseVoice(created)) {
            ScanovaLog.warn(TAG, "no_voice")
            engine = null
            created.shutdown()
            mutableState.update { it.copy(status = ReadAloudStatus.NO_VOICE) }
            return
        }
        created.setAudioAttributes(speech)
        created.setOnUtteranceProgressListener(Progress())
        if (mutableState.value.status == ReadAloudStatus.STARTING) readFrom(mutableState.value.index)
    }

    /** An English voice (documents are read in English) that is on the phone. */
    private fun chooseVoice(engine: TextToSpeech): Boolean {
        val wanted = Locale.getDefault().takeIf { it.language == Locale.ENGLISH.language } ?: Locale.US
        if (engine.setLanguage(wanted) < TextToSpeech.LANG_AVAILABLE && engine.setLanguage(Locale.US) < TextToSpeech.LANG_AVAILABLE) {
            return false
        }
        if (engine.voice?.isNetworkConnectionRequired == false) return true
        val onPhone = engine.voices.orEmpty()
            .filter { voice ->
                voice.locale.language == Locale.ENGLISH.language &&
                    !voice.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty()
            }
            .maxByOrNull { it.quality }
            ?: return false
        return engine.setVoice(onPhone) == TextToSpeech.SUCCESS
    }

    fun pause() {
        if (!mutableState.value.isTalking) return
        silence()
        mutableState.update { it.copy(status = ReadAloudStatus.PAUSED) }
    }

    fun resume() {
        if (mutableState.value.status != ReadAloudStatus.PAUSED) return
        session.begin(this)
        readFrom(mutableState.value.index)
    }

    /** Goes [by] parts forward, or back when negative; keeps reading or stays paused. */
    fun skip(by: Int) {
        val now = mutableState.value
        if (!now.isOpen) return
        val target = (now.index + by).coerceIn(0, now.parts.lastIndex)
        if (now.status == ReadAloudStatus.READING) readFrom(target) else mutableState.update { it.copy(index = target) }
    }

    /** The next of the reading speeds; the part being read starts again with it. */
    fun nextSpeed() {
        val speeds = Speeds
        mutableState.update { it.copy(speed = speeds[(speeds.indexOf(it.speed) + 1) % speeds.size]) }
        if (mutableState.value.status == ReadAloudStatus.READING) readFrom(mutableState.value.index)
    }

    fun stop() {
        silence()
        mutableState.update { it.copy(status = ReadAloudStatus.OFF, index = 0) }
    }

    fun release() {
        stop()
        engine?.shutdown()
        engine = null
    }

    private fun silence() {
        run++
        engine?.stop()
        audio?.abandonAudioFocusRequest(focus)
    }

    private fun readFrom(index: Int) {
        val engine = engine ?: return
        // During a call the phone refuses; nothing would be heard.
        if (audio?.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
            mutableState.update { it.copy(status = ReadAloudStatus.PAUSED, index = index) }
            return
        }
        run++
        engine.setSpeechRate(mutableState.value.speed)
        mutableState.update { it.copy(status = ReadAloudStatus.READING, index = index) }
        say(engine, index, TextToSpeech.QUEUE_FLUSH)
    }

    private fun say(engine: TextToSpeech, index: Int, queue: Int) {
        val part = mutableState.value.parts.getOrNull(index) ?: return
        if (engine.speak(part.spoken, queue, null, "$run:$index") != TextToSpeech.SUCCESS) onFailed(run)
    }

    private fun onPartStarted(from: Int, index: Int) {
        if (from != run) return
        mutableState.update { it.copy(index = index) }
        // One part ahead, so there is no gap between two.
        engine?.let { say(it, index + 1, TextToSpeech.QUEUE_ADD) }
    }

    private fun onPartDone(from: Int, index: Int) {
        if (from == run && index == mutableState.value.parts.lastIndex) stop()
    }

    private fun onFailed(from: Int) {
        if (from != run) return
        ScanovaLog.warn(TAG, "speech_failed")
        pause()
    }

    /** Called on the engine's own thread. */
    private inner class Progress : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) = report(utteranceId, ::onPartStarted)

        override fun onDone(utteranceId: String) = report(utteranceId, ::onPartDone)

        @Deprecated("Replaced by the version with an error code, but still abstract")
        override fun onError(utteranceId: String) = report(utteranceId) { from, _ -> onFailed(from) }

        override fun onError(utteranceId: String, errorCode: Int) = report(utteranceId) { from, _ -> onFailed(from) }

        private fun report(utteranceId: String, then: (run: Int, index: Int) -> Unit) {
            val (from, index) = utteranceId.split(':').map(String::toInt)
            main.post { then(from, index) }
        }
    }

    private companion object {
        const val TAG = "ReadAloud"
        val Speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)
    }
}
