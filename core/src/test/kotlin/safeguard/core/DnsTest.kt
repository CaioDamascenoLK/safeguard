package safeguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DnsTest {
    @Test fun parsesQuestion() {
        val q = Dns.parseQuestion(dnsQuery(0x1234, "ads.example.com", 1))!!
        assertEquals(0x1234, q.id)
        assertEquals("ads.example.com", q.name)
        assertEquals(1, q.type)
    }

    @Test fun rejectsPointerLoop() {
        val bytes = dnsQuery(1, "a.com", 1)
        bytes[12] = 0xC0.toByte(); bytes[13] = 12
        assertNull(Dns.parseQuestion(bytes))
    }

    @Test fun rejectsLabelPastEnd() {
        val bytes = dnsQuery(1, "a.com", 1)
        bytes[12] = 60
        assertNull(Dns.parseQuestion(bytes))
    }

    @Test fun rejectsResponsesAndShortPayloads() {
        val bytes = dnsQuery(1, "a.com", 1)
        bytes[2] = (bytes[2].toInt() or 0x80).toByte()
        assertNull(Dns.parseQuestion(bytes))
        assertNull(Dns.parseQuestion(ByteArray(5)))
    }

    @Test fun blockedAReturnsZeroAddress() {
        val query = dnsQuery(7, "ads.example.com", 1)
        val r = Dns.blockedResponse(query, Dns.parseQuestion(query)!!)
        assertEquals(7, u16At(r, 0))
        assertEquals(0x8180, u16At(r, 2))
        assertEquals(1, u16At(r, 4))
        assertEquals(1, u16At(r, 6))
        val ans = query.size
        assertEquals(0xC00C, u16At(r, ans))
        assertEquals(1, u16At(r, ans + 2))
        assertEquals(60, u16At(r, ans + 8))
        assertEquals(4, u16At(r, ans + 10))
        assertEquals(listOf<Byte>(0, 0, 0, 0), r.copyOfRange(ans + 12, ans + 16).toList())
        assertEquals(ans + 16, r.size)
    }

    @Test fun blockedAaaaReturnsSixteenZeros() {
        val query = dnsQuery(7, "ads.example.com", 28)
        val r = Dns.blockedResponse(query, Dns.parseQuestion(query)!!)
        val ans = query.size
        assertEquals(16, u16At(r, ans + 10))
        assertEquals(ans + 12 + 16, r.size)
        assertEquals(List<Byte>(16) { 0 }, r.copyOfRange(ans + 12, r.size).toList())
    }

    @Test fun blockedOtherTypeIsNxdomain() {
        val query = dnsQuery(7, "ads.example.com", 16)
        val r = Dns.blockedResponse(query, Dns.parseQuestion(query)!!)
        assertEquals(0x8183, u16At(r, 2))
        assertEquals(0, u16At(r, 6))
        assertEquals(query.size, r.size)
    }

    @Test fun oversizedReplyBecomesTruncatedAnswer() {
        val query = dnsQuery(42, "big.example.com", 16)
        val big = ByteArray(3000).also { query.copyInto(it); it[2] = 0x81.toByte() }
        val r = Dns.fitReply(big, query, 1472)
        assertEquals(42, u16At(r, 0))
        assertEquals(0x8380, u16At(r, 2)) // resposta + TC
        assertEquals(1, u16At(r, 4))
        assertEquals(0, u16At(r, 6))
        assertEquals(query.size, r.size)
    }

    @Test fun smallReplyIsUntouched() {
        val query = dnsQuery(42, "a.com", 1)
        val reply = ByteArray(100) { 7 }
        assertEquals(reply.toList(), Dns.fitReply(reply, query, 1472).toList())
    }
}
