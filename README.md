# 🛡️ Safeguard

Bloqueador de anúncios e rastreadores para Android que funciona no **celular inteiro**: navegador, jogos e apps. Não precisa de root.

## Instalar

1. No celular, abra a aba **[Releases](../../releases/latest)** deste repositório.
2. Baixe o arquivo `Safeguard-x.y.z.apk`.
3. Abra o arquivo e permita "instalar apps desta fonte" se o Android pedir.
4. Abra o Safeguard e toque no escudo. O Android vai pedir pra autorizar uma "VPN": é assim que o app consegue filtrar, mas nada sai do celular.

Versões novas instalam por cima da anterior, sem perder suas configurações.

Dica: adicione o bloco **Safeguard** nas Configurações rápidas (a cortina de cima) ou o widget na tela inicial pra ligar e desligar com um toque. O app também avisa quando sai versão nova.

## Como funciona

O Safeguard cria uma VPN local que só enxerga as consultas de DNS (o "catálogo" que transforma nomes de sites em endereços). Quando um app tenta falar com um servidor de anúncios, o Safeguard responde "não existe" na hora. Todo o resto vai normalmente pro DNS escolhido (veja abaixo).

- O resto da sua internet **não passa** pelo app, então ele é leve e não deixa a conexão mais lenta.
- Nada é enviado pra servidor nenhum: o filtro roda todo no celular.
- As listas de bloqueio se atualizam sozinhas uma vez por dia. Vêm prontas:
  - [StevenBlack](https://github.com/StevenBlack/hosts): anúncios e malware (ligada).
  - [HaGeZi Pro](https://github.com/hagezi/dns-blocklists): anúncios e rastreadores (ligada).
  - [HaGeZi TIF Mini](https://github.com/hagezi/dns-blocklists): golpes, phishing e malware (desligada, ligue na aba Listas se quiser).
- Se o download de uma lista falhar, ele continua usando a última versão boa.

## Visual

Interface escura e moderna, com animações. O escudo da tela Início é uma matriz de pontos que respira quando o bloqueio está ligado, e no Registro uma caveira de pontos dá risada a cada anúncio barrado.

## Aprende sozinho

- **Catálogo:** as listas recomendadas vêm de `catalog/catalog.txt` deste repositório. Todo Safeguard lê esse arquivo uma vez por dia, então dá pra trocar ou adicionar listas sem soltar versão nova. Junto vêm `catalog/extra.txt` (bloqueios extras) e `catalog/allow.txt` (exceções que nunca são bloqueadas).
- **Aprendizado no celular:** cada domínio que passa ganha uma nota de "cara de anúncio" pelo nome e pelo contexto. Nota alta é bloqueada sozinha ("aprendido"), nota média vira sugestão na aba **Sugestões**. Se um app começa a insistir num domínio aprendido (sinal de que algo quebrou), o Safeguard desfaz o bloqueio sozinho e não aprende ele de novo. Domínios bloqueados que parecem ser do próprio app aparecem como sugestão de liberar.
- **Atualização automática:** uma vez por dia ele confere as Releases e instala a versão nova. Na primeira vez o Android pede pra permitir "instalar desta fonte"; depois, no Android 12+, costuma atualizar sem perguntar.

## Telas

- **Sugestões:** o que o Safeguard aprendeu, com um toque pra desfazer, bloquear ou liberar.
- **Início:** liga e desliga, mostra quantos anúncios foram bloqueados hoje e tem o botão **Pausar 5 min** pra quando algo quebrar e você só quiser usar rapidinho.
- **Registro:** cada domínio consultado, com o app que fez a consulta (Android 10+). Toque numa linha pra liberar o domínio, bloquear ou tirar aquele app do filtro.
- **Apps fora do filtro** (em Ajustes): marque apps pra passarem por fora do Safeguard (bom pra app de banco ou jogo que trava sem anúncio).
- **Números:** gráfico dos bloqueios dos últimos 14 dias, os domínios mais bloqueados e os apps que mais tentaram mostrar anúncio hoje.
- **Ajustes:** escolha do DNS, ligar junto com o celular, listas de bloqueio, suas regras e busca de versão nova.

Também tem um **widget** pra tela inicial (escudo + contador) e um bloco nas **Configurações rápidas**.

## DNS criptografado

Por padrão, as consultas que não são bloqueadas vão pra Cloudflare por **DNS sobre HTTPS**: nem a operadora nem o Wi-Fi conseguem ver quais sites você acessa. Dá pra trocar por Google, Quad9 ou o DNS da própria rede em Ajustes. Se a rede bloquear o DNS escolhido (Wi-Fi de escola, portal de login), o Safeguard passa a usar o DNS da rede sozinho até o escolhido voltar a responder.

## Limitações

- Anúncios servidos pelo mesmo servidor do conteúdo (YouTube, Instagram, TikTok, por exemplo) não podem ser bloqueados por DNS.
- O Android só deixa uma VPN ativa por vez. Se você ligar outra VPN, o Safeguard desliga.
- Se o **DNS particular** do Android estiver com um servidor fixo, ele passa por fora do Safeguard. O app avisa quando isso acontece.
- Alguns apps travam funções que dependem de assistir um anúncio. Se isso acontecer, libere o domínio pelo Registro.

## Desenvolvimento

- `core/`: lógica em Kotlin puro (pacotes, DNS, listas), com testes: `./gradlew :core:test`
- `app/`: o app Android.
- Todo push compila o APK no GitHub Actions; pushes na `main` publicam uma Release.

A chave em `app/safeguard-debug.keystore` é pública (faz as atualizações instalarem por cima). Por isso, só instale APKs do Safeguard baixados da aba Releases deste repositório. Não use essa chave para publicar em loja.
