package dev.whisprfree

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.*
import org.junit.Test

private class FakeEditor(var text: String = "", var start: Int = text.length, var end: Int = start) : TextTarget {
    override fun before(n: Int) = text.substring(maxOf(0, start - n), start)
    override fun after(n: Int) = text.substring(end, minOf(text.length, end + n))
    override fun selected() = text.substring(start, end)
    override fun commit(text: String) {
        this.text = this.text.substring(0, start) + text + this.text.substring(end)
        start += text.length
        end = start
    }
    override fun deleteBefore(n: Int) {
        text = text.removeRange(start - n, start)
        start -= n
        end = start
    }
}

class DictationTest {
    private val history = HistoryStore(MapStore())
    private val dictation = Dictation(history)
    private val plain = FieldPolicy()

    private fun type(field: Int, variation: Int = 0, options: Int = 0) = FieldPolicy.of(field or variation, options)
    private fun texts() = history.all().map { it.text }

    @Test fun spacingAcrossUtterances() {
        val editor = FakeEditor()
        dictation.insert("hello world period", editor, plain)
        dictation.insert("next one", editor, plain)
        assertEquals("Hello world. Next one", editor.text)
    }

    @Test fun insertsInTheMiddle() {
        val editor = FakeEditor("the dog", 3)
        dictation.insert("big", editor, plain)
        assertEquals("the big dog", editor.text)
    }

    @Test fun multiStepUndo() {
        val editor = FakeEditor()
        dictation.insert("one", editor, plain)
        dictation.insert("two", editor, plain)
        assertTrue(dictation.undo(editor))
        assertEquals("One", editor.text)
        assertTrue(dictation.undo(editor))
        assertEquals("", editor.text)
        assertFalse(dictation.undo(editor))
    }

    @Test fun undoRefusesWhenCursorMovedThenWorksWhenBack() {
        val editor = FakeEditor()
        dictation.insert("one two", editor, plain)
        editor.start = 2; editor.end = 2
        assertFalse(dictation.undo(editor))
        assertEquals("One two", editor.text)
        editor.start = 7; editor.end = 7
        assertTrue(dictation.undo(editor))
    }

    @Test fun undoRestoresReplacedSelection() {
        val editor = FakeEditor("buy red shoes", 4, 7)
        dictation.insert("blue", editor, plain)
        assertEquals("buy blue shoes", editor.text)
        assertTrue(dictation.undo(editor))
        assertEquals("buy red shoes", editor.text)
    }

    @Test fun scratchThatReplacesPreviousUtterance() {
        val editor = FakeEditor()
        dictation.insert("meet at four", editor, plain)
        dictation.insert("scratch that meet at five", editor, plain)
        assertEquals("Meet at five", editor.text)
        dictation.insert("scratch that", editor, plain)
        assertEquals("", editor.text)
    }

    @Test fun snippetIsInsertedVerbatim() {
        val editor = FakeEditor()
        dictation.insert("my email", editor, plain, snippets = "my email=ada@example.com")
        assertEquals("ada@example.com", editor.text)
    }

    @Test fun passwordFieldsAreRawAndNeverStored() {
        val secrets = listOf(
            type(InputType.TYPE_CLASS_TEXT, InputType.TYPE_TEXT_VARIATION_PASSWORD),
            type(InputType.TYPE_CLASS_TEXT, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD),
            type(InputType.TYPE_CLASS_TEXT, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD),
            type(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        for (policy in secrets) {
            assertTrue(policy.secret)
            val editor = FakeEditor()
            dictation.insert("hunter period", editor, policy, "hunter=Hunter")
            assertEquals("hunter period", editor.text)
            assertTrue(dictation.undo(editor))
        }
        assertTrue(texts().isEmpty())
    }

    @Test fun numberPhoneAndIncognitoFieldsAreNotStored() {
        for (policy in listOf(type(InputType.TYPE_CLASS_NUMBER), type(InputType.TYPE_CLASS_PHONE),
                type(InputType.TYPE_CLASS_TEXT, options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))) {
            dictation.insert("four two", FakeEditor(), policy)
        }
        assertTrue(texts().isEmpty())
        dictation.insert("remember me", FakeEditor(), type(InputType.TYPE_CLASS_TEXT))
        assertEquals(listOf("remember me"), texts())
    }

    @Test fun emailFieldsAreNotCapitalised() {
        val editor = FakeEditor()
        dictation.insert("ada", editor, type(InputType.TYPE_CLASS_TEXT, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertEquals("ada", editor.text)
    }
}
