package safeguard.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PacketsTest {
    private val sample = UdpPacket(ip(10, 111, 222, 2), ip(10, 111, 222, 1), 40000, 53, byteArrayOf(1, 2, 3, 4, 5))

    @Test fun buildThenParseKeepsFields() {
        val bytes = Packets.buildIpv4Udp(sample)
        val p = Packets.parseIpv4Udp(bytes, bytes.size)
        assertNotNull(p); p!!
        assertArrayEquals(sample.srcIp, p.srcIp)
        assertArrayEquals(sample.dstIp, p.dstIp)
        assertEquals(40000, p.srcPort)
        assertEquals(53, p.dstPort)
        assertArrayEquals(sample.payload, p.payload)
    }

    @Test fun ipv4HeaderChecksumIsValid() {
        val bytes = Packets.buildIpv4Udp(sample)
        var sum = 0
        for (i in 0 until 20 step 2) sum += u16At(bytes, i)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        assertEquals(0xFFFF, sum)
        assertEquals(28 + 5, u16At(bytes, 2))
    }

    @Test fun rejectsShortPacket() {
        assertNull(Packets.parseIpv4Udp(ByteArray(10), 10))
    }

    @Test fun rejectsTcp() {
        val bytes = Packets.buildIpv4Udp(sample)
        bytes[9] = 6
        assertNull(Packets.parseIpv4Udp(bytes, bytes.size))
    }

    @Test fun rejectsBadIhl() {
        val bytes = Packets.buildIpv4Udp(sample)
        bytes[0] = 0x43
        assertNull(Packets.parseIpv4Udp(bytes, bytes.size))
    }

    @Test fun rejectsUdpLengthLargerThanPacket() {
        val bytes = Packets.buildIpv4Udp(sample)
        bytes[24] = 0x7F
        assertNull(Packets.parseIpv4Udp(bytes, bytes.size))
    }

    @Test fun rejectsIpv6() {
        val bytes = Packets.buildIpv4Udp(sample)
        bytes[0] = 0x60
        assertNull(Packets.parseIpv4Udp(bytes, bytes.size))
    }
}
