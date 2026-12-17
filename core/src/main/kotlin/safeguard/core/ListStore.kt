package safeguard.core

import java.io.File
import java.security.MessageDigest

/** Guarda as listas baixadas no disco. Um download ruim nunca apaga a última lista boa. */
class ListStore(private val dir: File) {
    init { dir.mkdirs() }

    private fun fileFor(url: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(dir, "list-$hash.txt")
    }

    /** Salva a lista se ela tiver pelo menos um domínio. Devolve false (sem mexer no disco) caso contrário. */
    fun save(url: String, body: String): Boolean = write(url, BlocklistParser.parse(body.lineSequence()))

    /** Igual a [save], mas lê direto do download, sem montar o texto inteiro na memória. */
    fun saveStream(url: String, input: java.io.InputStream): Boolean =
        write(url, input.bufferedReader().useLines { BlocklistParser.parse(it) })

    private fun write(url: String, domains: Set<String>): Boolean {
        if (domains.isEmpty()) return false
        val target = fileFor(url)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(domains.joinToString("\n"))
        if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) return false }
        return true
    }

    fun has(url: String): Boolean = fileFor(url).exists()

    fun load(url: String): Set<String>? {
        val f = fileFor(url)
        if (!f.exists()) return null
        return f.bufferedReader().useLines { BlocklistParser.parse(it) }
    }

    /** Junta todas as listas salvas. Se nenhuma foi baixada ainda, usa [fallback]. Sem listas ativas, nada. */
    fun loadAll(urls: List<String>, fallback: Set<String>): HashSet<String> {
        if (urls.isEmpty()) return HashSet()
        val out = HashSet<String>()
        var any = false
        for (u in urls) load(u)?.let { out.addAll(it); any = true }
        return if (any) out else HashSet(fallback)
    }
}

/** Domínios que o usuário liberou ou bloqueou na mão. */
class UserRules(private val dir: File) {
    private val allowFile = File(dir, "allowed.txt")
    private val blockFile = File(dir, "blocked.txt")
    private val _allowed = read(allowFile)
    private val _blocked = read(blockFile)

    init { dir.mkdirs() }

    val allowed: Set<String> @Synchronized get() = LinkedHashSet(_allowed)
    val blocked: Set<String> @Synchronized get() = LinkedHashSet(_blocked)

    @Synchronized fun allow(d: String) { val n = normalizeDomain(d); _blocked.remove(n); _allowed.add(n); save() }
    @Synchronized fun block(d: String) { val n = normalizeDomain(d); _allowed.remove(n); _blocked.add(n); save() }
    @Synchronized fun remove(d: String) { val n = normalizeDomain(d); _allowed.remove(n); _blocked.remove(n); save() }

    private fun save() {
        allowFile.writeText(_allowed.joinToString("\n"))
        blockFile.writeText(_blocked.joinToString("\n"))
    }

    private fun read(f: File): LinkedHashSet<String> =
        if (f.exists()) f.readLines().map { normalizeDomain(it) }.filter { it.isNotEmpty() }.toCollection(LinkedHashSet())
        else LinkedHashSet()
}
