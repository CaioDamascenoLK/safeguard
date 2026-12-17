package safeguard.core

/** O que fazer com um pacote que chegou do celular. */
sealed interface Decision {
    /** Responder direto com [packet] (domínio bloqueado). */
    class Reply(val packet: ByteArray, val domain: String, val query: UdpPacket) : Decision
    /** Mandar a consulta pro DNS de verdade. [domain] fica vazio se não deu pra ler. */
    class Forward(val query: UdpPacket, val domain: String) : Decision
    /** Não é DNS: descartar. */
    object Ignore : Decision
}

class DnsFilter(@Volatile var matcher: DomainMatcher, private val clock: () -> Long = System::currentTimeMillis) {
    /** Enquanto o relógio estiver antes disso, nada é bloqueado (botão "pausar"). */
    @Volatile var pausedUntilMs: Long = 0L


    fun handle(buf: ByteArray, len: Int): Decision {
        val udp = Packets.parseIpv4Udp(buf, len) ?: return Decision.Ignore
        if (udp.dstPort != 53) return Decision.Ignore
        val q = Dns.parseQuestion(udp.payload) ?: return Decision.Forward(udp, "")
        if (clock() < pausedUntilMs) return Decision.Forward(udp, q.name)
        val verdict = matcher.decide(q.name)
        if (!verdict.blocked) return Decision.Forward(udp, q.name)
        // Bloqueio aprendido tem cache curtinho: se o app insistir, o Safeguard percebe (e pode desfazer).
        val ttl = if (verdict == DomainMatcher.Verdict.BLOCK_LEARNED) 2 else 60
        val reply = UdpPacket(udp.dstIp, udp.srcIp, udp.dstPort, udp.srcPort, Dns.blockedResponse(udp.payload, q, ttl))
        return Decision.Reply(Packets.buildIpv4Udp(reply), q.name, udp)
    }

    /** Embrulha a resposta do DNS real como se viesse do DNS falso, de volta pro app que perguntou. */
    fun wrapUpstreamReply(original: UdpPacket, reply: ByteArray): ByteArray =
        Packets.buildIpv4Udp(UdpPacket(original.dstIp, original.srcIp, original.dstPort, original.srcPort, reply))
}
