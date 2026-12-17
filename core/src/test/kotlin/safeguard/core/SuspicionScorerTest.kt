package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SuspicionScorerTest {
    private val s = SuspicionScorer()

    @Test fun adKeywordAloneIsSuggestionLevel() {
        val n = s.score("ads.newnetwork.io", blockedSiblings = 0, appAdHeavy = false, appTokens = emptySet())
        assertTrue("nota $n", n in 40..69)
    }

    @Test fun keywordPlusBlockedSiblingsIsAutoLevel() {
        assertTrue(s.score("ads.newnetwork.io", blockedSiblings = 3, appAdHeavy = false, appTokens = emptySet()) >= 70)
    }

    @Test fun twoKeywordsAndAdHeavyAppIsAutoLevel() {
        assertTrue(s.score("track-pixel.shopsdk.com", 0, appAdHeavy = true, appTokens = emptySet()) >= 70)
    }

    @Test fun wordsThatOnlyStartWithAdDoNotCount() {
        assertEquals(0, s.score("admin.adobe.com", 0, false, emptySet()))
        assertEquals(0, s.score("address.example.com", 0, false, emptySet()))
    }

    @Test fun firstPartyDomainOfTheAppIsNotSuspicious() {
        assertEquals(0, s.score("analytics.nubank.com.br", 0, false, setOf("nubank")))
        assertEquals(0, s.score("api.nubank.com.br", 0, false, setOf("nubank")))
    }

    @Test fun safeWordsLowerTheScore() {
        assertTrue(s.score("img.ads.x.com", 0, false, emptySet()) < 40)
    }

    @Test fun plainDomainIsZero() {
        assertEquals(0, s.score("www.wikipedia.org", 0, false, emptySet()))
    }

    @Test fun baseDomainHandlesBrazilianSuffixes() {
        assertEquals("nubank.com.br", Domains.base("api.prod.nubank.com.br"))
        assertEquals("example.com", Domains.base("a.b.example.com"))
        assertEquals("example.co.uk", Domains.base("x.example.co.uk"))
        assertEquals("localhost", Domains.base("localhost"))
    }

    @Test fun appTokensComeFromLabelAndPackage() {
        assertEquals(setOf("nubank"), Domains.appTokens("Nubank", "com.nu.production"))
        assertEquals(setOf("subway", "surfers", "kiloo", "subwaysurf"), Domains.appTokens("Subway Surfers", "com.kiloo.subwaysurf"))
    }
}
