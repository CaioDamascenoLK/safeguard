# 🛡️ Safeguard

Bloqueador de anúncios e rastreadores para Android que funciona no **celular inteiro**: navegador, jogos e apps. Não precisa de root.

## Instalar

1. No celular, abra a aba **[Releases](../../releases/latest)** deste repositório.
2. Baixe o arquivo `Safeguard-x.y.z.apk`.
3. Abra o arquivo e permita "instalar apps desta fonte" se o Android pedir.
4. Abra o Safeguard e toque no escudo. O Android vai pedir pra autorizar uma "VPN": é assim que o app consegue filtrar, mas nada sai do celular.

Versões novas instalam por cima da anterior, sem perder suas configurações.

Dica: adicione o bloco **Safeguard** nas Configurações rápidas (a cortina de cima) pra ligar e desligar com um toque.

## Como funciona

O Safeguard cria uma VPN local que só enxerga as consultas de DNS (o "catálogo" que transforma nomes de sites em endereços). Quando um app tenta falar com um servidor de anúncios, o Safeguard responde "não existe" na hora. Todo o resto vai normalmente pro DNS da Cloudflare (`1.1.1.1`). Se a rede bloquear esse DNS (Wi-Fi de escola, portal de login), o Safeguard passa a usar o DNS da própria rede sozinho.

- O resto da sua internet **não passa** pelo app, então ele é leve e não deixa a conexão mais lenta.
- Nada é enviado pra servidor nenhum: o filtro roda todo no celular.
- As listas de bloqueio se atualizam sozinhas uma vez por dia. Vêm prontas:
  - [StevenBlack](https://github.com/StevenBlack/hosts): anúncios e malware (ligada).
  - [HaGeZi Pro](https://github.com/hagezi/dns-blocklists): anúncios e rastreadores (ligada).
  - [HaGeZi TIF Mini](https://github.com/hagezi/dns-blocklists): golpes, phishing e malware (desligada, ligue na aba Listas se quiser).
- Se o download de uma lista falhar, ele continua usando a última versão boa.

## Telas

- **Início:** liga e desliga, e mostra quantos anúncios foram bloqueados hoje.
- **Registro:** cada domínio consultado, bloqueado ou permitido. Toque em um pra liberar (se algo quebrou) ou bloquear (se um anúncio escapou).
- **Listas:** ligue e desligue listas, cole a URL de uma lista sua e veja suas regras.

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
