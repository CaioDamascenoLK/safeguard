package safeguard.core

data class CatalogList(val id: String, val name: String, val url: String, val defaultOn: Boolean)

/**
 * Catálogo de listas mantido no GitHub (catalog/catalog.txt). Formato, uma entrada por linha:
 *   list|id|nome|url|on|off   lista de bloqueio recomendada
 *   extra|url                 bloqueios extras do Safeguard
 *   allow|url                 exceções (nunca bloquear)
 */
data class Catalog(val lists: List<CatalogList>, val extraUrls: List<String>, val allowUrls: List<String>) {
    companion object {
        private fun isUrl(s: String) = s.startsWith("https://") || s.startsWith("http://")

        /** null se o texto não for um catálogo válido (aí o app mantém o anterior). */
        fun parse(text: String): Catalog? {
            val lists = ArrayList<CatalogList>()
            val extras = ArrayList<String>()
            val allows = ArrayList<String>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val p = line.split('|').map { it.trim() }
                when {
                    p[0] == "list" && p.size == 5 && isUrl(p[3]) && p[1].isNotEmpty() ->
                        lists.add(CatalogList(p[1], p[2], p[3], p[4] == "on"))
                    p[0] == "extra" && p.size == 2 && isUrl(p[1]) -> extras.add(p[1])
                    p[0] == "allow" && p.size == 2 && isUrl(p[1]) -> allows.add(p[1])
                }
            }
            return if (lists.isEmpty()) null else Catalog(lists, extras, allows)
        }
    }
}
