package dev.whisprfree

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.vosk.Model
import org.vosk.android.StorageService

class DictationIme : InputMethodService() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var dictation: Dictation

    private var model: Model? = null
    private var loading = false
    private var destroyed = false

    /** The session the Mic button controls; null when not recording. */
    private var session: RecordingSession? = null
    /** Sessions that may still deliver text, including ones finishing after stop. */
    private val live = mutableSetOf<RecordingSession>()
    private var lastWorker: Thread? = null
    private var paused = false
    private var field = ""

    private var status: TextView? = null
    private var mic: Button? = null
    private var pauseButton: Button? = null
    private var message = "Loading model…"

    override fun onCreate() {
        super.onCreate()
        dictation = Dictation(HistoryStore(PrefsStore(prefs())))
        loadModel()
    }

    private fun loadModel() {
        if (model != null || loading) return
        loading = true
        show("Loading model…")
        StorageService.unpack(this, "model", "model",
            { m: Model ->
                loading = false
                if (destroyed) m.close() else { model = m; show(IDLE) }
            },
            { e ->
                loading = false
                show("Model failed: ${e.message}. Tap Mic to retry")
            })
    }

    private fun show(text: String) {
        message = text
        status?.text = text
    }

    private fun render() {
        val recording = session != null
        mic?.text = if (recording) "■ Stop" else "🎤 Tap, or hold to talk"
        pauseButton?.text = if (paused) "Resume" else "Pause"
        status?.keepScreenOn = recording
    }

    override fun onCreateInputView(): View {
        val themed = ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault)
        val density = resources.displayMetrics.density
        val height = (56 * density).toInt()
        val pad = (12 * density).toInt()
        val root = LinearLayout(themed).apply { orientation = LinearLayout.VERTICAL }
        val background = themed.obtainStyledAttributes(intArrayOf(android.R.attr.colorBackground))
        root.setBackgroundColor(background.getColor(0, 0xFF202124.toInt()))
        background.recycle()
        // Android 15 draws the keyboard behind the navigation bar unless we pad for it.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bottom = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars()).bottom else 0
            v.setPadding(0, 0, 0, bottom)
            insets
        }

        status = TextView(themed).apply { text = message; setPadding(pad, pad, pad, pad); maxLines = 2 }
        root.addView(status)

        fun key(label: String, action: () -> Unit) =
            Button(themed).apply { text = label; setAllCaps(false); setOnClickListener { action() } }
        fun row(vararg keys: Button) {
            val r = LinearLayout(themed)
            for (k in keys) r.addView(k, LinearLayout.LayoutParams(0, height, 1f))
            root.addView(r)
        }

        val micButton = key("") { toggle() } // click listener serves accessibility services
        var startedByTouch = false
        micButton.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    // Start on touch-down so the first word of a hold is not lost.
                    startedByTouch = session == null
                    if (startedByTouch) startRecording() else stopRecording()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    val held = e.eventTime - e.downTime >= ViewConfiguration.getLongPressTimeout()
                    if (startedByTouch && (held || e.actionMasked == MotionEvent.ACTION_CANCEL)) stopRecording()
                    startedByTouch = false
                }
            }
            true
        }
        mic = micButton
        root.addView(micButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height))

        pauseButton = key("Pause") { pause() }
        row(pauseButton!!, key("Undo") { undo() }, key("⌫") { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) })
        row(key("Keyboard") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
            key("Space") { currentInputConnection?.commitText(" ", 1) },
            key("Enter") { sendKeyChar('\n') }) // runs Send/Search when the field asks for it
        render()
        return root
    }

    private fun toggle() = if (session == null) startRecording() else stopRecording()

    private fun startRecording() {
        if (session != null) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            show("Allow the microphone, then come back")
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.REQUEST_MIC, true))
            return
        }
        val speechModel = model ?: return if (loading) show("Model still loading…") else loadModel()
        if (currentInputConnection == null) return show("Tap a text field first")

        val info = currentInputEditorInfo
        val policy = FieldPolicy.of(info?.inputType ?: 0, info?.imeOptions ?: 0)
        lateinit var created: RecordingSession
        created = RecordingSession({ AndroidMic() }, { VoskTranscriber(speechModel) },
            object : RecordingSession.Listener {
                override fun onStarted() {
                    if (session === created) show("● Recording")
                }
                override fun onPartial(json: String) {
                    val partial = voskText(json, "partial")
                    if (session === created && !policy.secret && partial.isNotEmpty()) show("● " + partial.takeLast(80))
                }
                override fun onResult(json: String) = insert(voskText(json), policy)
                override fun onStopped(error: String?, silenceTimeout: Boolean) {
                    live.remove(created)
                    if (session === created) {
                        session = null
                        render()
                    } else if (session != null) return
                    show(when {
                        error != null -> "Mic error: $error. Tap Mic to retry"
                        silenceTimeout -> "Stopped after 2 minutes of silence"
                        paused -> "Paused (microphone off)"
                        else -> IDLE
                    })
                }
            }, { block -> main.post { block() } })

        paused = false
        session = created
        live.add(created)
        show("Starting…")
        created.start(lastWorker)
        lastWorker = created.worker
        render()
    }

    /** Releases the microphone; words already heard are still inserted. */
    private fun stopRecording() {
        val current = session ?: return
        session = null
        current.stop()
        show(if (paused) "Paused (microphone off)" else IDLE)
        render()
    }

    private fun pause() {
        if (session != null) {
            paused = true
            stopRecording()
        } else if (paused) startRecording()
    }

    /** Drops any pending audio so it can never land in a different field. */
    private fun cancelRecording() {
        live.forEach { it.cancel() }
        live.clear()
        session = null
        paused = false
        if (model != null) show(IDLE)
        render()
    }

    private fun insert(text: String, policy: FieldPolicy) {
        val connection = currentInputConnection ?: return
        val prefs = prefs()
        connection.beginBatchEdit()
        dictation.insert(text, Target(connection), policy,
            prefs.getString("dict", "")!!, prefs.getString("snips", "")!!)
        connection.endBatchEdit()
    }

    private fun undo() {
        val connection = currentInputConnection ?: return
        connection.beginBatchEdit()
        val undone = dictation.undo(Target(connection))
        connection.endBatchEdit()
        if (!undone) show("Nothing to undo at the cursor")
    }

    private class Target(private val c: InputConnection) : TextTarget {
        override fun before(n: Int) = c.getTextBeforeCursor(n, 0)?.toString().orEmpty()
        override fun after(n: Int) = c.getTextAfterCursor(n, 0)?.toString().orEmpty()
        override fun selected() = c.getSelectedText(0)?.toString().orEmpty()
        override fun commit(text: String) { c.commitText(text, 1) }
        override fun deleteBefore(n: Int) { c.deleteSurroundingText(n, 0) }
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        val next = "${info?.packageName}/${info?.fieldId}/${FieldPolicy.of(info?.inputType ?: 0, info?.imeOptions ?: 0)}"
        if (!restarting || next != field) {
            cancelRecording()
            dictation.reset()
        }
        field = next
    }

    override fun onFinishInput() {
        cancelRecording()
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        cancelRecording()
        super.onFinishInputView(finishingInput)
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onDestroy() {
        destroyed = true
        cancelRecording()
        lastWorker?.join(1000)
        model?.close()
        model = null
        super.onDestroy()
    }

    private companion object {
        const val IDLE = "Tap Mic to dictate"
    }
}
