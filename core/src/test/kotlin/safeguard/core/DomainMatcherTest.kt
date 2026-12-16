package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainMatcherTest {
    @Test fun blocksExactDomainIgnoringCaseAndTrailingDot() {
        val m = DomainMatcher(setOf("example.com"), emptySet())
        assertTrue(m.isBlocked("ADS.Example.com."))
    }

    @Test fun blocksSubdomainOfBlockedDomain() {
        val m = DomainMatcher(setOf("ads.x.com"), emptySet())
        assertTrue(m.isBlocked("sub.ads.x.com"))
    }

    @Test fun doesNotBlockParentOfBlockedDomain() {
        val m = DomainMatcher(setOf("ads.x.com"), emptySet())
        assertFalse(m.isBlocked("x.com"))
    }

    @Test fun allowedWinsOverBlocked() {
        val m = DomainMatcher(setOf("ads.x.com"), setOf("good.ads.x.com"))
        assertFalse(m.isBlocked("good.ads.x.com"))
        assertFalse(m.isBlocked("a.good.ads.x.com"))
        assertTrue(m.isBlocked("bad.ads.x.com"))
    }

    @Test fun emptyOrBlankDomainIsNotBlocked() {
        val m = DomainMatcher(setOf("x.com"), emptySet())
        assertFalse(m.isBlocked(""))
        assertFalse(m.isBlocked("."))
    }

    @Test fun normalizeLowercasesAndStripsDot() {
        assertEquals("a.b.com", normalizeDomain(" A.B.Com. "))
    }
}
