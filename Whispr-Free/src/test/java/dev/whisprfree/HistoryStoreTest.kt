package dev.whisprfree

import org.junit.Assert.*
import org.junit.Test

class MapStore : KeyValue {
    val map = mutableMapOf<String, String>()
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
}

class HistoryStoreTest {
    private val store = MapStore()
    private var clock = 0L
    private fun history() = HistoryStore(store) { ++clock }
    private fun texts() = history().all().map { it.text }

    @Test fun persistsNewestFirstWithAwkwardCharacters() {
        history().add("line one\nline two\ttab \\n literal")
        history().add("---\nsecond")
        assertEquals(listOf("---\nsecond", "line one\nline two\ttab \\n literal"), texts())
    }

    @Test fun search() {
        history().add("Buy Milk")
        history().add("call Ada")
        assertEquals(listOf("Buy Milk"), history().search(" milk ").map { it.text })
        assertEquals(2, history().search("").size)
        assertTrue(history().search("zebra").isEmpty())
    }

    @Test fun updateDeleteAndClear() {
        history().add("a"); history().add("b"); history().add("c")
        val b = history().all()[1]
        history().update(b.id, "B")
        assertEquals(listOf("c", "B", "a"), texts())
        history().delete(b.id)
        assertEquals(listOf("c", "a"), texts())
        history().clear()
        assertTrue(texts().isEmpty())
        assertTrue(store.map.isEmpty())
    }

    @Test fun migratesVersionOneBlobOnce() {
        store.map["history"] = "newest\n---\nmulti\nline\n---\noldest\n---\n"
        assertEquals(listOf("newest", "multi\nline", "oldest"), texts())
        assertNull(store.map["history"])
        history().add("after")
        assertEquals(listOf("after", "newest", "multi\nline", "oldest"), texts())
        assertEquals(4, history().all().map { it.id }.toSet().size)
    }

    @Test fun export() {
        history().add("first"); history().add("second")
        assertEquals("[t2]\nsecond\n\n[t1]\nfirst", history().export { "t$it" })
    }

    @Test fun capsSizeByDroppingOldest() {
        repeat(HistoryStore.MAX_ENTRIES + 5) { history().add("entry $it") }
        assertEquals(HistoryStore.MAX_ENTRIES, texts().size)
        assertEquals("entry ${HistoryStore.MAX_ENTRIES + 4}", texts().first())
    }
}
