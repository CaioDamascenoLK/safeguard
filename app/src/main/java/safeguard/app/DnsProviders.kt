package safeguard.app

/** DNS de verdade pra onde vão as consultas que não são bloqueadas. */
data class DnsProvider(val id: String, val name: String, val description: String, val dohUrl: String?)

object DnsProviders {
    /** Id especial: usar o DNS da própria rede (Wi-Fi ou dados), sem criptografia. */
    const val NETWORK = "network"

    val ALL = listOf(
        DnsProvider("cloudflare", "Cloudflare", "Rápido e com foco em privacidade", "https://cloudflare-dns.com/dns-query"),
        DnsProvider("google", "Google", "Estável, funciona em quase toda rede", "https://dns.google/dns-query"),
        DnsProvider("quad9", "Quad9", "Bloqueia também sites de golpe conhecidos", "https://dns.quad9.net/dns-query"),
        DnsProvider(NETWORK, "DNS da rede", "O da sua operadora ou Wi-Fi, sem criptografia", null),
    )
    val DEFAULT = ALL[0]

    fun byId(id: String) = ALL.firstOrNull { it.id == id } ?: DEFAULT
}
