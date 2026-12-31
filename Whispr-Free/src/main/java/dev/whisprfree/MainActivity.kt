package dev.whisprfree

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

class MainActivity : Activity() {
    private lateinit var history: HistoryStore
    private lateinit var micButton: Button
    private lateinit var query: EditText
    private lateinit var results: LinearLayout
    // SharedPreferences only holds listeners weakly, so keep a reference.
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == HistoryStore.KEY) showHistory()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        history = HistoryStore(PrefsStore(prefs()))
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun label(text: String) = box.addView(TextView(this).apply { this.text = text; setPadding(0, pad, 0, 0) })
        fun button(text: String, action: () -> Unit) = Button(this).also {
            it.text = text
            it.setOnClickListener { action() }
            box.addView(it)
        }
        fun field(hint: String, lines: Int) = EditText(this).also {
            it.hint = hint
            it.minLines = lines
            box.addView(it)
        }

        micButton = button("1. Allow microphone") { askForMic() }
        button("2. Enable keyboard") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        button("3. Switch keyboard") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        field("Try dictation here", 2)

        for ((key, title) in listOf("dict" to "Dictionary (one per line: heard=written)",
                "snips" to "Snippets (one per line: phrase=expansion)")) {
            label(title)
            field(title, 3).apply {
                setText(prefs().getString(key, ""))
                onChange { prefs().edit().putString(key, it).apply() }
            }
        }

        label("History (tap an entry to copy, edit or delete)")
        query = field("Search history", 1)
        query.onChange { showHistory() }
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(results)
        button("Export history to file") { exportToFile() }
        button("Share history") {
            val text = exportText()
            if (text.isEmpty()) toast("No history") else startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share history"))
        }
        button("Delete all history") {
            confirm("Delete all history?") { history.clear(); showHistory() }
        }

        val scroll = ScrollView(this).apply { addView(box) }
        // Android 15 is edge-to-edge: keep content clear of system bars and the keyboard.
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or
                    WindowInsets.Type.displayCutout())
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(scroll)
        if (state == null && intent.getBooleanExtra(REQUEST_MIC, false)) askForMic()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(REQUEST_MIC, false)) askForMic()
    }

    override fun onResume() {
        super.onResume()
        prefs().registerOnSharedPreferenceChangeListener(changed)
        showMicState()
        showHistory()
    }

    override fun onPause() {
        prefs().unregisterOnSharedPreferenceChangeListener(changed)
        super.onPause()
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun askForMic() {
        if (hasMic()) toast("Microphone already allowed")
        else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    private fun showMicState() {
        micButton.text = if (hasMic()) "1. Microphone allowed ✓" else "1. Allow microphone"
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, grants: IntArray) {
        showMicState()
        // After repeated refusals Android stops showing the prompt; offer the settings page.
        if (grants.firstOrNull() == PackageManager.PERMISSION_DENIED &&
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            confirm("Microphone access is blocked. Open app settings to allow it?") {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
        }
    }

    private fun format(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))

    private fun exportText() = history.export(::format)

    private fun showHistory() {
        // Search first: reading may migrate old data, which re-enters this method.
        val hits = history.search(query.text.toString())
        results.removeAllViews()
        val pad = (8 * resources.displayMetrics.density).toInt()
        fun line(text: String) = TextView(this).also {
            it.text = text
            it.setPadding(0, pad, 0, pad)
            results.addView(it)
        }
        if (hits.isEmpty()) line(if (query.text.isEmpty()) "No history yet" else "No matches")
        for (entry in hits.take(SHOWN)) {
            val date = if (entry.time > 0) format(entry.time) + "\n" else ""
            line(date + entry.text).setOnClickListener { actions(entry) }
        }
        if (hits.size > SHOWN) line("${hits.size - SHOWN} older entries not shown. Search to narrow the list.")
    }

    private fun actions(entry: HistoryStore.Entry) {
        AlertDialog.Builder(this).setItems(arrayOf("Copy", "Edit", "Delete")) { _, which ->
            when (which) {
                0 -> {
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Dictation", entry.text))
                    toast("Copied")
                }
                1 -> {
                    val input = EditText(this).apply { setText(entry.text) }
                    AlertDialog.Builder(this).setView(input).setNegativeButton("Cancel", null)
                        .setPositiveButton("Save") { _, _ -> history.update(entry.id, input.text.toString()); showHistory() }
                        .show()
                }
                2 -> confirm("Delete this entry?") { history.delete(entry.id); showHistory() }
            }
        }.show()
    }

    private fun exportToFile() {
        if (history.all().isEmpty()) return toast("No history")
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "whispr-history.txt")
        runCatching { startActivityForResult(intent, EXPORT) }.onFailure { toast("No file app available") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode != EXPORT || resultCode != RESULT_OK || uri == null) return
        runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(exportText().toByteArray()) }
        }.onSuccess { toast("History exported") }.onFailure { toast("Export failed: ${it.message}") }
    }

    private fun confirm(message: String, action: () -> Unit) {
        AlertDialog.Builder(this).setMessage(message).setNegativeButton("Cancel", null)
            .setPositiveButton("OK") { _, _ -> action() }.show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun EditText.onChange(action: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable) = action(s.toString())
    })

    companion object {
        const val REQUEST_MIC = "request_mic"
        private const val EXPORT = 2
        private const val SHOWN = 100
    }
}
