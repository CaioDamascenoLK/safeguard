package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocklistParserTest {
    @Test fun parsesHostsAndAdblockFormats() {
        val lines = sequenceOf(
            "# comentário",
            "",
            "0.0.0.0 a.com",
            "127.0.0.1 b.com # c",
            "||c.com^",
            "0.0.0.0 0.0.0.0",
            "127.0.0.1 localhost",
            "localhost",
            "!adblock comment",
            "@@||allowed.com^",
            "||wild*.com^",
            "D.com",
        )
        assertEquals(setOf("a.com", "b.com", "c.com", "d.com"), BlocklistParser.parse(lines))
    }

    @Test fun parsesLargeListQuickly() {
        val lines = (0 until 150_000).asSequence().map { "0.0.0.0 host$it.ads.example.com" }
        val start = System.currentTimeMillis()
        val set = BlocklistParser.parse(lines)
        val ms = System.currentTimeMillis() - start
        assertEquals(150_000, set.size)
        assertTrue("levou ${ms}ms", ms < 2000)
    }
}
