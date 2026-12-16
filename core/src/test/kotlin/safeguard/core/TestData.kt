package safeguard.core

/** Monta bytes de uma consulta DNS simples (1 pergunta, recursão pedida). */
fun dnsQuery(id: Int, name: String, type: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    fun u16(v: Int) { out.write(v shr 8 and 0xFF); out.write(v and 0xFF) }
    u16(id); u16(0x0100); u16(1); u16(0); u16(0); u16(0)
    for (label in name.split('.')) { out.write(label.length); out.write(label.toByteArray()) }
    out.write(0); u16(type); u16(1)
    return out.toByteArray()
}

fun ip(a: Int, b: Int, c: Int, d: Int) = byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte())

fun u16At(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
