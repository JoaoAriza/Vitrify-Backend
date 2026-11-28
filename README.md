# Vitrify — Backend

API do Vitrify, um dashboard pessoal de prospecção: busca negócios locais no Google Places,
gera sites vitrine para cada um e prepara o primeiro contato pelo WhatsApp (modo assistido,
com trava de limite). Roda **só em localhost**, para uso individual.
Especificação completa: [HANDOFF.md](HANDOFF.md). Interface:
[Vitrify-frontend](https://github.com/JoaoAriza/Vitrify-frontend).

## Stack

Java 21 · Spring Boot 4.2 (Spring Framework 7, Jackson 3) · Spring Data JPA · Flyway ·
PostgreSQL 16 (Docker) · JUnit 5 + Testcontainers.

## Pré-requisitos

- JDK 21, Maven 3.9+
- Docker Desktop
- gitleaks (o hook de pre-commit exige): `winget install Gitleaks.Gitleaks`

## Primeira vez

```powershell
Copy-Item .env.example .env              # preencha; o .env nunca vai para o git
git config core.hooksPath .githooks      # pre-commit: gitleaks + bloqueio de .env/storage
```

Chromium headless para os PNGs das vitrines (uma vez por máquina, ~100 MB, vai para
`%LOCALAPPDATA%\ms-playwright`). O app nunca baixa navegador sozinho: sem isto, as vitrines
são geradas, mas os PNGs não, e a resposta diz o comando.

```powershell
mvn exec:java -D exec.mainClass=com.microsoft.playwright.CLI -D exec.args="install --only-shell chromium"
```

FFmpeg completo para o vídeo das vitrines (não o que vem com o Playwright). O winget põe no
PATH do usuário — abra um terminal novo depois; `FFMPEG_PATH=ffmpeg` no `.env` já basta.

```powershell
winget install Gyan.FFmpeg
```

## Rodando

```powershell
docker compose up -d       # Postgres em 127.0.0.1:5435 (lê o .env)
mvn spring-boot:run        # API em 127.0.0.1:8081 (aplica as migrações do Flyway)
```

Health: <http://127.0.0.1:8081/actuator/health>.

**Primeiro acesso:** no primeiro boot (tabela de usuários vazia) o app cria o admin com
`ADMIN_EMAIL` / `ADMIN_PASSWORD` do `.env`. Depois disso o `.env` não vale mais para a senha:
troque em **Configurações** (o painel mostra um aviso até a troca).

## Auth (resumo)

| Endpoint | O que faz |
|---|---|
| `POST /api/auth/login` | `{email, password}` → abre sessão. 5 tentativas/min por IP (6ª → 429 + `Retry-After`) |
| `POST /api/auth/logout` | encerra a sessão (204) |
| `GET /api/auth/me` | usuário logado (`passwordChanged: false` = ainda é a senha do seed) |
| `PUT /api/auth/password` | `{currentPassword, newPassword}` — mínimo 12 caracteres, máximo 72 bytes |

Sessão em cookie `VITRIFY_SESSION` (HttpOnly, SameSite=Strict, 8h ociosa) e CSRF pelo cookie
`XSRF-TOKEN` + header `X-XSRF-TOKEN`. Tudo em `/api/**` e `/preview/**` exige login; erros no
formato ProblemDetail (RFC 9457).

## Clientes (resumo)

| Endpoint | O que faz |
|---|---|
| `GET /api/clients?q=&status=&page=&size=` | lista paginada; `q` busca em nome, cidade e telefone |
| `POST /api/clients` · `GET/PUT/DELETE /api/clients/{id}` | cadastro manual |
| `POST /api/clients/{id}/photo` (multipart `photo`) | foto opcional: JPEG/PNG/WebP ≤ 5 MB |
| `GET` · `DELETE /api/clients/{id}/photo` | serve / remove a foto (sempre o JPEG re-encodado) |
| `GET /api/countries` · `GET /api/locales` | países (nome pt-BR + padrões) e idiomas suportados |
| `GET /api/phone-numbers/inspect?number=&country=` | E.164, tipo (celular/fixo) e fuso pelo DDD |

No cadastro, `whatsappEnabled`, `locale` e `timeZone` em `null` = automático (pelo tipo do
telefone, pelo país e pelo país/DDD). Links (site, Instagram, Facebook) só aceitam http(s) e são
normalizados. A foto tem formato conferido pelos magic bytes, dimensões checadas antes de
decodificar (máx. 40 MP), orientação EXIF aplicada, redução para 1920 px e re-encode em JPEG sem
metadados; o arquivo vai para `../storage/uploads/{uuid}.jpg` (variável `STORAGE_DIR`).

## Vitrines (resumo)

| Endpoint | O que faz |
|---|---|
| `POST /api/clients/{id}/showcases` | gera os 3 modelos (clássico, moderno, minimal) numa versão nova + PNGs + ZIPs |
| `GET /api/clients/{id}/showcases` | todas as versões, da mais nova para a mais antiga |
| `GET /preview/{slug}` | HTML autocontido (CSS, fontes e foto em data URI), CSP sem scripts |
| `GET /api/showcases/{id}/png?device=desktop\|mobile` | PNG 1440 px ou 390 px (2x) — o que vai no WhatsApp |
| `GET /api/showcases/{id}/zip` | site estático publicável: `index.html` + `assets/` |

- **Render**: Thymeleaf standalone (`templates/showcase/`), só `th:text`/`th:href` com dado do
  cliente; o HTML não tem script e a CSP proíbe todos.
- **Idioma**: rótulos em `showcase/i18n/labels_{locale}.properties` (7 idiomas); dias da semana
  pelo Java no idioma do cliente.
- **Fontes**: woff2 latinos dos pacotes Fontsource (OFL), em `showcase/fonts/` com a licença de
  cada família — nada de Google Fonts remoto.
- **Sem foto**: gradiente das cores do tema + ícone próprio da categoria (desenhos do projeto).
- **Cores**: secundária/destaque opcionais são derivadas; toda cor de texto é escolhida pelo
  contraste (WCAG).
- **Versões**: regerar cria a versão seguinte; cada versão guarda o snapshot dos dados e uma
  cópia da foto em `../storage/showcases/{cliente}/v{n}/`, junto com PNGs e ZIPs.
- **Vídeo**: a vitrine do modelo preferido nasce com `videoStatus = PENDENTE` (ver abaixo).

## Vídeo da vitrine (resumo)

| Endpoint | O que faz |
|---|---|
| `GET /api/showcases/{id}/video?variant=master\|envio\|poster` | arquivos do vídeo pronto (atende `Range`) |
| `POST /api/showcases/{id}/video/regenerate` | volta para a fila com as tentativas zeradas (202) |

- **Quando**: depois do commit de "Gerar vitrines" (`@TransactionalEventListener`), numa fila
  de **1 thread** (Chromium + FFmpeg pesam). Ao subir o app: o que estava GERANDO vira ERRO
  ("interrompido") e PENDENTE/ERRO com menos de 3 tentativas voltam para a fila — só da
  versão mais recente de cada cliente.
- **Captura** quadro a quadro (não o `recordVideo` do Playwright): tela 390×844 em 3x, fontes
  prontas, imagens decodificadas, animações zeradas; 1 s parado → rolagem cúbica a ~700 px/s →
  1,5 s parado; 8–20 s. Os PNGs vão direto no stdin do FFmpeg (nada de quadros em disco).
- **Saídas** em `../storage/videos/{cliente}/v{n}/`:
  - `master.mp4` — 1080 px, 60 fps, libx264 slow CRF 14, sem áudio;
  - `envio.mp4` — o que vai para o cliente: 30 fps, 2 passadas, perfil Main **sem B-frames**
    (o WhatsApp no Android não toca High com B-frames), sem áudio, ≤ 15 MB. Bitrate: o da
    fórmula do HANDOFF (teto de 15 MB), limitado ao bitrate do próprio master (piso 2,5 Mbps) —
    mais bits que o master não deixa nada mais nítido, só o upload mais pesado;
  - `poster.jpg` — o primeiro quadro.
- **Validação** com `ffprobe` (codec h264, perfil Main, 0 B-frames, sem áudio, 1080 px, ≤ 15 MB);
  falhou → `ERRO` com o motivo na tela.
- **Gerar não é enviar**: o vídeo só vai para o cliente depois de `AMOSTRA_ACEITA` (regra 10).
- Uma vitrine típica leva ~1 min. Os testes de vídeo (Chromium + FFmpeg de verdade) levam
  ~3 min e são pulados se o FFmpeg não estiver instalado.

## Contato pelo WhatsApp (resumo)

Modo assistido: o app monta o link `wa.me` com o texto no idioma do cliente e **registra** o
envio; quem aperta "enviar" no WhatsApp é você (a imagem da amostra vai colada à mão).

| Endpoint | O que faz |
|---|---|
| `GET /api/clients/{id}/contact-preview?kind=&showcaseId=&templateId=` | texto pronto + bloqueios + contador do dia + janela (não registra nada) |
| `POST /api/clients/{id}/contacts` | `{kind: "TEXTO", templateId?}` → registra a conversa e devolve o link `wa.me` (o primeiro contato → 409: sai pela Fila do dia) |
| `POST /api/contacts/{id}/undo` | desfaz um envio em até 10 s |
| `GET /api/clients/{id}/contacts` | histórico de envios do cliente |
| `GET /api/clients/{id}/whatsapp-link` | link da conversa sem texto (409 antes do primeiro contato) |
| `GET` · `PUT /api/settings` | remetente (nome, empresa, assinatura), limite diário e intervalo mínimo |
| `PUT /api/settings/queue` | Fila do dia: janela do cliente, minha disponibilidade, horário de geração, diversificação e freio |
| `GET` · `POST /api/message-templates`, `PUT` · `DELETE /api/message-templates/{id}` | templates por idioma e finalidade (amostra / vídeo) |
| `POST /api/message-templates/preview` | prévia com dados de exemplo e variáveis desconhecidas |
| `GET` · `POST /api/do-not-contact`, `DELETE /api/do-not-contact/{id}` | lista de não contatar (telefone e/ou `place_id`) |
| `POST /api/clients/{id}/do-not-contact` | põe o cliente na lista (pedido de parada / LGPD) |

- **Tipos**: `AMOSTRA` (primeiro contato, com a imagem da vitrine), `TEXTO` (conversa depois
  dele, não conta no limite) e `VIDEO` — recusado com 409 até existir `AMOSTRA_ACEITA` (Fase 6).
- **Trava do primeiro contato** (`FirstContactGuard`), checada com a linha da fila do dia
  travada (`SELECT … FOR UPDATE`), então dois cliques ao mesmo tempo não furam o limite:
  não contatar · telefone sem WhatsApp · telefone/`place_id` que já recebeu amostra em outro
  cadastro · limite diário (padrão 20, teto fixo 50 no código e no banco; metade com o freio) ·
  intervalo mínimo entre primeiros contatos (padrão 3 min) · janela do cliente aberta agora e
  dentro da minha disponibilidade. "Hoje" é o dia no fuso do dono (`America/Sao_Paulo`).
- **Templates**: variáveis `{{estabelecimento}}`, `{{cidade}}`, `{{meuNome}}`,
  `{{minhaEmpresa}}`, `{{link}}`; variável desconhecida é recusada ao salvar. Seeds em pt-BR,
  pt-PT, es, en, fr, de, it (V3). Cada idioma + finalidade tem exatamente um padrão.
- **Link**: `https://wa.me/{dígitos do E.164}?text=…` com o texto em UTF-8 e espaço como `%20`
  (o `URLEncoder` é de formulário e põe `+` no lugar do espaço, que o WhatsApp mostraria no
  texto; um `+` de verdade sai como `%2B`).
- **Desfazer**: 10 s (+3 s de folga para a rede); o envio desfeito sai da contagem do dia e o
  cliente volta de `ENVIADO` para `VITRINE_GERADA` se não sobrou outra amostra ativa.

## Fila do dia (resumo)

O primeiro contato só sai por aqui: o sistema escolhe, prepara e libera um por vez; eu reviso,
clico e envio (HANDOFF §4.9).

| Endpoint | O que faz |
|---|---|
| `GET /api/queue/today` | a fila de hoje: itens (com mensagem, PNG e janela de cada um), contador X/limite, freio, próxima liberação e a lista "revisar" |
| `POST /api/queue/today/generate` | gera a fila (ou completa as vagas que sobraram) |
| `POST /api/queue/today/start` · `/pause` · `/resume` | "Iniciar dia", "Pausar envios de hoje", retomar |
| `POST /api/queue/items/{id}/skip` · `/replace` · `/move` | pular (motivo opcional), substituir pelo próximo do pool, reordenar `{position}` |
| `POST /api/queue/pin/{clientId}` | fixar no topo / "Enviar agora" da tela do cliente — entra se houver vaga no limite |
| `POST /api/queue/items/{id}/open` | revalida a trava inteira e registra o envio → `{waUrl, pngUrl, …}`; 409 com o motivo |
| `POST /api/queue/items/{id}/undo` | desfaz em até 10 s: a vaga volta e o item volta a ser a vez dele |

- **Geração**: às 07:00 (horário configurável) com o app rodando, ou na primeira abertura do dia.
  Pool: `VITRINE_GERADA` com vitrine, WhatsApp, fora do "não contatar", nunca recebeu primeiro
  contato (nem o mesmo telefone/`place_id`), com template padrão no idioma dele e janela que
  cruza com a minha disponibilidade no que resta do dia. Ordem: adiados (quem foi mais adiado
  primeiro) → score do lead → mais antigo. Diversificação: no máximo 50% do limite para a mesma
  categoria na mesma cidade. Nunca passa do limite do dia (já descontando os enviados).
- **Liberação**: depois de "Iniciar dia", **um por vez** — entre os de janela aberta agora, o que
  fecha a janela mais cedo; empate, a ordem da fila. Respeita limite e intervalo. Quem virou
  "não contatar" (ou foi contatado por outro cadastro) depois da geração sai sozinho.
- **Janelas** (`SendWindows`): janela do cliente (padrão seg–sex, 09:00–11:30 e 14:00–17:30) no
  fuso dele, cruzada com a minha disponibilidade (padrão seg–sex, 08:00–19:00 em
  `America/Sao_Paulo`). Fuso do cliente: o do cadastro → o padrão do país → o meu.
- **Virada do dia** (meia-noite no meu fuso): o que não saiu vira `ADIADO` e volta amanhã com
  prioridade; no 3º adiamento sai da seleção automática e vai para "revisar" (só volta se fixar).
- **Freio de qualidade** (`QualityBrake`): em 7 dias, ≥ 30% das respostas "sem interesse" (com
  pelo menos 5 respostas; "sem resposta" não conta) ou 2+ "bloqueou/denunciou" → o limite cai
  pela metade por 7 dias. Calculado dos resultados registrados (sem estado guardado).
- **Agendador** (`app.queue.scheduler-enabled`, a cada 15 s): gera no horário, vira o dia e
  libera o próximo mesmo sem a tela aberta. Com o PC dormindo nada se perde — a próxima chamada
  faz o mesmo, liberando um por vez (nunca vários de uma vez).

## Testes

```powershell
mvn test    # sobe um Postgres descartável via Testcontainers (Docker precisa estar ligado)
```

## Portas

| Serviço | Endereço |
|---|---|
| Backend | `127.0.0.1:8081` |
| Postgres | `127.0.0.1:5435` |

Tudo com bind explícito em `127.0.0.1` — nada fica exposto na rede local.

## Estrutura

```
src/main/java/com/joao/vitrify/   módulos por feature (auth, search, client, showcase,
                                  outreach, outcome, report, settings, shared)
src/main/resources/db/migration/  Flyway: V1 esquema, V2 países, V3 templates de mensagem
docker-compose.yml                Postgres 16
.githooks/pre-commit              gitleaks + bloqueio de .env/storage
```

Arquivos gerados pelo app (uploads, PNGs, ZIPs, vídeos) ficam em `../storage`, fora do git.

## Fases (HANDOFF §10)

| Fase | Entrega | Status |
|---|---|---|
| 0 | Setup: docker-compose, Boot 4 + Flyway, frontend com proxy | ✅ |
| 1 | Auth (sessão + CSRF, BCrypt, rate limit no login) | ✅ |
| 2 | Cadastro manual + foto + tema | ✅ |
| 3 | Vitrines (3 modelos, preview, PNG, ZIP) | ✅ |
| 3b | Vídeo da vitrine (Playwright + FFmpeg) | ✅ |
| 4 | Contato manual: telefone, idioma, templates, wa.me | ✅ |
| 4b | Fila do dia com trava de limite | ✅ |
| 5 | Busca Google Places + trava de cota | ⏳ |
| 6 | Histórico, resultado e job "sem resposta" | ⏳ |
| 7 | Relatórios + dashboard + CSV | ⏳ |
| 8 | Busca com grade (quadtree) | ⏳ |
| 9 | `vitrify-qa` (REST Assured + Playwright E2E) | ⏳ |
