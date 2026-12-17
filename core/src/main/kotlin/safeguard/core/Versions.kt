package safeguard.core

object Versions {
    /** true se a tag da release (ex.: "v1.0.7") for mais nova que a versão instalada (ex.: "1.0.6"). */
    fun isNewer(tag: String, current: String): Boolean {
        val a = parts(tag) ?: return false
        val b = parts(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(v: String): List<Int>? {
        val p = v.trim().removePrefix("v").split('.')
        return p.map { it.toIntOrNull() ?: return null }
    }
}
