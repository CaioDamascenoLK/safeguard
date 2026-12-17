package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogTest {
    @Test fun parsesListsExtrasAndAllows() {
        val c = Catalog.parse("""
            # catálogo
            list|stevenblack|StevenBlack|https://a/hosts|on
            list|tif|HaGeZi TIF Mini|https://b/tif.txt|off
            extra|https://c/extra.txt
            allow|https://c/allow.txt
            lixo|ignorado
        """.trimIndent())!!
        assertEquals(listOf("stevenblack", "tif"), c.lists.map { it.id })
        assertEquals(listOf(true, false), c.lists.map { it.defaultOn })
        assertEquals("HaGeZi TIF Mini", c.lists[1].name)
        assertEquals(listOf("https://c/extra.txt"), c.extraUrls)
        assertEquals(listOf("https://c/allow.txt"), c.allowUrls)
    }

    @Test fun catalogWithoutListsIsRejected() {
        assertNull(Catalog.parse("<html>erro</html>"))
        assertNull(Catalog.parse("list|a|A|nao-e-url|on"))
    }
}
