package dev.whisprfree

/** String storage; SharedPreferences on the device, a map in tests. */
interface KeyValue {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

/** Dictation history, newest first. One "id<TAB>time<TAB>text" line per entry. */
class HistoryStore(private val store: KeyValue, private val now: () -> Long = System::currentTimeMillis) {
    data class Entry(val id: Long, val time: Long, val text: String)

    fun all(): List<Entry> {
        migrate()
        return store.get(KEY).orEmpty().split('\n').mapNotNull {
            val parts = it.split('\t', limit = 3)
            val id = parts.getOrNull(0)?.toLongOrNull()
            val time = parts.getOrNull(1)?.toLongOrNull()
            if (id == null || time == null || parts.size < 3) null else Entry(id, time, unescape(parts[2]))
        }
    }

    fun search(query: String) = all().filter { it.text.contains(query.trim(), ignoreCase = true) }

    fun add(text: String) {
        if (text.isBlank()) return
        val old = all()
        val id = (old.maxOfOrNull { it.id } ?: 0) + 1
        save(listOf(Entry(id, now(), text)) + old)
    }

    fun update(id: Long, text: String) =
        if (text.isBlank()) delete(id) else save(all().map { if (it.id == id) it.copy(text = text) else it })

    fun delete(id: Long) = save(all().filterNot { it.id == id })

    fun clear() {
        store.put(LEGACY, null)
        store.put(KEY, null)
    }

    /** Plain text for sharing or saving; [format] renders a timestamp. */
    fun export(format: (Long) -> String): String = all().joinToString("\n\n") {
        if (it.time > 0) "[${format(it.time)}]\n${it.text}" else it.text
    }

    private fun save(entries: List<Entry>) {
        var size = 0
        val kept = entries.take(MAX_ENTRIES).takeWhile { size += it.text.length; size <= MAX_CHARS }
        store.put(KEY, kept.joinToString("\n") { "${it.id}\t${it.time}\t${escape(it.text)}" }.ifEmpty { null })
    }

    /** v0.1 kept one editable blob separated by "---" lines. */
    private fun migrate() {
        val old = store.get(LEGACY) ?: return
        val entries = old.split("\n---\n").map { it.removeSuffix("\n---").trim() }.filter { it.isNotEmpty() }
        if (store.get(KEY) == null) save(entries.mapIndexed { i, text -> Entry((entries.size - i).toLong(), 0, text) })
        store.put(LEGACY, null)
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")

    private fun unescape(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            var c = s[i++]
            if (c == '\\' && i < s.length) c = when (val e = s[i++]) { 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; else -> e }
            out.append(c)
        }
        return out.toString()
    }

    companion object {
        const val KEY = "history_v2"
        const val LEGACY = "history"
        const val MAX_ENTRIES = 500
        const val MAX_CHARS = 200_000
    }
}
