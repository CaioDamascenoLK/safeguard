# Safeguard: design

Data: 2026-12-16

## Por quê
O Caio quer um bloqueador de anúncios pro celular Android dele. O alvo principal são os anúncios
dentro de apps (anúncios em tela cheia e banners de redes como AdMob, AppLovin e Liftoff).

## Objetivos
- Bloquear anúncios e rastreadores no celular inteiro, em todos os apps, sem root.
- Mostrar o que foi bloqueado e permitir liberar/bloquear domínios na mão.
- Ser leve e ficar ligado o dia todo sem drenar bateria.

## Fora do escopo
- Anúncios servidos pelo mesmo domínio do conteúdo (YouTube, Instagram, TikTok): impossível por DNS.
- iPhone.
- Filtrar conteúdo de páginas (cosmético, tipo uBlock). Só bloqueio por domínio.

## Anti-objetivos (falhou mesmo se "funcionar")
- Mandar qualquer tráfego ou dado pra fora do celular (tudo é local).
- Quebrar a internet quando o app trava ou a lista falha ao baixar.
- Gastar bateria de forma perceptível.

## Abordagens consideradas
1. **App com VPN local (VpnService) filtrando DNS** (escolhida): funciona em qualquer Android sem root,
   pega todos os apps, permite registro e exceções. Custo: ocupa o slot de VPN do sistema.
2. DNS particular nas configurações: zero código, mas sem registro nem exceções.
3. Arquivo hosts com root: mais leve, mas exige root.

## Como funciona
- `VpnService` cria uma interface que captura só o tráfego de DNS (a rota aponta só pro IP de um DNS
  falso), então o resto da internet não passa pelo app.
- Para cada consulta DNS: se o domínio (ou um domínio pai) está na lista de bloqueio e não está na
  lista de liberados, responde com 0.0.0.0 / NXDOMAIN; senão, encaminha pro DNS real
  (padrão: 1.1.1.1) e devolve a resposta.
- Listas de bloqueio: StevenBlack hosts e HaGeZi Pro (mais HaGeZi TIF Mini desligada por padrão), baixadas e atualizadas uma vez por dia;
  o usuário pode adicionar URLs próprias. Se o download falha, mantém a última lista boa.

## Telas
- **Início**: botão grande de liga/desliga, contador de bloqueados hoje.
- **Registro**: últimas consultas (bloqueado/permitido), toque pra liberar ou bloquear o domínio.
- **Listas**: ligar/desligar listas, adicionar URL, atualizar agora.
- Notificação fixa enquanto ativo + bloco nas Configurações rápidas.

## Decidido pelo Caio
- Android, app com VPN local, nome **Safeguard**, repositório no GitHub dele.

## Decidido por mim (pode mudar)
- Kotlin, sem frameworks pesados (Views/XML simples, sem Compose), minSdk 26.
- DNS upstream padrão 1.1.1.1.
- Primeiro teste real: os apps com anúncio que o Caio usa no dia a dia.

## Fica pro construtor
- Detalhes de parsing de pacotes IP/UDP/DNS, armazenamento do registro, estrutura de pastas.
