package dev.whisprfree

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

private class FakeMic(private val failStart: Boolean = false, private val failAfter: Int = Int.MAX_VALUE) : Mic {
    val reading = CountDownLatch(3)
    @Volatile var closed = false
    private var reads = 0
    override fun start() { if (failStart) throw IOException("busy") }
    override fun read(buffer: ShortArray): Int {
        Thread.sleep(1)
        reading.countDown()
        return if (++reads > failAfter) -6 else buffer.size
    }
    override fun close() { closed = true }
}

private class FakeTranscriber : Transcriber {
    @Volatile var closed = false
    override fun accept(buffer: ShortArray, count: Int) = false
    override fun result() = "{\"text\" : \"\"}"
    override fun partial() = "{\"partial\" : \"\"}"
    override fun finalResult() = "{\"text\" : \"last words\"}"
    override fun close() { closed = true }
}

private class Recorder(val mic: FakeMic, silenceLimit: Int = Int.MAX_VALUE) : RecordingSession.Listener {
    val transcriber = FakeTranscriber()
    val events = LinkedBlockingQueue<String>()
    val session = RecordingSession({ mic }, { transcriber }, this, { it() }, silenceLimit)
    override fun onStarted() { events.add("started") }
    override fun onPartial(json: String) { events.add("partial") }
    override fun onResult(json: String) { events.add("result $json") }
    override fun onStopped(error: String?, silenceTimeout: Boolean) { events.add("stopped $error $silenceTimeout") }
    fun next() = events.poll(5, TimeUnit.SECONDS)
    fun finish() {
        session.worker!!.join(5000)
        assertFalse(session.worker!!.isAlive)
    }
}

class RecordingSessionTest {
    private val final = "result {\"text\" : \"last words\"}"

    @Test fun stopKeepsTheFinalWordsAndReleasesEverything() {
        val r = Recorder(FakeMic())
        r.session.start()
        assertTrue(r.mic.reading.await(5, TimeUnit.SECONDS))
        r.session.stop()
        r.finish()
        assertEquals(listOf("started", final, "stopped null false"), r.events.toList())
        assertTrue(r.mic.closed && r.transcriber.closed)
    }

    @Test fun cancelDeliversNothingAfterwards() {
        val r = Recorder(FakeMic())
        r.session.start()
        assertEquals("started", r.next())
        r.session.cancel()
        r.finish()
        assertTrue(r.events.isEmpty())
        assertTrue(r.mic.closed && r.transcriber.closed)
    }

    @Test fun readErrorIsReportedAndKeepsHeardWords() {
        val r = Recorder(FakeMic(failAfter = 2))
        r.session.start()
        r.finish()
        assertEquals(listOf("started", final, "stopped Microphone stopped (code -6) false"), r.events.toList())
        assertTrue(r.mic.closed)
    }

    @Test fun busyMicrophoneIsReportedAndReleased() {
        val r = Recorder(FakeMic(failStart = true))
        r.session.start()
        r.finish()
        assertEquals("stopped busy false", r.events.toList().last())
        assertTrue(r.mic.closed && r.transcriber.closed)
    }

    @Test fun longSilenceStopsDespiteEmptyVoskResults() {
        val r = Recorder(FakeMic(), silenceLimit = 16000)
        r.session.start()
        r.finish()
        assertEquals("stopped null true", r.events.toList().last())
        assertTrue(r.mic.closed)
    }

    @Test fun sessionsDoNotOverlap() {
        val first = Recorder(FakeMic())
        val second = Recorder(FakeMic())
        first.session.start()
        assertEquals("started", first.next())
        second.session.start(first.session.worker)
        assertNull(second.events.poll(100, TimeUnit.MILLISECONDS))
        first.session.stop()
        assertEquals("started", second.next())
        assertTrue(first.mic.closed)
        second.session.cancel()
        second.finish()
    }
}
