package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnerTest {
    private val app = 10100
    private val none = emptySet<String>()

    private fun blockSiblings(l: Learner, base: String, n: Int) {
        for (i in 0 until n) l.observe("x$i.$base", app, blocked = true, timeMs = 1000L + i, appTokens = none)
    }

    @Test fun highScoreIsLearnedAutomatically() {
        val l = Learner()
        blockSiblings(l, "newnetwork.io", 3)
        assertTrue(l.observe("ads.newnetwork.io", app, blocked = false, timeMs = 5000, appTokens = none))
        assertEquals(setOf("ads.newnetwork.io"), l.learnedDomains())
        assertEquals(Learner.Kind.LEARNED, l.items().first { it.domain == "ads.newnetwork.io" }.kind)
    }

    @Test fun mediumScoreBecomesSuggestionOnly() {
        val l = Learner()
        assertFalse(l.observe("ads.newnetwork.io", app, false, 5000, none))
        assertEquals(emptySet<String>(), l.learnedDomains())
        assertEquals(Learner.Kind.SUGGEST_BLOCK, l.items().single().kind)
    }

    @Test fun learnedBlockIsRevertedWhenAppKeepsRetrying() {
        val l = Learner()
        blockSiblings(l, "newnetwork.io", 3)
        l.observe("ads.newnetwork.io", app, false, 5000, none)
        var changed = false
        for (i in 0 until 4) changed = l.observe("ads.newnetwork.io", app, true, 10_000L + i * 3000, none) || changed
        assertTrue(changed)
        assertEquals(emptySet<String>(), l.learnedDomains())
        assertEquals(Learner.Kind.REVERTED, l.items().first { it.domain == "ads.newnetwork.io" }.kind)
        // revertido nunca volta a ser aprendido sozinho
        assertFalse(l.observe("ads.newnetwork.io", app, false, 99_000, none))
        assertEquals(emptySet<String>(), l.learnedDomains())
    }

    @Test fun slowRetriesDoNotRevert() {
        val l = Learner()
        blockSiblings(l, "newnetwork.io", 3)
        l.observe("ads.newnetwork.io", app, false, 5000, none)
        for (i in 0 until 5) l.observe("ads.newnetwork.io", app, true, 10_000L + i * 30_000, none)
        assertEquals(setOf("ads.newnetwork.io"), l.learnedDomains())
    }

    @Test fun listBlockOfFirstPartyDomainSuggestsAllow() {
        val l = Learner()
        l.observe("telemetry.nubank.com.br", app, blocked = true, timeMs = 1000, appTokens = setOf("nubank"))
        assertEquals(Learner.Kind.SUGGEST_ALLOW, l.items().single().kind)
    }

    @Test fun undoAndDismissAreRemembered() {
        val l = Learner()
        blockSiblings(l, "newnetwork.io", 3)
        l.observe("ads.newnetwork.io", app, false, 5000, none)
        l.undo("ads.newnetwork.io")
        assertEquals(emptySet<String>(), l.learnedDomains())
        l.observe("tracker.other.io", app, false, 6000, none)
        l.dismiss("tracker.other.io")
        assertTrue(l.items().none { it.domain == "tracker.other.io" && it.kind == Learner.Kind.SUGGEST_BLOCK })
        assertFalse(l.observe("tracker.other.io", app, false, 7000, none))
    }

    @Test fun serializeRoundTrips() {
        val l = Learner()
        blockSiblings(l, "newnetwork.io", 3)
        l.observe("ads.newnetwork.io", app, false, 5000, none)
        l.observe("tracker.other.io", app, false, 6000, none)
        val back = Learner.parse(l.serialize())
        assertEquals(l.learnedDomains(), back.learnedDomains())
        assertEquals(l.items().map { it.domain to it.kind }.toSet(), back.items().map { it.domain to it.kind }.toSet())
    }

    @Test fun keepsAtMostFiveHundredItems() {
        val l = Learner()
        for (i in 0 until 700) l.observe("tracker$i.site$i.io", app, false, i.toLong(), none)
        assertTrue(l.items().size <= 500)
    }

    @Test fun busyBaseDomainsDoNotGetSiblingBonus() {
        val l = Learner()
        blockSiblings(l, "amazon.com", 5)
        l.observe("www.amazon.com", app, false, 2000, none)
        l.observe("images.amazon.com", app, false, 2100, none)
        l.observe("track.amazon.com", app, false, 3000, none)
        assertEquals(emptySet<String>(), l.learnedDomains())
        assertEquals(Learner.Kind.SUGGEST_BLOCK, l.items().first { it.domain == "track.amazon.com" }.kind)
    }

    @Test fun retriesOfSubdomainsCountAndQueryBurstsCountOnce() {
        val l = Learner()
        blockSiblings(l, "newnetwork.io", 3)
        l.observe("ads.newnetwork.io", app, false, 5000, none)
        // A + AAAA + HTTPS no mesmo instante = uma tentativa só
        for (k in 0 until 3) l.observe("cdn.ads.newnetwork.io", app, true, 10_000L + k, none)
        assertEquals(setOf("ads.newnetwork.io"), l.learnedDomains())
        var changed = false
        for (i in 1 until 4) for (k in 0 until 3) changed = l.observe("cdn.ads.newnetwork.io", app, true, 10_000L + i * 4000 + k, none) || changed
        assertTrue(changed)
        assertEquals(emptySet<String>(), l.learnedDomains())
    }

    @Test fun evictionKeepsRevertedDomains() {
        val l = Learner()
        blockSiblings(l, "newnetwork.io", 3)
        l.observe("ads.newnetwork.io", app, false, 5000, none)
        l.undo("ads.newnetwork.io")
        for (i in 0 until 700) l.observe("tracker$i.site$i.io", app, false, 10_000L + i, none)
        assertTrue(l.items().any { it.domain == "ads.newnetwork.io" && it.kind == Learner.Kind.REVERTED })
    }
}
