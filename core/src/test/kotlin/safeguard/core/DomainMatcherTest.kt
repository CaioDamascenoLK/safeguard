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

    @Test fun userBlockOfSubdomainBeatsBroaderAllow() {
        val m = DomainMatcher(emptySet(), setOf("example.com"), userBlocked = setOf("ads.example.com"))
        assertTrue(m.isBlocked("ads.example.com"))
        assertTrue(m.isBlocked("x.ads.example.com"))
        assertFalse(m.isBlocked("www.example.com"))
    }

    @Test fun moreSpecificAllowBeatsUserBlock() {
        val m = DomainMatcher(emptySet(), setOf("good.ads.x.com"), userBlocked = setOf("ads.x.com"))
        assertFalse(m.isBlocked("good.ads.x.com"))
        assertTrue(m.isBlocked("bad.ads.x.com"))
    }

    @Test fun ofNormalizedMatchesLikeNormalConstructor() {
        val set = hashSetOf("ads.x.com")
        val m = DomainMatcher.ofNormalized(set, setOf("good.ads.x.com"), emptySet())
        assertTrue(m.isBlocked("A.ADS.X.COM."))
        assertFalse(m.isBlocked("good.ads.x.com"))
    }

    @Test fun learnedBlocksLikeLists() {
        val m = DomainMatcher.ofNormalized(emptySet(), emptySet(), emptySet(), learned = setOf("ads.new.io"))
        assertTrue(m.isBlocked("x.ads.new.io"))
    }

    @Test fun exceptionsBeatListsAndLearnedButNotUserBlock() {
        val m = DomainMatcher.ofNormalized(setOf("cdn.site.com"), emptySet(), setOf("evil.site.com"),
            learned = setOf("img.site.com"), exceptions = setOf("site.com"))
        assertFalse(m.isBlocked("cdn.site.com"))
        assertFalse(m.isBlocked("img.site.com"))
        assertTrue(m.isBlocked("evil.site.com"))
    }

    @Test fun decideTellsWhyADomainWasBlockedOrAllowed() {
        val m = DomainMatcher.ofNormalized(setOf("list.com"), setOf("mine.com"), setOf("user.com"),
            learned = setOf("learned.io"), exceptions = setOf("exc.com"))
        assertEquals(DomainMatcher.Verdict.BLOCK_LIST, m.decide("a.list.com"))
        assertEquals(DomainMatcher.Verdict.BLOCK_LEARNED, m.decide("a.learned.io"))
        assertEquals(DomainMatcher.Verdict.BLOCK_USER, m.decide("user.com"))
        assertEquals(DomainMatcher.Verdict.ALLOW_USER, m.decide("mine.com"))
        assertEquals(DomainMatcher.Verdict.ALLOW_EXCEPTION, m.decide("exc.com"))
        assertEquals(DomainMatcher.Verdict.ALLOW, m.decide("other.org"))
    }
}
