package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Test

class UpstreamSelectorTest {
    private val sys = listOf("192.168.0.1")

    @Test fun usesPrimaryWhenHealthy() {
        val s = UpstreamSelector("1.1.1.1")
        assertEquals("1.1.1.1", s.choose(0, sys))
    }

    @Test fun switchesToSystemDnsAfterRepeatedPrimaryTimeouts() {
        val s = UpstreamSelector("1.1.1.1", failuresToSwitch = 2)
        s.reportTimeout("1.1.1.1", 1000)
        assertEquals("1.1.1.1", s.choose(1100, sys))
        s.reportTimeout("1.1.1.1", 1200)
        assertEquals("192.168.0.1", s.choose(1300, sys))
    }

    @Test fun retriesPrimaryAfterCooldown() {
        val s = UpstreamSelector("1.1.1.1", retryPrimaryAfterMs = 60_000, failuresToSwitch = 1)
        s.reportTimeout("1.1.1.1", 0)
        assertEquals("192.168.0.1", s.choose(30_000, sys))
        assertEquals("1.1.1.1", s.choose(61_000, sys))
    }

    @Test fun successOnPrimaryResetsFailures() {
        val s = UpstreamSelector("1.1.1.1", failuresToSwitch = 2)
        s.reportTimeout("1.1.1.1", 0)
        s.reportSuccess("1.1.1.1")
        s.reportTimeout("1.1.1.1", 10)
        assertEquals("1.1.1.1", s.choose(20, sys))
    }

    @Test fun staysOnPrimaryWithoutSystemDns() {
        val s = UpstreamSelector("1.1.1.1", failuresToSwitch = 1)
        s.reportTimeout("1.1.1.1", 0)
        assertEquals("1.1.1.1", s.choose(10, emptyList()))
    }

    @Test fun fallbackForSingleQueryIsFirstOtherServer() {
        val s = UpstreamSelector("1.1.1.1")
        assertEquals("192.168.0.1", s.alternative("1.1.1.1", sys))
        assertEquals("1.1.1.1", s.alternative("192.168.0.1", sys))
        assertEquals(null, s.alternative("1.1.1.1", listOf("1.1.1.1")))
    }

    @Test fun staleQueriesAreDetected() {
        assertEquals(false, UpstreamSelector.isStale(createdMs = 0, nowMs = 3_999))
        assertEquals(true, UpstreamSelector.isStale(createdMs = 0, nowMs = 4_001))
    }
}
