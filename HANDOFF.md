# HANDOFF — Vitrify (início do projeto)

> Abra/cole este arquivo no chat novo. Define escopo, stack, arquitetura, modelo de
> dados e a ordem de implementação. Criado em 2026-11-27.
> **Estado: nada implementado ainda.** Existem só esta pasta, `HANDOFF.md`, `.env`,
> `.env.example` e `.gitignore`.
> **v2 (2026-11-27):** vídeo da vitrine em qualidade máxima (4.4.1) e campanhas com
> envio programado (4.9).
> **v3 (2026-11-27):** envio **só no modo assistido** (Cloud API descartada); Fila do dia com
> seleção automática dos clientes e trava de limite (4.9). Substitui o que a v2 dizia sobre
> campanhas e Cloud API.

---

## 0. Contexto rápido

**Vitrify** = dashboard pessoal de prospecção. Fluxo completo:

1. Eu informo **lugar** (país, região, cidade) + **tipo de estabelecimento**.
2. O sistema consulta a **Google Places API (New)** e abre os resultados **numa aba nova**.
3. Importo o lead (ou cadastro manualmente), completo dados, **cores do tema** e **foto opcional**.
4. O sistema gera **sites vitrine em mais de um modelo** (com ou sem foto).
5. O sistema gera o **link de WhatsApp** para o telefone do cadastro, com **mensagem pronta
   no idioma do país do cliente**.
6. Todo dia o sistema monta a **Fila do dia**: escolhe quais clientes abordar (até o **limite
   diário**) e libera um por vez no horário comercial do país de cada cliente; eu envio com
   1 clique (**modo assistido**, 4.9).
7. O **vídeo** da vitrine fica salvo internamente e só é enviado quando o cliente **aceita a amostra**
   — a não ser no jeito "texto + vídeo" do primeiro contato (Configurações), em que ele vai já na
   primeira mensagem (teste de dez/2026, regra 10).
8. Registro envio, resposta, **aceite/recusa**, motivo, valor → **histórico** → **relatórios**.

- **Nome**: *vitrine* + *vitrify* ("vitrificar", do latim *vitrum*, vidro). Provisório.
- **Execução**: **somente localhost, uso individual** (só o dono). Sem deploy.
- **Inspiração**: app.prospecta.business (não analisado por dentro — é SPA fechada).
- **Mesmo dono e padrão do** `C:\Projetos\Cyberaudit` (Backend Spring + Frontend React/Vite
  + projeto de QA separado).

---

## 1. Regras que valem pra tudo (não negociar)

1. **Tudo em `127.0.0.1`**: `server.address=127.0.0.1` no Spring e portas do Docker com
   bind explícito (`"127.0.0.1:5435:5432"`). Sem isso o app/banco ficam expostos na rede local.
2. **Chave do Google só no backend**, lida do `.env`. Nunca no frontend, nunca em log, nunca no git.
3. **Trava de cota antes de toda chamada ao Google** (hard stop configurável). Alerta de orçamento
   do Google só avisa, não bloqueia.
4. **Testes nunca chamam a API real** do Google (WireMock com fixtures).
5. **Segredos só no `.env`** (gitignored). `.env.example` sem valores. `gitleaks` no pre-commit.
6. **Thymeleaf: proibido `th:utext` com dado de cliente/Google** — nome de estabelecimento vindo
   do Maps é entrada não confiável (XSS na vitrine).
7. **Nunca usar fotos do Google Places** na vitrine (licença/atribuição). Só a foto que eu subir
   ou o fallback sem foto.
8. **WhatsApp só no modo assistido**: o sistema prepara, eu envio. Proibido envio automático —
   nem libs não oficiais (Baileys, whatsapp-web.js, Evolution API, WPPConnect etc.) nem
   WhatsApp Cloud API. Todo primeiro contato passa pela Fila do dia e pela trava de limite (4.9).
9. Commits pequenos, mensagem em PT-BR, nunca commitar `.env` nem `storage/`.
10. **Vídeo só sai antes de `AMOSTRA_ACEITA` no jeito "texto + vídeo" do primeiro contato.** Nos
    outros dois jeitos (texto + imagem, só texto) fica salvo até o cliente aceitar a amostra. O
    jeito "texto + vídeo" foi pedido pelo dono em 09/12/2026 como teste (V29); continua assistido e
    pela Fila do dia, com a mesma trava de limite.

---

## 2. Stack (decidida)

| Camada | Escolha | Motivo |
|---|---|---|
| Linguagem | **Java 21 LTS** | Mesmo do Cyberaudit; 25 LTS é opcional, ganho irrelevante aqui |
| Framework | **Spring Boot 4.1.x** (4.2.x se já GA no start.spring.io) | 3.5 saiu do suporte OSS em 30/06/2026 — não começar projeto novo nele |
| Web | Spring MVC + **RestClient** (chamadas ao Google) | Simples, testável com WireMock |
| Segurança | **Spring Security 7, sessão (cookie HttpOnly) + CSRF**, BCrypt, **Bucket4j** no login | Ver "descartados" sobre JWT |
| Banco | **PostgreSQL 16** (Docker) + Spring Data JPA + **Flyway** | Relatórios em SQL agregado; mesmo do Cyberaudit |
| Telefone | **libphonenumber** (Google) | Normalizar E.164 e detectar celular vs fixo |
| Vitrine | **Thymeleaf** (engine standalone, fora do MVC) | Gera HTML autocontido/exportável |
| Imagens | **Thumbnailator** + **TwelveMonkeys imageio-webp** | Re-encode (remove EXIF), redimensiona, lê WebP |
| Print da vitrine | **Playwright for Java** (Chromium headless) | PNG desktop/mobile para mandar no WhatsApp |
| Vídeo da vitrine | **Playwright Java (captura quadro a quadro) + FFmpeg (libx264)** | Qualidade máxima e resultado sempre igual (4.4.1) |
| Envio | **Modo assistido**: `wa.me` + Clipboard API (PNG) + notificações do navegador | Sem custo e sem depender de aprovação da Meta (4.9) |
| Docs da API | springdoc-openapi (versão compatível com Boot 4) | Opcional |
| Frontend | **React 19 + TypeScript + Vite + React Router + TanStack Query + axios + react-hook-form + zod + Recharts + Vitest** | Mesma stack do `Cyberaudit\Frontend` — zero curva |
| Estilo | CSS Modules + variáveis CSS (sem lib de UI pesada) | |
| Testes backend | JUnit 5, AssertJ, Mockito, **Testcontainers** (Postgres), **WireMock** | |
| QA (fase final) | Projeto `vitrify-qa`: **REST Assured + JUnit 5** e **Playwright Java** (E2E) | Mesmo padrão do `cyberaudit-qa` e da trilha de QA |

**Atenção Boot 4**: Spring Framework 7, Spring Security 7 e **Jackson 3 (pacote `tools.jackson`)**.
Exemplos da internet escritos para Boot 3 podem não compilar — conferir imports.

**Descartados (com motivo):**
- **JWT** — single-user, mesma origem. Sessão com cookie HttpOnly + CSRF é mais simples e mais
  segura (JWT em `localStorage` amplia superfície de XSS e complica revogação). Sem ganho aqui.
- **Kafka / microserviços** — sem volume nem eventos que justifiquem. Monólito modular.
- **H2** — SQL de relatório diverge do Postgres; Testcontainers resolve os testes.
- **LLM no MVP** — mensagens e textos vêm de templates fixos por idioma (custo zero, previsível).
- **Libs não oficiais de WhatsApp** — violam os termos do WhatsApp; envio frio em lote por elas
  é o padrão clássico de banimento do número.
- **WhatsApp Cloud API** — custo por mensagem (marketing para o Brasil ≈ US$ 0,0625) e a
  política da Meta exige opt-in de quem recebe. Para 20–40 primeiros contatos por dia, o modo
  assistido custa ~10 min/dia e nada em dinheiro.
- **`recordVideo` do Playwright** — reduz o vídeo para caber em 800×800 por padrão e não deixa
  controlar a compressão; a captura quadro a quadro é superior (4.4.1).
- **Thymeleaf + HTMX no dashboard** — perderia a stack React que já domino e o Recharts.

**Repositório** (alterado em 2026-11-27): **dois repositórios**, como no Cyberaudit —
`Vitrify-backend` (pasta `Backend\`) e `Vitrify-frontend` (pasta `Frontend\`). A raiz `Vitrify\`
não é um repositório. Este HANDOFF fica no backend. (A ideia original era um monorepo.)

---

## 3. Estrutura e portas

```
C:\Projetos\Vitrify\          (pasta comum, não é repositório)
├── Backend\                  repo Vitrify-backend (Spring Boot — groupId com.joao, pacote com.joao.vitrify)
│   ├── HANDOFF.md
│   ├── .env                  (segredos — gitignored)
│   ├── .env.example
│   ├── docker-compose.yml    (postgres)
│   └── .githooks\            (pre-commit com gitleaks)
├── Frontend\                 repo Vitrify-frontend (React + Vite; .githooks\ próprio)
├── storage\                  (uploads, PNGs, ZIPs, vídeos — fora dos dois repos)
└── vitrify-qa\               (fase final)
```

**Portas** (escolhidas para não colidir com o Cyberaudit, que usa Postgres em 5434):

| Serviço | Porta |
|---|---|
| Backend | `127.0.0.1:8081` |
| Frontend (Vite dev) | `127.0.0.1:5174` (proxy `/api` e `/preview` → 8081) |
| Postgres | `127.0.0.1:5435` |

**Backend — pacotes por feature:**

```
com.joao.vitrify
├── auth        login, seed do admin, rate limit, troca de senha
├── search      busca, GooglePlacesProvider, grid, trava de cota, retenção
├── client      cadastro, foto, tema
├── showcase    templates, render, preview, PNG, ZIP
├── outreach    telefone, idioma, templates, wa.me, Fila do dia, trava de limite, não-contatar
├── outcome     aceite/recusa, funil, job de "sem resposta"
├── report      consultas agregadas, export CSV
├── settings    configurações do dono
└── shared      config, erros (ProblemDetail), i18n, utilidades
```

**Spring Boot lendo o `.env`**: `spring.config.import=optional:file:.env[.properties]`
(o docker compose lê o mesmo arquivo, na raiz do repositório do backend).

---

## 4. Funcionalidades

### 4.1 Login (single-user, já preparado para mais)

- **Seed no primeiro boot**: se `app_user` estiver vazia, cria o admin com `ADMIN_EMAIL` /
  `ADMIN_PASSWORD` do `.env`, senha em **BCrypt**. Nunca logar a senha nem o hash.
- Endpoints: `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me`,
  `PUT /api/auth/password`.
- Sessão: timeout 8h ocioso; cookie `HttpOnly`, `SameSite=Strict`.
- CSRF: `CookieCsrfTokenRepository` (cookie `XSRF-TOKEN`) + axios enviando `X-XSRF-TOKEN`.
- **Bucket4j**: 5 tentativas/min por IP; erro genérico ("credenciais inválidas").
- Tela de troca de senha em Configurações (mínimo 12 caracteres). A senha do seed é fraca —
  o app deve exibir um aviso no dashboard enquanto ela não for trocada (`password_changed_at` nulo).
- Coluna `role` já existe (`ADMIN`) para multiusuário futuro sem migração dolorosa.
- Todas as rotas `/api/**` e `/preview/**` exigem login.

### 4.2 Busca de estabelecimentos (Google Places API (New))

**Formulário**: País (select ISO 3166-1), Estado/Região, Cidade, Bairro (opcional),
Tipo de estabelecimento (select com lista curada + texto livre), filtros: só sem site,
só com telefone, nota mínima, mínimo de avaliações.

**Fluxo:**
1. Clique em "Buscar" → o frontend **abre a aba nova de forma síncrona no próprio clique**
   (`const tab = window.open('/buscas/carregando', '_blank')`) — se abrir depois do `await`,
   o bloqueador de pop-up barra. Sem `noopener` aqui (precisa da referência da aba).
2. `POST /api/searches` → retorna `id` → `tab.location.href = '/buscas/' + id`.
3. Backend registra a busca (`RUNNING`), checa a cota, executa de forma assíncrona
   (`@Async` + virtual threads), persiste resultados, marca `DONE`/`FAILED`.
4. A aba faz polling em `GET /api/searches/{id}` a cada 2s até concluir.
5. Tela de resultados: tabela com nome, endereço, telefone, tipo do telefone, site, **badge**
   (Sem site / Só rede social / Tem site), nota, nº de avaliações, link Google Maps, **score**;
   ordenar/filtrar; **"Importar"** (abre o cadastro pré-preenchido) e importação em lote;
   **"Descartar"**.
6. Marcar resultados já vistos/contatados em buscas anteriores ("já contatado em 12/11")
   via tabela `known_place` — evita abordar o mesmo negócio duas vezes.
7. Rodapé obrigatório na tela: **"Dados: Google Maps"** (atribuição exigida quando os dados
   aparecem sem mapa do Google).

**Chamada (Text Search):**
- `POST https://places.googleapis.com/v1/places:searchText`
- Headers: `X-Goog-Api-Key`, `X-Goog-FieldMask`.
- Body: `textQuery` (ex.: `"padaria Zona 7, Maringá, PR, Brasil"`), `includedType` quando o tipo
  estiver mapeado (+ `strictTypeFiltering: true`), `languageCode` = idioma do país,
  `regionCode` = ISO do país, `pageSize: 20`, `pageToken` em loop (máx. 3 páginas = 60 resultados).
- **Field mask** (SKU **Text Search Enterprise**: 1.000 req/mês grátis, depois US$ 35/1.000):
  ```
  places.id,places.displayName,places.formattedAddress,places.addressComponents,
  places.primaryType,places.businessStatus,places.internationalPhoneNumber,
  places.websiteUri,places.rating,places.userRatingCount,
  places.regularOpeningHours,places.googleMapsUri,places.location,nextPageToken
  ```
  **Proibido** adicionar `places.reviews` (sobe para Enterprise + Atmosphere, US$ 40) ou baixar
  mídia de `photos` (SKU Photos, US$ 7/1.000 e não usamos foto do Google).
- Cobrança é **por requisição** (até 20 lugares cada) — nunca chamar Place Details por lead
  (US$ 20/1.000 lugares, ~10x mais caro).
- Retry com backoff exponencial em 429/5xx (máx. 3). Se `pageToken` retornar `INVALID_ARGUMENT`,
  aguardar 2s e repetir uma vez.

**Lista curada de tipos (label PT → tipo Places)** — validar contra a tabela de tipos do
Places (New) antes de fixar: restaurante `restaurant`, pizzaria `pizza_restaurant`,
hamburgueria `hamburger_restaurant`, padaria `bakery`, cafeteria `cafe`, sorveteria
`ice_cream_shop`, barbearia `barber_shop`, salão de beleza `beauty_salon`, cabeleireiro
`hair_salon`, manicure `nail_salon`, academia `gym`, dentista `dentist`, clínica veterinária
`veterinary_care`, pet shop `pet_store`, oficina mecânica `car_repair`, lava-rápido `car_wash`,
floricultura `florist`, loja de roupas `clothing_store`, imobiliária `real_estate_agency`,
contabilidade `accounting`, advocacia `lawyer`, eletricista `electrician`, encanador `plumber`.

**Score do lead (0–100)**: sem site +40; site é rede social (instagram.com, facebook.com,
linktr.ee, wa.me) +30; telefone celular +20; `userRatingCount ≥ 20` +10.
Só `businessStatus = OPERATIONAL`.

**Trava de cota:**
- Toda chamada grava em `api_usage_log` (api, sku, status HTTP, busca, nº de resultados).
- Antes de cada chamada: contar o mês corrente por SKU; se `≥ MAPS_MONTHLY_LIMIT_ENTERPRISE`
  (default 900) → bloqueia e a UI mostra o motivo.
- Widget no dashboard: "Uso do mês: X / 1.000 (limite local 900) — custo estimado US$ Y".

**Retenção:** job diário apaga `search_result` não importados com mais de 30 dias.
`known_place` (só `place_id` + status) fica para sempre — `place_id` é o único dado que os
termos permitem guardar indefinidamente.

**Fase 8 — cobertura total por grade** (Text Search devolve no máximo 60 por consulta):
Geocoding API (Essentials, 10.000/mês grátis) → viewport da cidade → retângulos em
`locationRestriction.rectangle` → célula que retornar 60 é dividida em 4 (quadtree,
profundidade máx. 4) → dedupe por `place_id`. **Antes de executar, mostrar estimativa**
("até N requisições — confirmar").

### 4.3 Cadastro do cliente

Origem `MAPS` (importado) ou `MANUAL` (indicação). Campos:

| Grupo | Campos |
|---|---|
| Identificação | nome do estabelecimento*, categoria*, `place_id` (se veio do Maps), busca de origem |
| Local | país*, região, cidade*, endereço |
| Contato | telefone* (normalizado E.164), tipo do telefone (calculado), WhatsApp habilitado (calculado + override manual), e-mail, site atual, Instagram, Facebook |
| Conteúdo | slogan/descrição curta, "sobre", serviços/produtos (lista: nome, descrição opcional, preço opcional), horário por dia da semana |
| Idioma | padrão do país; override manual (países multilíngues) |
| Tema | cor primária*, secundária, destaque (input color + hex), modo claro/escuro, par de fontes (lista curada), modelo preferido |
| Foto | **opcional** — JPEG/PNG/WebP ≤ 5 MB |
| Outros | observações, status (calculado pelo funil) |

- **Upload**: validar magic bytes (não confiar no Content-Type), re-encodar para JPEG
  (remove EXIF/metadados e payloads embutidos), redimensionar para máx. 1920 px, nome = UUID,
  salvar em `storage/uploads/`. Nunca servir o arquivo original.
- **Contraste**: calcular luminância e escolher texto branco ou escuro sobre a cor primária
  para manter WCAG AA (≥ 4.5:1). Avisar se secundária/destaque não tiverem contraste.
- Paletas sugeridas por categoria (atalho, não obrigatório).

### 4.4 Geração das vitrines (mais de um modelo)

- **3 modelos no MVP**:
  - `classico` — hero com foto (ou gradiente), sobre, serviços em lista, horário, contato,
    botão WhatsApp flutuante.
  - `moderno` — hero dividido, cards de serviço, CTA forte.
  - `minimal` — página única, tipografia grande; o que melhor funciona **sem foto**.
- Botão **"Gerar vitrines"** → gera os 3 de uma vez → grade de previews lado a lado (iframe)
  + "abrir em nova aba" (`/preview/{slug}`).
- **Sem foto**: hero com gradiente das cores do tema + ícone SVG próprio da categoria
  (nada de IP de terceiros).
- **Rótulos da vitrine no idioma do cliente** ("Serviços"/"Services"/"Servicios"…) via
  `messages_{locale}.properties` do template.
- **Fontes self-hosted** (woff2 de fontes OFL embutidas no export) — não usar Google Fonts
  remoto (problema de GDPR para clientes da UE).
- Render via `TemplateEngine` standalone (`ClassLoaderTemplateResolver`, `templates/showcase/`).
  Dois modos: **INLINE** (CSS e foto em data URI — usado no preview e no print) e **EXPORT**
  (assets relativos — usado no ZIP).
- **Versionamento**: regerar cria nova versão; o envio registra qual versão foi mandada.
- **Saídas**:
  1. Preview local.
  2. **PNG desktop (1440px) e mobile (390px)** com Playwright Java usando `page.setContent(html)`
     no modo INLINE (sem precisar de sessão) → é isso que vai no WhatsApp, porque o link
     localhost não abre no celular do cliente.
  3. **ZIP estático** (`index.html` + assets) para publicar no futuro.
  4. **Vídeo de rolagem** do modelo preferido — ver 4.4.1.
- Interface `PublishTarget` com implementação `LocalOnly` agora. Publicação pública
  (ex.: Worker na Cloudflare) fica **fora do escopo**, mas o `slug` já existe para isso.
- Meta: responsivo mobile-first, Lighthouse ≥ 90 em performance e acessibilidade.

### 4.4.1 Vídeo da vitrine (qualidade máxima)

- **Um vídeo por cliente**, do modelo preferido (não dos 3). Regerar a vitrine invalida o vídeo
  (volta a `PENDENTE`).
- **Captura quadro a quadro** (não usar `recordVideo`):
  - Viewport 390×844 com `deviceScaleFactor: 3` → quadros de 1170×2532. Capturar acima da
    resolução final e reduzir para 1080 px (supersampling) deixa o texto mais nítido.
  - Preparar a página antes do 1º quadro: `await document.fonts.ready`; `img.decode()` em todas
    as imagens; injetar CSS que zera `animation`/`transition`, esconde a scrollbar e força
    `scroll-behavior: auto`. Resultado determinístico: mesmo HTML = mesmo vídeo.
  - Roteiro: 1,0 s parado no topo → rolagem com easing cúbico in-out a ~700 px CSS/s →
    1,5 s parado no rodapé. Duração total limitada a 8–20 s.
  - Por quadro: `window.scrollTo(0, y)` → `page.screenshot()` (PNG em memória) → **pipe direto
    no stdin do FFmpeg** (`-f image2pipe -c:v png -i -`). Não gravar PNGs em disco
    (~900 quadros ≈ 1–2 GB).
- **Saídas:**
  - `master.mp4` (arquivo, sem limite de tamanho): 1080 px de largura, **60 fps**,
    `libx264 -preset slow -crf 14`, `yuv420p`, `+faststart`, sem áudio. **Não fica guardado**
    (dez/2026, V30): é apagado assim que o envio e a capa saem dele e passam na validação.
  - `envio.mp4` (o que vai para o cliente): derivado do master; 1080 px, **30 fps**,
    **2 passadas** com bitrate calculado para ≤ 15 MB (upload rápido e folga para os limites
    de mídia do WhatsApp); **`-profile:v main -bf 0`** — o WhatsApp no Android não reproduz
    H.264 High com B-frames; sem áudio. 30 fps aqui dá mais bits por quadro sob o teto de
    tamanho → texto mais nítido. Ao anexar no WhatsApp, marcar **HD** se a opção aparecer
    (o app recomprime vídeo enviado como mídia).
  - `poster.jpg` (1º quadro) para a UI.
- Comandos de referência (`-f null -` funciona igual no Windows):
  ```
  # master, lendo os quadros do pipe
  ffmpeg -f image2pipe -framerate 60 -c:v png -i - \
    -vf "scale=1080:-2:flags=lanczos,format=yuv420p" \
    -c:v libx264 -preset slow -crf 14 -an -movflags +faststart master.mp4

  # envio: B (kbps) = floor(0.95 * 15 * 8388.608 / duracao_em_segundos)
  ffmpeg -y -i master.mp4 -vf fps=30 -c:v libx264 -preset slow -profile:v main -bf 0 \
    -pix_fmt yuv420p -b:v ${B}k -pass 1 -passlogfile <tmp>/p -an -f null -
  ffmpeg -i master.mp4 -vf fps=30 -c:v libx264 -preset slow -profile:v main -bf 0 \
    -pix_fmt yuv420p -b:v ${B}k -pass 2 -passlogfile <tmp>/p -an -movflags +faststart envio.mp4
  ```
- **Validação automática** com `ffprobe` depois de gerar: codec h264, perfil Main, sem B-frames,
  sem áudio, `envio.mp4` ≤ 15 MB. Falhou → `ERRO` com o motivo.
- **Fila**: evento depois do commit da vitrine (`@TransactionalEventListener(AFTER_COMMIT)`) →
  executor de **1 thread** (Chromium + FFmpeg pesam). Ao subir o app, reprocessa `PENDENTE` e
  `ERRO` com menos de 3 tentativas. Estimativa: 3–6 min por vídeo (não medido).
- Armazenamento: `storage/videos/{clientId}/v{versao}/`: `envio.mp4` (~12 MB) e `poster.jpg`.
- **Limpeza** (dez/2026, V30; `VideoCleanup`, ao subir e de hora em hora): de quem saiu do funil
  (recusou, sem resposta, sem WhatsApp, "não contatar") há mais de 1 dia, os arquivos do vídeo
  saem e a vitrine volta a "sem vídeo" (`video_discarded_at` guarda quando, e a tela explica).
  Mesmo HTML = mesmo vídeo: "Gerar vídeo" refaz igual se o cliente voltar. O vídeo sendo gerado
  fica. Motivo: com o primeiro contato com vídeo são ~20 vídeos por dia (~23 MB cada com o master).
- **Nunca enviado antes de `AMOSTRA_ACEITA`** (regra 10 e 4.9).

### 4.5 Contato pelo WhatsApp no idioma do país

- **Telefone**: libphonenumber `parse(numero, paisDoCliente)` → E.164. `getNumberType()`:
  `MOBILE`/`FIXED_LINE_OR_MOBILE` → WhatsApp habilitado; `FIXED_LINE` → aviso
  "provável fixo, sem WhatsApp" (override manual). No Brasil muita ficha do Google tem fixo.
- **Idioma**: tabela `country_locale` (seed):
  BR→`pt-BR`; PT/AO/MZ→`pt-PT`; ES, MX, AR, CO, CL, PE, UY, PY, BO, EC, VE→`es`;
  US, GB, IE, CA, AU, NZ→`en`; FR, LU→`fr`; BE→`fr` (alt `nl`); CH→`de` (alt `fr`, `it`);
  DE, AT→`de`; IT→`it`. País sem mapeamento → `en`. Override no cadastro.
- **Templates de mensagem**: tabela `message_template` (idioma, nome, corpo, padrão).
  Variáveis `{{estabelecimento}}`, `{{cidade}}`, `{{meuNome}}`, `{{minhaEmpresa}}`, `{{link}}`
  (vazio enquanto for só localhost). Substituição simples; variável desconhecida = erro no editor.
  Editor com preview em Configurações. Seed: um template por idioma suportado
  (`pt-BR`, `pt-PT`, `es`, `en`, `fr`, `de`, `it`) — traduções curtas e naturais, sem promessa
  exagerada. Base `pt-BR`:
  > Olá! Tudo bem? Meu nome é {{meuNome}} e desenvolvo sites para negócios locais.
  > Vi o perfil de {{estabelecimento}} no Google Maps e preparei, sem compromisso, uma prévia
  > de como poderia ficar o site de vocês — segue a imagem. Se fizer sentido, ajusto com as
  > informações e fotos reais. Posso te mostrar mais?
- **Link**: `https://wa.me/{e164SemMais}?text={mensagem}`. `URLEncoder` troca espaço por `+`;
  substituir `+` por `%20` antes de montar o link.
- Botão **"Abrir WhatsApp"** (aba nova) → registra `contact_attempt` (`ENVIADO`, data/hora,
  versão da vitrine, template, idioma, mensagem renderizada) com "desfazer" por 10s.
  Botão "Baixar PNG" ao lado. **Primeiro contato só sai pela Fila do dia** (4.9): no cadastro,
  para quem nunca foi contatado, o botão vira "Enviar agora" e passa pela mesma trava.
- **Lista "não contatar"** (telefone ou `place_id`): bloqueia link e importação — atende opt-out (LGPD).

### 4.6 Histórico e resultado

- **Funil**: `NOVO → VITRINE_GERADA → NA_FILA → ENVIADO → RESPONDEU → AMOSTRA_ACEITA →
  VIDEO_ENVIADO → FECHADO`. Saídas laterais a qualquer momento depois de `ENVIADO`:
  `RECUSOU`, `SEM_RESPOSTA` ou `SEM_WHATSAPP`. `AMOSTRA_ACEITA` = o cliente gostou da prévia
  (libera o vídeo); `FECHADO` = virou venda; `SEM_WHATSAPP` = o número não tem WhatsApp e a
  mensagem não saiu (marca o telefone sem WhatsApp, fica fora das taxas e do freio e devolve a
  vaga do dia).
- `SEM_RESPOSTA` automático após N dias sem atualização (`@Scheduled` diário; N em
  Configurações, default 7).
- **Registrar resultado**: amostra aceita, fechou, recusou ou WhatsApp não disponível; data; motivo da recusa (`JA_TEM_SITE`, `PRECO`,
  `SEM_INTERESSE`, `RECEBE_MUITAS_OFERTAS`, `FAZ_COM_IA`, `SEM_TEMPO_AGORA`, `NAO_E_O_DONO`, `BLOQUEOU_OU_DENUNCIOU`, `OUTRO` + texto), valor fechado + moeda
  (opcional; moeda padrão do país), modelo escolhido pelo cliente, notas.
- **Tela "Respostas"**: quem recebeu o primeiro contato, com a resposta registrada em um clique e a
  data real dela; dá para desfazer por 24 h.
- **Timeline por cliente** com todas as interações.
- Agregações "quantos aceitaram / recusaram" por **busca (campanha)**, país, cidade,
  categoria, modelo e período.

### 4.7 Relatórios (dashboard)

Filtros globais: período, país, cidade, categoria, modelo, busca.

- **KPIs**: buscas, leads encontrados, cadastrados, vitrines geradas, enviados, taxa de
  resposta, **taxa de aceite da amostra**, **taxa de fechamento**, recusas, valor fechado.
- **Funil** (encontrados → cadastrados → vitrine → enviados → responderam → aceitaram a
  amostra → fecharam).
- **Aceite por dimensão**: país, cidade, categoria, modelo de vitrine (qual modelo converte mais).
- **Motivos de recusa** (barras).
- **Série temporal** (semana/mês) de enviados × aceitos.
- **Tempo médio** até resposta e até fechamento.
- **Taxa de resposta por dia da semana e hora do envio** (quando abordar).
- **Uso da API do Google**: requisições por SKU no mês × cota grátis, custo estimado, histórico.
- **Fila do dia**: selecionados × enviados × pulados × adiados por dia; uso do limite
  (X/limite); acionamentos do freio de qualidade; tempo médio entre liberação e envio.
- **Export CSV** dos meus dados (cadastros/envios/resultados) — nunca exportar resultado bruto
  de busca.
- Implementação: SQL agregado no módulo `report` (com índices); gráficos com Recharts.

### 4.8 Configurações

Meu nome, minha empresa, assinatura, templates de mensagem, limites de cota, dias para
"sem resposta", idioma fallback, lista "não contatar", troca de senha. Fila do dia:
limite diário (1–50), intervalo mínimo, limite por hora, janela do cliente, minha disponibilidade, horário de
geração, diversificação por categoria/cidade e parâmetros do freio de qualidade.

### 4.9 Fila do dia — envio assistido com trava de limite

**Decisão**: envio **só no modo assistido** — o sistema escolhe, prepara e libera; eu clico e
envio. Cloud API da Meta descartada (custo por mensagem + política exige opt-in de quem recebe).

**Como funciona o dia**
1. **Geração** — às 07:00 se o app estiver rodando, ou na primeira abertura do dia: o sistema
   escolhe quais clientes abordar hoje (regras abaixo), até o limite diário.
2. **Revisão** — vejo a fila com a prévia da mensagem e da amostra de cada um. Posso **pular hoje**,
   **substituir** (puxa o próximo elegível do pool), **fixar** um cliente específico (entra se
   houver vaga) e reordenar.
3. **"Iniciar dia"** — a partir daí o sistema **libera um item por vez** (ordem de liberação
   abaixo), com notificação do navegador e contador fixo no topo:
   `Enviados hoje 7/20 · próximo em 2:13`.
4. **Envio em 1 clique** — "Abrir WhatsApp" copia o **PNG da amostra para a área de
   transferência** (Clipboard API com `image/png`; localhost conta como contexto seguro) e abre
   o `wa.me` com o texto no idioma do cliente → envio o texto, `Ctrl+V` cola a imagem, envio.
   Registra `ENVIADO` com "desfazer" por 10 s.
   **Três jeitos de primeiro contato** (Configurações; cada envio guarda o seu, e o relatório
   compara): texto + imagem (padrão, acima); só texto (pede para mandar o vídeo); texto + vídeo
   (V29). No jeito com vídeo, a Fila pede o vídeo de cada cliente que entra nela (um por vez, na
   fila de vídeos) e só libera o envio com o `envio.mp4` pronto; o clique **baixa o vídeo** (o
   navegador não copia vídeo para a área de transferência) e abre a conversa → envio o texto e
   anexo o vídeo.
5. **Fim do dia** — 00:00 no meu fuso: itens não enviados viram `ADIADO` e voltam com prioridade
   amanhã; a fila fecha.

**Quem entra no pool (todas as condições)**
- status `VITRINE_GERADA` com PNG pronto (o vídeo não é pré-requisito);
- telefone válido com WhatsApp habilitado;
- fora da lista "não contatar" (telefone e `place_id`);
- **nunca recebeu primeiro contato**: nenhum `contact_attempt` `AMOSTRA` não desfeito, nem para o
  mesmo telefone ou `place_id` em outro cadastro;
- existe template de mensagem para o idioma do cliente;
- hoje é dia útil no fuso do cliente **e** a janela dele cruza com a minha disponibilidade
  (cliente sem sobreposição com o meu horário fica para quando houver).

**Quem é escolhido (ordem de prioridade)**
1. **Adiados de dias anteriores** — no máximo 2 adiamentos; no 3º, sai da seleção automática e
   vai para a lista "revisar".
2. **Score do lead**, maior primeiro (4.2).
3. **Mais antigo no pool** primeiro (cadastro não envelhece esquecido).
4. **Diversificação** — no máximo 50% do limite do dia para a mesma categoria na mesma cidade
   (evita abordar 10 padarias vizinhas no mesmo dia; elas conversam entre si). Configurável.

**Ordem de liberação durante o dia**
- Entre os itens com janela aberta agora, libera primeiro o que **fecha a janela mais cedo**
  (ex.: Portugal antes do Brasil); empate → ordem da fila.
- Janela do cliente: o **horário de funcionamento do cadastro**, no fuso dele (dia sem horário =
  fechado; faixa que passa da meia-noite continua no dia seguinte). Sem horário no cadastro, a
  janela padrão: dias úteis, 09:00–11:30 e 14:00–17:30 no fuso dele (a fila avisa "janela
  padrão"). Minha disponibilidade padrão: dias úteis, 08:00–19:00 `America/Sao_Paulo`. A janela
  padrão e a disponibilidade são configuráveis.
- Fuso do cliente: `time_zone` (IANA) no cadastro — campo de fuso do Places (`timeZone` ou
  `utcOffsetMinutes`; conferir no field mask, o SKU já é Enterprise) ou Time Zone API
  (Essentials, 10.000/mês grátis). País com um fuso só usa o padrão do país; na Austrália vale o
  estado (o celular não diz a região).
- App desligado ou PC dormindo: nada acontece; ao voltar, continua liberando **um por vez** —
  nunca vários de uma vez.

**Trava de limite (no backend, não só na tela)**
- **Limite diário de primeiros contatos**: padrão **20**, ajustável de 1 a 50 em Configurações.
  **Teto de 50 fixo no código** — passar disso exige mudar o código, de propósito. Envio para
  número que ficou "WhatsApp não disponível" não conta (a mensagem não saiu; decisão do dono em
  05/12/2026): a vaga volta, e "Completar fila" traz mais um. Também não conta na diversidade.
- **Intervalo mínimo** entre primeiros contatos: padrão **3 min**.
- **Limite por hora** (dez/2026, V31): padrão **5**, de 0 (sem limite) a 50 em Configurações. Vale
  para qualquer janela de 60 minutos, não para a hora do relógio, com a mesma conta do limite
  diário. Com 3 min de intervalo cabiam 20 conversas novas numa hora, e o WhatsApp do dono começou
  a ser restringido (18 em uma hora em 17/12). O total do dia não muda, só se espalha; o freio de
  qualidade não mexe nele.
- Conta todo primeiro contato (`kind = AMOSTRA`), de qualquer tela. **Não contam**: resposta para
  quem já respondeu, envio do vídeo, mensagens de negociação.
- O endpoint que gera o link revalida tudo (limites, intervalo, janelas, "não contatar", já
  contatado) numa transação com `SELECT … FOR UPDATE` na linha da fila do dia → duas abas ou
  chamada direta à API não furam a trava. Recusa com `409` e o motivo.
- "Desfazer" (10 s) devolve a vaga; depois disso o envio conta.
- Botão **"Pausar envios de hoje"**.

**Freio automático por qualidade**
- Se nos últimos 7 dias eu marcar **2 ou mais** `BLOQUEOU_OU_DENUNCIOU` → o limite cai pela
  metade por 7 dias e aparece um alerta para revisar mensagem/segmentação.
- **Recusa educada não conta** (V34, decisão de 22/12): responder "não" não ameaça o número. Com um
  percentual acima de 0 nas Configurações (era 30%), `SEM_INTERESSE`, `RECEBE_MUITAS_OFERTAS` e
  `FAZ_COM_IA` voltam a ligar o freio, a partir de 5 respostas na semana.

**Vídeo depois do aceite (fora do limite)**
- Painel **"Vídeos a enviar"**: clientes em `AMOSTRA_ACEITA` com `envio.mp4` pronto.
- "Enviar vídeo" → baixa o `envio.mp4` e abre a conversa (`wa.me` com texto curto no idioma do
  cliente) → anexo e envio → status `VIDEO_ENVIADO`.
- Vídeo ainda não pronto (`GERANDO`/`ERRO`) → botão desabilitado com o motivo.
- Quem recebeu o vídeo no primeiro contato (jeito "texto + vídeo") não entra no painel.

**Número usado**
- **Número dedicado** com o app **WhatsApp Business** (chip separado do pessoal): se a abordagem
  fria gerar bloqueios, o número pessoal fica protegido; e ganho etiquetas e respostas rápidas.
- O WhatsApp Desktop/Web **deste PC** precisa estar logado nesse número — se estiver no pessoal,
  o `wa.me` abre a conversa no pessoal.

---

## 5. Modelo de dados (Flyway `V1__init.sql`)

```
app_user          id uuid pk, email unique, password_hash, role, password_changed_at,
                  created_at, last_login_at
app_settings      id (=1), sender_name, sender_company, signature, no_response_days,
                  fallback_locale, maps_monthly_limit_enterprise, maps_monthly_limit_essentials,
                  daily_send_cap (1–50), min_send_interval_s, client_window jsonb,
                  owner_availability jsonb, queue_generation_time, diversity_max_pct,
                  brake_refusal_pct (0 = recusa não conta, V34), brake_block_count
country_locale    country_code char(2) pk, default_locale, alt_locales text[], currency char(3)
search            id, country_code, region, city, district, category_label, places_type,
                  text_query, filters jsonb, status, requests_used, results_count, error,
                  created_at, finished_at
search_result     id, search_id fk, place_id, display_name, formatted_address,
                  phone_international, website_uri, website_kind (NONE|SOCIAL|DEAD|SITE),
                  site_dead, site_checked_at (V32: o domínio não existe mais, pelo DNS),
                  primary_type, rating, rating_count, business_status, google_maps_uri,
                  score, imported_client_id fk null, discarded, fetched_at, expires_at
                  unique(search_id, place_id)
known_place       place_id pk, first_seen_at, last_status, client_id null
client            id, source (MAPS|MANUAL), place_id null, search_id null, business_name,
                  category, country_code, region, city, address, phone_e164, phone_type,
                  whatsapp_enabled, email, website, dead_website (V32),
                  google_hours_missing (V35: a ficha do Google não mostra o horário), instagram, facebook, tagline, about,
                  services jsonb, opening_hours jsonb, locale, theme jsonb, preferred_template,
                  photo_path null, time_zone, notes, status, created_at, updated_at
showcase          id, client_id fk, template_code, version, slug unique, data_snapshot jsonb,
                  html text, png_desktop_path, png_mobile_path, zip_path, created_at,
                  video_status (PENDENTE|GERANDO|PRONTO|ERRO), video_attempts, video_error,
                  video_master_path (só vídeos antigos), video_send_path, video_poster_path,
                  video_duration_ms, video_discarded_at (V30: a limpeza apagou o vídeo)
message_template  id, locale, name, body, is_default, created_at, updated_at
contact_attempt   id, client_id fk, showcase_id fk null, queue_item_id fk null, kind
                  (AMOSTRA|VIDEO|TEXTO), channel, phone_e164, locale, template_id fk,
                  message_rendered, sent_at, undone
                  (todo envio gera um registro aqui; kind = AMOSTRA é o que conta no limite)
outcome           id, client_id fk, result (AMOSTRA_ACEITA|FECHADO|RECUSOU|SEM_RESPOSTA|SEM_WHATSAPP), refusal_reason,
                  refusal_note, deal_value numeric(12,2), currency, chosen_template,
                  decided_at, notes, registered_at, status_before, status_after,
                  added_do_not_contact (V33: o que "desfazer" precisa; os 3 do meio também em
                  client_event)
do_not_contact    id, phone_e164 null, place_id null, reason, created_at
api_usage_log     id, called_at, api, sku, http_status, search_id null, results_count
daily_queue       id, queue_date (data no meu fuso) unique, cap_applied, brake_active,
                  status (GERADA|EM_ANDAMENTO|PAUSADA|FECHADA), generated_at, started_at, closed_at
daily_queue_item  id, queue_id fk, client_id fk, showcase_id fk, position, priority_score,
                  selection_reason (ADIADO|SCORE|FIXADO|SUBSTITUTO), status (NA_FILA|LIBERADO|
                  ENVIADO|PULADO|ADIADO), postpone_count, released_at, sent_at, skip_reason
                  unique(queue_id, client_id)
```

Índices: `client(status)`, `client(country_code, category)`, `contact_attempt(sent_at)`,
`search_result(place_id)`, `api_usage_log(called_at, sku)`,
`daily_queue_item(queue_id, status)`, `contact_attempt(kind, sent_at)`, `showcase(video_status)`.
Seeds em migrações separadas (`V2__seed_country_locale.sql`, `V3__seed_message_templates.sql`).

---

## 6. API REST (resumo)

```
Auth      POST /api/auth/login | POST /api/auth/logout | GET /api/auth/me | PUT /api/auth/password
Busca     POST /api/searches | GET /api/searches | GET /api/searches/{id}
          GET  /api/searches/{id}/results?semSite=&comTelefone=&notaMin=
          POST /api/searches/{id}/results/{resultId}/import | POST /api/searches/{id}/results/import
          POST /api/search-results/{id}/discard
Cliente   GET/POST /api/clients | GET/PUT/DELETE /api/clients/{id}
          POST/DELETE /api/clients/{id}/photo
Vitrine   POST /api/clients/{id}/showcases        (gera os 3 modelos)
          GET  /api/clients/{id}/showcases
          GET  /preview/{slug}                    (HTML)
          GET  /api/showcases/{id}/png?device=desktop|mobile
          GET  /api/showcases/{id}/zip
Contato   GET  /api/clients/{id}/whatsapp-link?templateId=&showcaseId=   → {url, message, locale, phoneType}
          (só para quem já recebeu o 1º contato; 1º contato só pela Fila → senão 409)
          POST /api/clients/{id}/contacts | POST /api/contacts/{id}/undo
Resultado PUT  /api/clients/{id}/outcome
Respostas GET  /api/answers                         (quem ainda pode responder + registradas em 24 h)
          POST /api/answers/{id}/undo
Relatório GET  /api/reports/summary | /funnel | /by-dimension?dim= | /refusal-reasons
          GET  /api/reports/timeseries?granularity= | /send-timing | /export.csv
Config    GET/PUT /api/settings | CRUD /api/message-templates | CRUD /api/do-not-contact
Uso       GET  /api/usage/maps
Vídeo     GET  /api/showcases/{id}/video?variant=master|envio|poster
          POST /api/showcases/{id}/video/regenerate
Fila      GET  /api/queue/today                    (itens, status, contador X/limite, próxima liberação)
          POST /api/queue/today/generate | /start | /pause | /resume
          POST /api/queue/items/{id}/skip | /replace | /move
          POST /api/queue/pin/{clientId}             ("Enviar agora" / fixar: entra se houver vaga)
          POST /api/queue/items/{id}/open            → {waUrl, pngUrl}; revalida a trava → 409 com motivo
          POST /api/queue/items/{id}/undo            (até 10 s depois do open)
Vídeos    GET  /api/videos/pending                  (painel "Vídeos a enviar")
          POST /api/clients/{id}/send-video          → {waUrl, videoUrl}; fora do limite diário
```

Erros no padrão `ProblemDetail` (RFC 9457).

---

## 7. Segurança (checklist)

- [ ] `server.address=127.0.0.1`; Docker com bind `127.0.0.1`.
- [ ] Senha BCrypt; seed só se a tabela estiver vazia; aviso de senha fraca até trocar.
- [ ] Rate limit no login (Bucket4j); mensagem de erro genérica.
- [ ] Sessão HttpOnly + SameSite=Strict + CSRF via cookie.
- [ ] Chave do Google: só backend, restrita por API (Places API (New); Geocoding na fase 8).
      **Sem restrição por IP** — IP residencial muda e há CGNAT.
- [ ] Trava de cota testada (bloqueia exatamente no limite).
- [ ] Upload: magic bytes, limite de tamanho, re-encode, nome UUID, fora da pasta estática.
- [ ] Templates escapando tudo (teste com `<script>` no nome do estabelecimento).
- [ ] Logs sem PII sensível e sem chave (mascarar telefone em log).
- [ ] `gitleaks` no pre-commit; `.env` fora do git.
- [ ] Trava de envio validada **no backend** (limites, intervalo, janelas, já contatado) com lock
      transacional — duas abas ou chamada direta à API não furam o limite.
- [ ] Teto de 50 primeiros contatos/dia fixo no código (não configurável pela UI).

---

## 8. Testes

- **Unitários**: score do lead, classificação de site (NONE/SOCIAL/DEAD/SITE), parse de telefone
  por país (tabela de casos BR fixo/celular, PT, US, DE…), mapeamento país→idioma, montagem do
  link wa.me (encoding), substituição de variáveis do template, contraste de cores.
- **Integração** (Testcontainers + WireMock): busca com 3 páginas e `nextPageToken`; field mask
  enviado exatamente como especificado; trava de cota bloqueando na requisição 901; retry em 429;
  importação; geração dos 3 modelos com e sem foto; XSS escapado; upload rejeitando arquivo
  com extensão falsa.
- **Vídeo**: `ffprobe` confere codec h264, perfil Main, 0 B-frames, sem áudio, 1080 px de largura,
  `envio.mp4` ≤ 15 MB; mesmo HTML gera vídeos iguais (hash dos quadros).
- **Fila do dia**: elegibilidade (um caso que exclui para cada regra); prioridade (adiado >
  score > antiguidade); diversificação ≤ 50%; geração nunca passa do limite; liberação por
  janela (cliente em PT liberado antes do BR; cliente sem sobreposição fica fora); intervalo
  mínimo; limite por hora em janela corrida; 21º `open` com limite 20 → 409; duas chamadas simultâneas no último slot → só uma
  passa; `undo` devolve a vaga; virada do dia no meu fuso adia os não enviados; 3º adiamento
  sai da seleção; freio reduz o limite pela metade; vídeo não consome limite; "não contatar"
  adicionado depois da geração bloqueia o item; app "desligado" 3 h → volta liberando um por vez.
- **Fixtures do Google**: gravar 1 resposta real (fase 6), anonimizar, versionar em
  `src/test/resources/wiremock/`.
- **Frontend**: Vitest + Testing Library (formulários, abertura da aba nova, filtros).
- **`vitrify-qa`** (fase 9): REST Assured + JUnit 5 nos endpoints; Playwright Java para E2E
  (login → busca mockada → importar → gerar vitrine → link WhatsApp → resultado → relatório).

---

## 9. Pontos legais e de termos (decisões conscientes do dono)

Não é parecer jurídico.

- **Termos do Google Maps Platform (3.2.3)**: proíbem copiar/salvar nomes, endereços e dados
  de empresas fora dos serviços; só `place_id` pode ser guardado indefinidamente (lat/lng até
  30 dias). **Decisão**: uso pessoal em localhost, risco residual aceito. Mitigações obrigatórias:
  retenção de 30 dias para resultados não importados, nada de export de resultado bruto,
  nada de foto do Google, atribuição "Dados: Google Maps" na UI.
- **LGPD**: telefone de MEI/autônomo é dado pessoal. Base: legítimo interesse; guardar o mínimo;
  lista "não contatar"; apagar cadastros descartados.
- **União Europeia**: antes de prospectar um país europeu, conferir a regra local de publicidade
  eletrônica (ex.: Alemanha exige consentimento prévio mesmo entre empresas).
- **WhatsApp (modo assistido)**: envio manual, pelo app WhatsApp Business, num número dedicado.
  Mesmo manual, abordagem fria em volume gera bloqueios e denúncias, e o WhatsApp pode banir
  contas assim — por isso a trava de limite, o intervalo mínimo e o freio por qualidade (4.9).
  Qualquer pedido de parada vai para "não contatar" na hora.
- **Envio automático** (Cloud API ou libs não oficiais): fora de cogitação (regra 8).

---

## 10. Ordem de implementação (cada fase com critério de pronto)

| Fase | Entrega | Pronto quando |
|---|---|---|
| 0 | Setup: git, `docker-compose.yml`, Backend Boot 4 + Flyway V1, Frontend Vite com proxy | `docker compose up` + backend + frontend sobem; health OK |
| 1 | Auth completo | Login com credenciais do `.env`; 6ª tentativa errada em 1 min bloqueada; rotas protegidas |
| 2 | Cadastro manual + foto + tema | CRUD de cliente; foto opcional validada e re-encodada |
| 3 | Vitrines (3 modelos, com/sem foto, rótulos i18n, preview, PNG, ZIP) | Gera os 3 para um cliente com e sem foto; PNGs desktop/mobile corretos |
| 3b | Vídeo da vitrine (4.4.1): captura quadro a quadro, master + envio, fila, validação ffprobe | Vídeo gerado sozinho após a vitrine; `envio.mp4` passa na validação; reprocessa no boot |
| 4 | Contato manual: telefone, idioma, templates, wa.me, registro de envio, não-contatar | Link abre WhatsApp com texto correto em pt-BR, es e en; envio registrado |
| 4b | Fila do dia: seleção automática, revisão, liberação por janela, trava de limite, freio, notificações, PNG na área de transferência | Fila gerada pelas regras da 4.9; 21º envio bloqueado com limite 20; adiados voltam no dia seguinte |
| 5 | Busca Google (até 60 resultados) + trava de cota + aba nova + importar + `known_place` | Busca real em Maringá retorna e importa; trava bloqueia no limite |
| 6 | Histórico + resultado + job "sem resposta" (funil novo com `AMOSTRA_ACEITA`) | Timeline completa; status muda sozinho após N dias; vídeo liberado só após aceite |
| 7 | Relatórios + dashboard + export CSV | Todos os gráficos da 4.7 com filtros funcionando |
| 8 | Busca com grade (quadtree) + estimativa de requisições | Cobre a cidade inteira sem duplicatas; estimativa mostrada antes |
| 9 | `vitrify-qa` | Suíte REST Assured + E2E Playwright verdes |

Motivo da ordem: o núcleo (cadastro → vitrine → contato) não depende de API paga e dá para
testar com dados manuais; a integração com o Google entra quando o núcleo funciona.

---

## 11. Setup manual (fora do código — o dono faz)

1. **Google Cloud**: criar projeto `vitrify`, ativar faturamento (exige cartão mesmo dentro da
   cota grátis), habilitar **Places API (New)** (e **Geocoding API** na fase 8), criar a chave,
   restringir **por API**, colar em `GOOGLE_MAPS_API_KEY` no `.env`.
2. Criar alerta de orçamento (ex.: US$ 1) — é só aviso; a trava real é a do app.
3. Instalar `gitleaks` e ativar o hook de pre-commit.
4. Playwright Java baixa o Chromium no primeiro uso (ou instalar via CLI do Playwright).
5. **Trocar a senha do admin** depois do primeiro login.
6. **FFmpeg completo** (fase 3b): `winget install Gyan.FFmpeg` e caminho em `FFMPEG_PATH` no
   `.env`. Não usar o FFmpeg que vem com o Playwright (é só para a gravação nativa dele).
7. **Número dedicado** com o app **WhatsApp Business** (chip separado do pessoal) e o WhatsApp
   Desktop/Web **deste PC** logado nele — senão o `wa.me` abre no número pessoal.

---

## 12. Fora do escopo (agora)

Publicação online das vitrines, multiusuário, **qualquer envio automático de WhatsApp**
(Cloud API ou libs não oficiais), LLM,
cobrança/pagamento, Worker na Cloudflare para vitrines, app mobile.

## 13. Decisões em aberto

- Nome definitivo (Vitrify é provisório).
- Quais países priorizar (define quais traduções revisar com mais cuidado).
- Moeda padrão do "valor fechado" quando o país não estiver na tabela (BRL?).
- **Follow-up**: 1 lembrete na fila para quem ficou sem resposta após N dias? (desligado por
  padrão; se ligar, conta no limite diário).
- Limite diário inicial (padrão 20) e parâmetros do freio — calibrar nas primeiras semanas.
