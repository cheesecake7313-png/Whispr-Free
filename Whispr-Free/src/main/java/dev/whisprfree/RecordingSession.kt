package dev.whisprfree

import java.io.IOException
import kotlin.concurrent.thread

interface Mic {
    fun start()
    fun read(buffer: ShortArray): Int
    fun close()
}

interface Transcriber {
    fun accept(buffer: ShortArray, count: Int): Boolean
    fun result(): String
    fun partial(): String
    fun finalResult(): String
    fun close()
}

/**
 * One recording, from microphone open to microphone release, on its own thread.
 * [stop] keeps the words still being recognised; [cancel] discards everything.
 * Callbacks go through [post] (the main thread on Android).
 */
class RecordingSession(
    private val openMic: () -> Mic,
    private val openTranscriber: () -> Transcriber,
    private val listener: Listener,
    private val post: (() -> Unit) -> Unit,
    private val silenceLimit: Int = SAMPLE_RATE * 120,
) {
    interface Listener {
        fun onStarted()
        fun onPartial(json: String)
        fun onResult(json: String)
        /** Always the last callback. [error] is null for a normal stop. */
        fun onStopped(error: String?, silenceTimeout: Boolean)
    }

    @Volatile private var stopping = false
    @Volatile var cancelled = false
        private set
    var worker: Thread? = null
        private set

    /** [previous] is the last session's thread, so two recorders never overlap. */
    fun start(previous: Thread? = null) {
        check(worker == null)
        worker = thread(name = "whispr-record") {
            previous?.join(2000)
            record()
        }
    }

    fun stop() { stopping = true }

    fun cancel() {
        cancelled = true
        stopping = true
    }

    private fun deliver(block: Listener.() -> Unit) = post { if (!cancelled) listener.block() }

    private fun record() {
        var mic: Mic? = null
        var transcriber: Transcriber? = null
        var error: String? = null
        var timedOut = false
        try {
            if (!stopping) {
                val t = openTranscriber().also { transcriber = it }
                val m = openMic().also { mic = it }
                m.start()
                deliver { onStarted() }
                val buffer = ShortArray(SAMPLE_RATE / 5)
                var silent = 0
                var lastPartial = ""
                while (!stopping) {
                    val count = m.read(buffer)
                    if (count < 0) throw IOException("Microphone stopped (code $count)")
                    if (count == 0) { Thread.sleep(10); continue }
                    silent += count
                    // Only actual words reset the silence timer: Vosk also reports empty results.
                    if (t.accept(buffer, count)) {
                        val result = t.result()
                        lastPartial = ""
                        if (!EMPTY.containsMatchIn(result)) {
                            silent = 0
                            deliver { onResult(result) }
                        }
                    } else {
                        val partial = t.partial()
                        if (partial != lastPartial && !EMPTY.containsMatchIn(partial)) {
                            lastPartial = partial
                            silent = 0
                            deliver { onPartial(partial) }
                        }
                    }
                    if (silent >= silenceLimit) { timedOut = true; break }
                }
            }
        } catch (e: Throwable) {
            error = e.message ?: e.javaClass.simpleName
        } finally {
            mic?.close()
            transcriber?.let {
                try {
                    if (!cancelled) {
                        val result = it.finalResult()
                        deliver { onResult(result) }
                    }
                } catch (e: Throwable) {
                    error = error ?: e.message
                } finally {
                    it.close()
                }
            }
            val failure = error
            deliver { onStopped(failure, timedOut) }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16000
        private val EMPTY = Regex("\"(text|partial)\"\\s*:\\s*\"\"")
    }
}
