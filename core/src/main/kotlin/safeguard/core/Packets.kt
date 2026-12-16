package safeguard.core

/** Um datagrama UDP dentro de um pacote IPv4. */
class UdpPacket(val srcIp: ByteArray, val dstIp: ByteArray, val srcPort: Int, val dstPort: Int, val payload: ByteArray)

object Packets {
    private const val IP_HEADER = 20
    private const val UDP_HEADER = 8

    /** Lê um pacote IPv4 com UDP. Devolve null para qualquer coisa inválida ou que não seja UDP. */
    fun parseIpv4Udp(buf: ByteArray, len: Int): UdpPacket? {
        if (len < IP_HEADER + UDP_HEADER || len > buf.size) return null
        val version = (buf[0].toInt() and 0xFF) shr 4
        val ihl = (buf[0].toInt() and 0x0F) * 4
        if (version != 4 || ihl < IP_HEADER || len < ihl + UDP_HEADER) return null
        if ((buf[9].toInt() and 0xFF) != 17) return null
        val totalLen = u16(buf, 2)
        if (totalLen < ihl + UDP_HEADER || totalLen > len) return null
        // Fragmentos não são tratados: flag "more fragments" ou offset diferente de zero.
        if ((u16(buf, 6) and 0x3FFF) != 0) return null
        val udpLen = u16(buf, ihl + 4)
        if (udpLen < UDP_HEADER || ihl + udpLen > totalLen) return null
        return UdpPacket(
            srcIp = buf.copyOfRange(12, 16),
            dstIp = buf.copyOfRange(16, 20),
            srcPort = u16(buf, ihl),
            dstPort = u16(buf, ihl + 2),
            payload = buf.copyOfRange(ihl + UDP_HEADER, ihl + udpLen),
        )
    }

    /** Monta um pacote IPv4/UDP (checksum IPv4 calculado, checksum UDP = 0, que é permitido em IPv4). */
    fun buildIpv4Udp(p: UdpPacket): ByteArray {
        val total = IP_HEADER + UDP_HEADER + p.payload.size
        val b = ByteArray(total)
        b[0] = 0x45
        put16(b, 2, total)
        b[6] = 0x40 // não fragmentar
        b[8] = 64
        b[9] = 17
        System.arraycopy(p.srcIp, 0, b, 12, 4)
        System.arraycopy(p.dstIp, 0, b, 16, 4)
        put16(b, 10, checksum(b, 0, IP_HEADER))
        put16(b, 20, p.srcPort)
        put16(b, 22, p.dstPort)
        put16(b, 24, UDP_HEADER + p.payload.size)
        System.arraycopy(p.payload, 0, b, 28, p.payload.size)
        return b
    }

    private fun checksum(b: ByteArray, off: Int, len: Int): Int {
        var sum = 0
        var i = off
        while (i < off + len) { sum += u16(b, i); i += 2 }
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv() and 0xFFFF
    }

    internal fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
    internal fun put16(b: ByteArray, i: Int, v: Int) { b[i] = (v shr 8).toByte(); b[i + 1] = v.toByte() }
}
