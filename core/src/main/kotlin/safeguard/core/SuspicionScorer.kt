package safeguard.core

object Domains {
    /** Sufixos de dois níveis mais comuns (com.br, co.uk...). */
    private val twoLevel = setOf(
        "com.br", "net.br", "org.br", "gov.br", "edu.br", "art.br", "blog.br", "app.br",
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "co.jp", "co.kr", "co.in",
        "com.mx", "com.ar", "com.co", "com.cn", "com.tr", "co.za", "co.nz", "com.pt",
    )

    /** Domínio "dono" (ex.: api.prod.nubank.com.br → nubank.com.br). */
    fun base(d: String): String {
        val parts = normalizeDomain(d).split('.')
        if (parts.size <= 2) return parts.joinToString(".")
        val last2 = parts.takeLast(2).joinToString(".")
        val n = if (last2 in twoLevel) 3 else 2
        return parts.takeLast(n).joinToString(".")
    }

    /** Pedaços de nome de um domínio: "track-pixel.shopsdk.com" → [track, pixel, shopsdk, com]. */
    fun tokens(d: String): List<String> = normalizeDomain(d).split('.', '-', '_').filter { it.isNotEmpty() }

    private val genericPkg = setOf(
        "com", "org", "net", "br", "android", "app", "apps", "mobile", "production", "prod",
        "release", "game", "games", "free", "lite", "main", "client", "official",
    )

    /** Palavras que identificam um app (nome e pacote), pra reconhecer domínios do próprio app. */
    fun appTokens(label: String, pkg: String): Set<String> {
        val out = LinkedHashSet<String>()
        label.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 4 }.forEach { out.add(it) }
        pkg.lowercase().split('.').filter { it.length >= 4 && it !in genericPkg }.forEach { out.add(it) }
        return out
    }
}

/**
 * Dá uma nota de 0 a 100 pra quão "cara de anúncio/rastreio" um domínio tem.
 * >= 70: o Safeguard bloqueia sozinho; 40-69: vira sugestão.
 */
class SuspicionScorer {
    private val strong = setOf(
        "ad", "ads", "adx", "adserver", "adservice", "adservices", "adsdk", "adtech", "adnetwork",
        "advert", "adverts", "advertising", "banner", "banners", "track", "tracking", "tracker", "trackers",
        "pixel", "pixels", "telemetry", "analytics", "analytic", "metric", "metrics", "beacon", "beacons",
        "measurement", "attribution", "impression", "impressions", "rtb", "bidder", "bidding", "mediation",
        "adtrack", "adlog", "adclick", "clicktrack",
    )
    private val weak = setOf("stats", "stat", "log", "logs", "collect", "collector", "events", "event", "sdk", "report", "reporting")
    private val safe = setOf(
        "api", "auth", "login", "account", "accounts", "cdn", "static", "img", "image", "images", "media",
        "video", "videos", "gateway", "graphql", "update", "updates", "store", "pay", "payment", "payments", "www",
    )

    fun score(domain: String, blockedSiblings: Int, appAdHeavy: Boolean, appTokens: Set<String>): Int {
        val tokens = Domains.tokens(domain)
        if (tokens.size < 2) return 0
        // a última parte (com, io, br...) não conta
        val words = tokens.dropLast(1)
        if (appTokens.isNotEmpty() && words.any { w -> appTokens.any { it.length >= 4 && (w == it || w.contains(it)) } }) return 0

        var s = 0
        val strongHits = words.count { it in strong }
        if (strongHits > 0) s += 45 + 15 * (strongHits - 1)
        if (words.any { it in weak }) s += 15
        if (s == 0) return 0 // sem nenhuma pista no nome, não suspeita só pelo contexto
        s += when {
            blockedSiblings >= 3 -> 35
            blockedSiblings >= 1 -> 20
            else -> 0
        }
        if (appAdHeavy) s += 10
        if (words.any { it in safe }) s -= 25
        return s.coerceIn(0, 100)
    }
}
