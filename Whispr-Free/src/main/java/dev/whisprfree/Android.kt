package dev.whisprfree

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.IOException

fun Context.prefs(): SharedPreferences = getSharedPreferences("w", Context.MODE_PRIVATE)

class PrefsStore(private val prefs: SharedPreferences) : KeyValue {
    override fun get(key: String) = prefs.getString(key, null)
    override fun put(key: String, value: String?) = prefs.edit().putString(key, value).apply()
}

/** Extracts one string field from Vosk's JSON output. */
fun voskText(json: String, key: String = "text"): String =
    runCatching { JSONObject(json).optString(key) }.getOrDefault("")

class VoskTranscriber(model: Model) : Transcriber {
    private val recognizer = Recognizer(model, RecordingSession.SAMPLE_RATE.toFloat())
    override fun accept(buffer: ShortArray, count: Int) = recognizer.acceptWaveForm(buffer, count)
    override fun result(): String = recognizer.result
    override fun partial(): String = recognizer.partialResult
    override fun finalResult(): String = recognizer.finalResult
    override fun close() = recognizer.close()
}

/** The caller checks RECORD_AUDIO first; a revoked permission surfaces as an exception. */
@SuppressLint("MissingPermission")
class AndroidMic : Mic {
    private val record: AudioRecord

    init {
        val rate = RecordingSession.SAMPLE_RATE
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) throw IOException("16 kHz recording is not supported")
        record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate * 2))
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IOException("Microphone unavailable")
        }
    }

    override fun start() {
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("Microphone is busy")
    }

    override fun read(buffer: ShortArray) = record.read(buffer, 0, buffer.size)

    override fun close() {
        runCatching { record.stop() }
        record.release()
    }
}
