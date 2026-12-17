package safeguard.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsFilterTest {
    private val phone = ip(10, 111, 222, 2)
    private val fakeDns = ip(10, 111, 222, 1)
    private val filter = DnsFilter(DomainMatcher(setOf("ads.example.com"), emptySet()))

    private fun queryPacket(name: String, payload: ByteArray = dnsQuery(9, name, 1)) =
        Packets.buildIpv4Udp(UdpPacket(phone, fakeDns, 41000, 53, payload))

    @Test fun blockedQueryGetsReplyBackToPhone() {
        val pkt = queryPacket("x.ads.example.com")
        val d = filter.handle(pkt, pkt.size)
        assertTrue(d is Decision.Reply)
        d as Decision.Reply
        assertEquals("x.ads.example.com", d.domain)
        val reply = Packets.parseIpv4Udp(d.packet, d.packet.size)!!
        assertArrayEquals(fakeDns, reply.srcIp)
        assertArrayEquals(phone, reply.dstIp)
        assertEquals(53, reply.srcPort)
        assertEquals(41000, reply.dstPort)
        assertEquals(9, u16At(reply.payload, 0))
    }

    @Test fun allowedQueryIsForwarded() {
        val pkt = queryPacket("example.com")
        val d = filter.handle(pkt, pkt.size)
        assertTrue(d is Decision.Forward)
        assertEquals("example.com", (d as Decision.Forward).domain)
    }

    @Test fun unparseableDnsPayloadIsForwardedNotDropped() {
        val pkt = queryPacket("", byteArrayOf(0, 1, 2))
        val d = filter.handle(pkt, pkt.size)
        assertTrue(d is Decision.Forward)
        assertEquals("", (d as Decision.Forward).domain)
    }

    @Test fun garbageIsIgnored() {
        assertEquals(Decision.Ignore, filter.handle(ByteArray(40), 40))
    }

    @Test fun nonDnsPortIsIgnored() {
        val pkt = Packets.buildIpv4Udp(UdpPacket(phone, fakeDns, 41000, 123, byteArrayOf(1)))
        assertEquals(Decision.Ignore, filter.handle(pkt, pkt.size))
    }

    @Test fun upstreamReplyIsWrappedWithSwappedAddresses() {
        val pkt = queryPacket("example.com")
        val original = (filter.handle(pkt, pkt.size) as Decision.Forward).query
        val out = filter.wrapUpstreamReply(original, byteArrayOf(5, 6))
        val p = Packets.parseIpv4Udp(out, out.size)!!
        assertArrayEquals(fakeDns, p.srcIp)
        assertArrayEquals(phone, p.dstIp)
        assertEquals(53, p.srcPort)
        assertEquals(41000, p.dstPort)
        assertArrayEquals(byteArrayOf(5, 6), p.payload)
    }

    @Test fun matcherCanBeSwappedAtRuntime() {
        filter.matcher = DomainMatcher(emptySet(), emptySet())
        val pkt = queryPacket("ads.example.com")
        assertTrue(filter.handle(pkt, pkt.size) is Decision.Forward)
    }

    @Test fun pausedFilterForwardsEvenBlockedDomains() {
        val f = DnsFilter(DomainMatcher(setOf("ads.example.com"), emptySet())) { 1_000L }
        f.pausedUntilMs = 2_000L
        val pkt = queryPacket("ads.example.com")
        assertTrue(f.handle(pkt, pkt.size) is Decision.Forward)
        f.pausedUntilMs = 500L
        assertTrue(f.handle(pkt, pkt.size) is Decision.Reply)
    }

    @Test fun learnedBlocksUseShortTtlSoRetriesReachTheLearner() {
        val f = DnsFilter(DomainMatcher.ofNormalized(setOf("list.com"), emptySet(), emptySet(), learned = setOf("learned.io")))
        fun ttl(name: String): Int {
            val pkt = queryPacket(name, dnsQuery(9, name, 1))
            val r = f.handle(pkt, pkt.size) as Decision.Reply
            val p = Packets.parseIpv4Udp(r.packet, r.packet.size)!!.payload
            val ans = dnsQuery(9, name, 1).size
            return u16At(p, ans + 8)
        }
        assertEquals(60, ttl("a.list.com"))
        assertEquals(2, ttl("a.learned.io"))
    }
}
