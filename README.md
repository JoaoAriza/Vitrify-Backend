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
| 4 | Contato manual: telefone, idioma, templates, wa.me | ⏳ |
| 4b | Fila do dia com trava de limite | ⏳ |
| 5 | Busca Google Places + trava de cota | ⏳ |
| 6 | Histórico, resultado e job "sem resposta" | ⏳ |
| 7 | Relatórios + dashboard + CSV | ⏳ |
| 8 | Busca com grade (quadtree) | ⏳ |
| 9 | `vitrify-qa` (REST Assured + Playwright E2E) | ⏳ |
