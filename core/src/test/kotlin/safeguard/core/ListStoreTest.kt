package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ListStoreTest {
    private val dir = Files.createTempDirectory("sg").toFile()
    private val url = "https://example.com/hosts"

    @Test fun savesAndLoads() {
        val store = ListStore(dir)
        assertTrue(store.save(url, "0.0.0.0 a.com\n0.0.0.0 b.com\n"))
        assertEquals(setOf("a.com", "b.com"), ListStore(dir).load(url))
    }

    @Test fun emptyOrHtmlBodyDoesNotOverwrite() {
        val store = ListStore(dir)
        store.save(url, "0.0.0.0 a.com\n")
        assertFalse(store.save(url, ""))
        assertFalse(store.save(url, "<html><body>erro 500</body></html>"))
        assertEquals(setOf("a.com"), store.load(url))
    }

    @Test fun loadOfUnknownUrlIsNull() {
        assertNull(ListStore(dir).load("https://nada.example/"))
    }

    @Test fun loadAllUsesFallbackWhenNothingSaved() {
        assertEquals(setOf("f.com"), ListStore(dir).loadAll(listOf(url), setOf("f.com")))
    }

    @Test fun loadAllMergesSavedLists() {
        val store = ListStore(dir)
        store.save(url, "0.0.0.0 a.com\n")
        store.save("https://x/2", "||b.com^\n")
        assertEquals(setOf("a.com", "b.com"), store.loadAll(listOf(url, "https://x/2", "https://x/3"), setOf("f.com")))
    }

    @Test fun userRulesPersist() {
        val r = UserRules(dir)
        r.allow("Good.com")
        r.block("bad.com")
        val r2 = UserRules(dir)
        assertEquals(setOf("good.com"), r2.allowed)
        assertEquals(setOf("bad.com"), r2.blocked)
        r2.allow("bad.com")
        assertEquals(emptySet<String>(), UserRules(dir).blocked)
        assertEquals(setOf("good.com", "bad.com"), UserRules(dir).allowed)
        r2.remove("good.com")
        assertEquals(setOf("bad.com"), UserRules(dir).allowed)
    }

    @Test fun loadAllWithNoListsEnabledIsEmptyNotFallback() {
        assertEquals(emptySet<String>(), ListStore(dir).loadAll(emptyList(), setOf("f.com")))
    }

    @Test fun saveStreamParsesWithoutBuildingString() {
        val store = ListStore(dir)
        assertTrue(store.saveStream(url, "0.0.0.0 a.com\n||b.com^\n".byteInputStream()))
        assertFalse(store.saveStream(url, "<html></html>".byteInputStream()))
        assertEquals(setOf("a.com", "b.com"), store.load(url))
    }

    @Test fun hasTellsIfAListWasDownloaded() {
        val store = ListStore(dir)
        assertFalse(store.has(url))
        store.save(url, "0.0.0.0 a.com\n")
        assertTrue(store.has(url))
    }
}
