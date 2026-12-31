package dev.whisprfree

/** Pure, rule-based cleanup of recognised speech. No Android APIs. */
object TextCleaner {
    /** [verbatim] marks a snippet expansion, which must not be re-capitalised. */
    data class Result(val text: String, val verbatim: Boolean = false)

    private val fillers = Regex("(?<![\\w'-])(um+|uh+|erm|hmm+)(?![\\w'-])|\\[unk\\]", RegexOption.IGNORE_CASE)
    private val scratch = Regex("\\bscratch that\\b", RegexOption.IGNORE_CASE)
    private val repeats = Regex("\\b(i|the|a|to|and|we)( \\1\\b)+", RegexOption.IGNORE_CASE)

    private val marks = mapOf(
        "new paragraph" to "\n\n", "new line" to "\n", "question mark" to "?",
        "exclamation mark" to "!", "exclamation point" to "!", "full stop" to ".", "period" to ".",
        "semicolon" to ";", "colon" to ":", "comma" to ",",
        "open quote" to "\"", "close quote" to "\"", "open parenthesis" to "(", "close parenthesis" to ")")
    private val command = Regex("( ?)\\b(literal )?(${marks.keys.joinToString("|")})\\b", RegexOption.IGNORE_CASE)

    /** Placeholder after an opening mark: swallow the following space. */
    private const val JOIN = "\u0001"

    /** "a=b" lines into pairs. Lines without a key are ignored. */
    fun pairs(s: String) = s.lines().mapNotNull {
        val i = it.indexOf('=')
        val key = if (i < 1) "" else it.take(i).trim()
        if (key.isEmpty()) null else key to it.drop(i + 1).trim().replace("\\n", "\n")
    }

    /** If the utterance starts with "scratch that", returns what follows it; otherwise null. */
    fun afterLeadingScratch(raw: String): String? {
        val t = raw.trim()
        val m = scratch.find(t) ?: return null
        return if (m.range.first == 0) t.substring(m.range.last + 1).trim() else null
    }

    fun clean(raw: String, dictionary: String = "", snippets: String = ""): String =
        process(raw, dictionary, snippets).text

    fun process(raw: String, dictionary: String = "", snippets: String = ""): Result {
        var t = raw.trim()
        scratch.findAll(t).lastOrNull()?.let { t = t.substring(it.range.last + 1) }
        t = t.replace(fillers, "").replace(Regex("[ \t]{2,}"), " ").trim()
        pairs(snippets).firstOrNull { it.first.equals(t, true) }?.let { return Result(it.second, true) }
        t = t.replace(repeats, "$1")
        t = command.replace(t) { m ->
            val (lead, literal, word) = m.destructured
            val key = word.lowercase()
            val mark = marks.getValue(key)
            when {
                literal.isNotEmpty() -> "$lead$word"
                key.startsWith("open") -> "$lead$mark$JOIN"
                else -> mark // attaches to the word before it
            }
        }
        t = t.replace(Regex("$JOIN ?"), "").replace(Regex(" {2,}"), " ").replace(Regex("\n +"), "\n").trim(' ')
        t = t.replace(Regex("\\bi\\b"), "I")
        t = t.replace(Regex("([.?!][\")]?\\s+|\n)(\\p{Ll})")) { it.groupValues[1] + it.groupValues[2].uppercase() }
        // Longest first, so "new york city" wins over "new york".
        for ((from, to) in pairs(dictionary).sortedByDescending { it.first.length }) {
            val pattern = "(?<![\\p{L}\\p{N}])${Regex.escape(from)}(?![\\p{L}\\p{N}])"
            t = t.replace(Regex(pattern, RegexOption.IGNORE_CASE), Regex.escapeReplacement(to))
        }
        return Result(t)
    }

    /** Spacing and capitalisation based on the text around the cursor. */
    fun fit(text: String, before: String, after: String = "", capitalize: Boolean = true): String {
        if (text.isEmpty()) return text
        val prev = before.trimEnd(' ', '\t')
        val core = prev.trimEnd('"', '\'', ')', ']', '\u201D', '\u2019')
        val start = core.isEmpty() || prev.last() == '\n' || core.last() in ".?!\n"

        var t = text
        val at = if (t.first() == '"' || t.first() == '(') 1 else 0
        if (capitalize && start && at < t.length && t[at].isLowerCase()) {
            val word = t.substring(at).takeWhile { !it.isWhitespace() }
            // Leave "iPhone", "eBay" and similar dictionary spellings alone.
            if (word.none { it.isUpperCase() }) t = t.substring(0, at) + t[at].uppercaseChar() + t.substring(at + 1)
        }

        val insideQuote = before.count { it == '"' } % 2 == 1
        val space = before.isNotEmpty() && !before.last().isWhitespace() &&
            t.first() !in ".,?!:;)\n" && before.last() !in "([{/@#_-\u201C" &&
            !(insideQuote && (before.last() == '"' || t == "\""))
        if (space) t = " $t"
        if (after.isNotEmpty() && after.first().isLetterOrDigit() && !t.last().isWhitespace() && t.last() !in "([{\"")
            t = "$t "
        return t
    }
}
