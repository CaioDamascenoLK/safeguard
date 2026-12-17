package safeguard.core

import safeguard.core.Packets.put16
import safeguard.core.Packets.u16

/** A primeira pergunta de uma consulta DNS. [questionEnd] é onde a seção de pergunta termina. */
data class DnsQuestion(val id: Int, val name: String, val type: Int, val questionEnd: Int)

object Dns {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    private const val TTL = 60
    private const val HEADER = 12

    /** Lê a primeira pergunta de uma consulta. Devolve null se não for uma consulta válida. */
    fun parseQuestion(payload: ByteArray): DnsQuestion? {
        if (payload.size < HEADER + 5) return null
        val flags = u16(payload, 2)
        if (flags and 0x8000 != 0) return null // é resposta, não consulta
        if (u16(payload, 4) < 1) return null
        val sb = StringBuilder()
        var i = HEADER
        while (true) {
            if (i >= payload.size) return null
            val len = payload[i].toInt() and 0xFF
            if (len == 0) { i++; break }
            if (len and 0xC0 != 0) return null // ponteiros não aparecem em perguntas de consultas normais
            if (i + 1 + len > payload.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(payload, i + 1, len, Charsets.ISO_8859_1))
            if (sb.length > 253) return null
            i += 1 + len
        }
        if (i + 4 > payload.size || sb.isEmpty()) return null
        return DnsQuestion(u16(payload, 0), sb.toString().lowercase(), u16(payload, i), i + 4)
    }

    /** Resposta de bloqueio: A → 0.0.0.0, AAAA → ::, outros tipos → NXDOMAIN. */
    fun blockedResponse(query: ByteArray, q: DnsQuestion, ttl: Int = TTL): ByteArray {
        val rdLen = when (q.type) { TYPE_A -> 4; TYPE_AAAA -> 16; else -> -1 }
        val answerSize = if (rdLen < 0) 0 else 12 + rdLen
        val r = ByteArray(q.questionEnd + answerSize)
        System.arraycopy(query, 0, r, 0, q.questionEnd)
        put16(r, 2, if (rdLen < 0) 0x8183 else 0x8180)
        put16(r, 4, 1)
        put16(r, 6, if (rdLen < 0) 0 else 1)
        put16(r, 8, 0)
        put16(r, 10, 0)
        if (rdLen >= 0) {
            val a = q.questionEnd
            put16(r, a, 0xC00C)      // nome = ponteiro para a pergunta
            put16(r, a + 2, q.type)
            put16(r, a + 4, 1)       // classe IN
            put16(r, a + 6, 0)
            put16(r, a + 8, ttl)
            put16(r, a + 10, rdLen)  // dados ficam zerados
        }
        return r
    }
    /**
     * Respostas maiores que [max] não cabem num pacote do túnel. Nesse caso devolve só a
     * pergunta com o bit TC ("truncado"), que é o jeito padrão de dizer "não coube".
     */
    fun fitReply(reply: ByteArray, query: ByteArray, max: Int): ByteArray {
        if (reply.size <= max) return reply
        val q = parseQuestion(query) ?: return reply
        val r = query.copyOf(q.questionEnd)
        put16(r, 2, 0x8380)
        put16(r, 4, 1)
        put16(r, 6, 0)
        put16(r, 8, 0)
        put16(r, 10, 0)
        return r
    }
}
