package dev.whisprfree

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** The few editor operations dictation needs; implemented over InputConnection. */
interface TextTarget {
    fun before(n: Int): String
    fun after(n: Int): String
    fun selected(): String
    fun commit(text: String)
    fun deleteBefore(n: Int)
}

/** What may be done with text dictated into a particular field. */
data class FieldPolicy(
    /** Password field: insert exactly what was heard, never store or preview it. */
    val secret: Boolean = false,
    /** Email or web address: no automatic capitals. */
    val literal: Boolean = false,
    /** Whether dictation may be saved to history. */
    val record: Boolean = true,
) {
    companion object {
        fun of(inputType: Int, imeOptions: Int = 0): FieldPolicy {
            val cls = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            val textSecret = cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            val pin = cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            val literal = cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_URI)
            val secret = textSecret || pin
            // Numeric and phone fields often hold codes; incognito fields ask not to be remembered.
            val record = !secret && cls != InputType.TYPE_CLASS_NUMBER && cls != InputType.TYPE_CLASS_PHONE &&
                imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
            return FieldPolicy(secret, literal, record)
        }
    }
}

/** Turns recognised utterances into edits, with multi-step undo. */
class Dictation(private val history: HistoryStore) {
    private class Edit(val inserted: String, val replaced: String)
    private val edits = ArrayDeque<Edit>()

    fun reset() = edits.clear()

    fun insert(raw: String, target: TextTarget, policy: FieldPolicy, dictionary: String = "", snippets: String = "") {
        var spoken = raw.trim()
        TextCleaner.afterLeadingScratch(spoken)?.let {
            undo(target)
            spoken = it
        }
        if (spoken.isEmpty()) return
        val result = if (policy.secret) TextCleaner.Result(spoken, true)
            else TextCleaner.process(spoken, dictionary, snippets)
        if (result.text.isEmpty()) return

        val replaced = target.selected()
        val fitted = if (policy.secret) result.text else TextCleaner.fit(result.text, target.before(200), target.after(1),
            capitalize = !result.verbatim && !policy.literal)
        target.commit(fitted)
        // Never keep a copy of a password, even in memory for undo.
        edits.addLast(Edit(fitted, if (policy.secret) "" else replaced))
        if (edits.size > 50) edits.removeFirst()
        if (policy.record && !policy.secret) history.add(result.text)
    }

    /** Removes the latest dictated text, but only if it is still right before the cursor. */
    fun undo(target: TextTarget): Boolean {
        val edit = edits.lastOrNull() ?: return false
        if (target.selected().isNotEmpty() || target.before(edit.inserted.length) != edit.inserted) return false
        target.deleteBefore(edit.inserted.length)
        if (edit.replaced.isNotEmpty()) target.commit(edit.replaced)
        edits.removeLast()
        return true
    }
}
