# Safeguard Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** App Android que bloqueia anúncios no celular inteiro filtrando DNS por uma VPN local.

**Architecture:** Dois módulos. `core` é Kotlin puro (sem Android): parsing de IPv4/UDP/DNS, montagem de respostas, casamento de domínios, parsing de listas e registro. `app` é o Android fino em volta: `VpnService` que lê pacotes do tun, chama o `core`, encaminha o que passa pro DNS real; telas e bloco de Configurações rápidas.

**Tech Stack:** Kotlin 2.0, Android Gradle Plugin, minSdk 26, sem Compose, sem bibliotecas de terceiros no `core`. Testes do `core` em JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-16-safeguard-design.md`

## Global Constraints

- Nenhum dado sai do celular além das consultas DNS permitidas para o upstream (padrão `1.1.1.1`).
- O tun só roteia o IP do DNS falso `10.111.222.1`; nenhum outro tráfego passa pelo app.
- Endereço do tun: `10.111.222.2/32`. MTU 1500.
- Bloqueado: tipo A → `0.0.0.0`, tipo AAAA → `::`, demais tipos → NXDOMAIN (rcode 3). TTL 60.
- Download de lista que falha nunca apaga a última lista boa.
- Listas padrão: `https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts` e `https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/pro.txt` (HaGeZi Pro; a do AdGuard foi trocada em 2026-12-16) e, desligada por padrão, `.../adblock/tif.mini.txt`.
- Atualização automática a cada 24 h.
- O README e textos do app não citam nenhum app específico de terceiros como alvo.
- `core` compila e testa sem o Android SDK: `tools/test-core.sh` usa o compilador Kotlin embutido no Gradle local (o ambiente de build não alcança Maven/Google).

## Review Focus

1. Pacote truncado ou malformado (IPv4 curto, UDP com tamanho errado, nome DNS com ponteiro em loop) → ignorado, sem crash. Teste na Task 2.
2. DNS upstream não responde → consulta descartada após 5 s, laço continua. Coberto na Task 5 (timeout no socket) e revisão manual.
3. Primeira execução sem internet → usa a lista embutida mínima em `assets/fallback-hosts.txt`. Teste da lógica na Task 4 (`ListStore`).
4. Domínio em maiúsculas, com ponto final ou subdomínio de um bloqueado; liberado vence bloqueado. Teste na Task 1.
5. Lista enorme (StevenBlack ~150 mil linhas, formatos `0.0.0.0 x`, `127.0.0.1 x`, `||x^`, comentários) → parse em menos de 2 s no JVM. Teste na Task 1.

---

### Task 1: Casamento de domínios e parsing de listas

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `core/build.gradle.kts`, `tools/test-core.sh`
- Create: `core/src/main/kotlin/safeguard/core/DomainMatcher.kt`, `core/src/main/kotlin/safeguard/core/BlocklistParser.kt`
- Test: `core/src/test/kotlin/safeguard/core/DomainMatcherTest.kt`, `BlocklistParserTest.kt`

**Interfaces:**
- Produces: `class DomainMatcher(blocked: Set<String>, allowed: Set<String>)` com `fun isBlocked(domain: String): Boolean`; `object BlocklistParser { fun parse(lines: Sequence<String>): Set<String> }`; `fun normalizeDomain(d: String): String` (minúsculo, sem ponto final).

- [ ] Testes: `isBlocked("ADS.Example.com.")` true quando `example.com` bloqueado; `isBlocked("sub.ads.x.com")` true com `ads.x.com`; `isBlocked("x.com")` false com `ads.x.com`; liberado `good.ads.x.com` vence bloqueio de `ads.x.com`. Parser: `0.0.0.0 a.com`, `127.0.0.1 b.com # c`, `||c.com^`, `# comentário`, `0.0.0.0 0.0.0.0`, `localhost`, linha vazia → `{a.com, b.com, c.com}`. 150 000 linhas em < 2000 ms.
- [ ] Rodar `tools/test-core.sh`, ver falhar.
- [ ] Implementar. Matcher sobe pelos rótulos do domínio (`a.b.c` → `a.b.c`, `b.c`, `c`) checando liberados antes de bloqueados. `tools/test-core.sh` compila `core/src/main` + `core/src/test` com `K2JVMCompiler` do Gradle e roda `org.junit.runner.JUnitCore`.
- [ ] Rodar, ver passar. Commit.

### Task 2: Parsing e montagem de pacotes IPv4/UDP/DNS

**Files:**
- Create: `core/src/main/kotlin/safeguard/core/Packets.kt`, `Dns.kt`
- Test: `core/src/test/kotlin/safeguard/core/PacketsTest.kt`, `DnsTest.kt`

**Interfaces:**
- Produces: `data class UdpPacket(srcIp: ByteArray, dstIp: ByteArray, srcPort: Int, dstPort: Int, payload: ByteArray)`; `object Packets { fun parseIpv4Udp(buf: ByteArray, len: Int): UdpPacket?; fun buildIpv4Udp(p: UdpPacket): ByteArray }` (checksum IPv4 correto, checksum UDP 0); `data class DnsQuestion(id: Int, name: String, type: Int)`; `object Dns { fun parseQuestion(payload: ByteArray): DnsQuestion?; fun blockedResponse(query: ByteArray, q: DnsQuestion): ByteArray }`.

- [ ] Testes: ida e volta `build → parse` preserva campos; checksum IPv4 confere; pacote de 10 bytes, protocolo TCP (6), IHL inválido → `null`. Consulta real de `ads.example.com` tipo A (bytes fixos no teste) → nome e tipo corretos; ponteiro de compressão em loop e rótulo passando do fim → `null`. `blockedResponse` para A tem flags `0x8180`, 1 resposta, RDATA `0.0.0.0`, TTL 60; AAAA → 16 zeros; tipo 16 (TXT) → rcode 3, 0 respostas.
- [ ] Rodar, falhar. Implementar. Rodar, passar. Commit.

### Task 3: Filtro de DNS

**Files:**
- Create: `core/src/main/kotlin/safeguard/core/DnsFilter.kt`
- Test: `core/src/test/kotlin/safeguard/core/DnsFilterTest.kt`

**Interfaces:**
- Consumes: Task 1 e 2.
- Produces: `sealed interface Decision { data class Reply(packet: ByteArray, domain: String): Decision; data class Forward(query: UdpPacket, domain: String): Decision; object Ignore: Decision }`; `class DnsFilter(@Volatile var matcher: DomainMatcher) { fun handle(buf: ByteArray, len: Int): Decision; fun wrapUpstreamReply(original: UdpPacket, reply: ByteArray): ByteArray }` (troca IPs e portas de origem/destino).

- [ ] Testes: consulta bloqueada → `Reply` cujo pacote, parseado, vai de `10.111.222.1:53` pro IP/porta de origem; consulta liberada → `Forward`; lixo → `Ignore`; `wrapUpstreamReply` inverte endereços.
- [ ] Rodar, falhar. Implementar. Rodar, passar. Commit.

### Task 4: Registro e armazenamento de listas

**Files:**
- Create: `core/src/main/kotlin/safeguard/core/QueryLog.kt`, `ListStore.kt`
- Test: `core/src/test/kotlin/safeguard/core/QueryLogTest.kt`, `ListStoreTest.kt`

**Interfaces:**
- Produces: `data class LogEntry(timeMs: Long, domain: String, blocked: Boolean)`; `class QueryLog(capacity: Int = 500) { fun add(e: LogEntry); fun recent(): List<LogEntry> /* mais novo primeiro */; fun blockedToday(nowMs: Long, zone: java.time.ZoneId): Int }`. `class ListStore(dir: java.io.File) { fun save(url: String, body: String): Boolean /* false se o parse der 0 domínios: não sobrescreve */; fun load(url: String): Set<String>?; fun loadAll(urls: List<String>, fallback: Set<String>): Set<String> }`. `UserRules(dir)` com `allowed`/`blocked` persistidos em `allowed.txt`/`blocked.txt`, `fun allow(d)`, `fun block(d)`, `fun remove(d)`.

- [ ] Testes: log descarta o mais antigo acima da capacidade; `blockedToday` só conta bloqueados de hoje no fuso. `save` com corpo vazio ou HTML não apaga a versão anterior; `loadAll` sem nada salvo devolve o fallback; regras do usuário persistem entre instâncias.
- [ ] Rodar, falhar. Implementar (arquivo nomeado pelo SHA-1 da URL, escrita em `.tmp` + rename). Rodar, passar. Commit.

### Task 5: VpnService

**Files:**
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/safeguard/app/SafeguardVpnService.kt`, `Engine.kt`, `app/src/main/assets/fallback-hosts.txt`

**Interfaces:**
- Consumes: `DnsFilter`, `QueryLog`, `ListStore`, `UserRules`.
- Produces: `object Engine { val log: QueryLog; val running: StateFlow<Boolean>; fun rebuildMatcher(ctx: Context) }`; `SafeguardVpnService` com ações `ACTION_START`/`ACTION_STOP`.

- [ ] Implementar: `Builder().addAddress("10.111.222.2",32).addDnsServer("10.111.222.1").addRoute("10.111.222.1",32).setMtu(1500).setBlocking(true)`; thread que lê o tun; `Reply` escreve de volta; `Forward` vai num pool de 4 threads com `DatagramSocket` protegido (`protect()`), timeout 5 s, e escreve `wrapUpstreamReply`. Serviço em primeiro plano (`foregroundServiceType="specialUse"`) com notificação "Safeguard ativo" e ação Desligar. Não consigo compilar aqui: revisar à mão contra a API 34.
- [ ] Commit.

### Task 6: Atualização de listas

**Files:**
- Create: `app/src/main/java/safeguard/app/ListUpdater.kt`, `UpdateJob.kt`

**Interfaces:**
- Produces: `object ListUpdater { suspend fun updateAll(ctx: Context): Result }` e `UpdateJob : JobService` agendado com `JobScheduler` a cada 24 h, rede necessária.

- [ ] Implementar com `HttpURLConnection` (timeout 20 s), salvando via `ListStore.save`, depois `Engine.rebuildMatcher`. URLs ativas guardadas em `SharedPreferences`. Commit.

### Task 7: Telas e bloco de Configurações rápidas

**Files:**
- Create: `MainActivity.kt`, `HomeFragment.kt`, `LogFragment.kt`, `ListsFragment.kt`, `SafeguardTile.kt`, layouts em `app/src/main/res/layout/`, `res/values/strings.xml`, ícone vetorial de escudo.

- [ ] Início: botão grande liga/desliga (pede `VpnService.prepare`), contador "X bloqueados hoje", aviso se o DNS particular do sistema estiver em modo estrito. Registro: `RecyclerView` com entradas, toque abre "Liberar" ou "Bloquear". Listas: listas padrão com switch, campo pra URL nova, "Atualizar agora". Navegação por três botões no rodapé, sem biblioteca Material. `TileService` liga/desliga. Commit.

### Task 8: README e verificação final

- [ ] README em português: o que é, como instalar (abrir no Android Studio, Run), como funciona, limitações (anúncios no mesmo domínio do conteúdo, outra VPN ativa, DNS particular estrito). Sem citar apps de terceiros.
- [ ] Rodar `tools/test-core.sh`: todos passam. Push.
