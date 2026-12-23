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

Chave do Google (fase 5, HANDOFF §11): projeto no Google Cloud com faturamento, **Places API
(New)** habilitada, chave restrita **por API** (sem restrição por IP) em `GOOGLE_MAPS_API_KEY`
no `.env`, e um alerta de orçamento (ex.: US$ 1). Sem a chave, o resto do app funciona e a
tela de busca avisa o que falta. Para a busca na cidade inteira (fase 8), habilite também a
**Geocoding API** na mesma chave (e inclua-a na restrição por API).

Verificação na web (opcional): uma chave grátis da [Tavily](https://app.tavily.com) em
`TAVILY_API_KEY` (1.000 consultas por mês, sem cartão). Sem ela, a busca funciona igual e só não
procura o site e as redes de quem não os ligou ao Maps.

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
| `POST /api/clients/{id}/media?slot=HERO\|GALLERY` (multipart `file`) | foto (≤ 5 MB) ou vídeo (≤ 200 MB) do fundo do topo ou da galeria; devolve o cadastro |
| `GET /api/clients/{id}/media/{mediaId}` · `…/poster` · `DELETE …/{mediaId}` | serve (com `Range`) / capa do vídeo / remove |
| `GET /api/countries` · `GET /api/locales` | países (nome pt-BR + padrões) e idiomas suportados |
| `GET /api/phone-numbers/inspect?number=&country=` | E.164, tipo (celular/fixo) e fuso pelo DDD |

No cadastro, `whatsappEnabled`, `locale` e `timeZone` em `null` = automático (pelo tipo do
telefone, pelo país e pelo país/DDD). Links (site, Instagram, Facebook) só aceitam http(s) e são
normalizados. A foto tem formato conferido pelos magic bytes, dimensões checadas antes de
decodificar (máx. 40 MP), orientação EXIF aplicada, redução para 1920 px e re-encode em JPEG sem
metadados; o arquivo vai para `../storage/uploads/{pasta do cliente}/foto-{uuid}.jpg` (variável `STORAGE_DIR`).

**Fotos e vídeos da vitrine** (V12): três caixas no cadastro — `heroMediaEnabled` (fundo do
topo), `galleryPhotosEnabled` e `galleryVideosEnabled` — dizem o que entra na vitrine; a mídia
fica guardada mesmo desligada. Fundo do topo: 1 foto ou vídeo (enviar outro troca). Galeria:
até 8 fotos e 3 vídeos, na ordem de envio (409 acima disso).
- Foto: mesma checagem da foto principal; o fundo é reduzido a 1920 px e a galeria a 1200 px.
- Vídeo: tipo pelos magic bytes (MP4/MOV ou WebM), depois o FFmpeg converte para H.264 MP4
  `faststart`, sem som, sem metadados, até 1280 px e 30 fps — o fundo fica com os primeiros 20 s
  e a galeria com os primeiros 30 s — e tira a capa (`-poster.jpg`). Um vídeo por vez
  (semáforo); FFmpeg ausente = 503 com a mensagem de instalação; arquivo que só finge ser vídeo
  = 400.
- Arquivos em `../storage/uploads/{pasta do cliente}/`, junto com a foto principal.

**Pasta do cliente** (V19, `client/ClientFolders`): a mesma em `showcases/`, `videos/` e `uploads/`,
com o nome dele — `delicias-da-mari-279d27`. O final separa dois clientes de mesmo nome e não muda.
Mudou o nome no cadastro, a pasta e os caminhos no banco mudam juntos; os clientes de antes da V19
(pasta = id) são renomeados quando o app sobe. Arquivo aberto em outro programa ou vídeo sendo
gerado: fica com o nome antigo e o próximo início tenta de novo. Excluir o cliente apaga as três.

**Serviços, produtos ou cardápio**: até 30 itens com `name`, `description`, `price` e `includes`
(a composição: o que a lavagem faz, o que vem no hambúrguer — até 30 linhas de 120 caracteres).
O preço é texto livre (≤ 80); mais de um vai separado por `|` ("Carro pequeno €120 | SUV €150") e
a vitrine mostra um por linha. Fica no mesmo jsonb dos serviços: cadastro antigo, sem `includes`,
volta com a lista vazia.

**Dados legais** (V18): `legalInfo`, opcional (≤ 300) — razão social, CNPJ/NIF/VAT, registro. Saem
no rodapé da vitrine e no aviso de privacidade.

**O que dizem os clientes** (V13): `testimonials` no cadastro — até 6 depoimentos com `text`
(≤ 400), `author` (≤ 60) e `rating` (1 a 5), na ordem da vitrine; espaços das pontas saem e as
quebras de linha ficam. Digitados por quem cadastra, com a autorização de quem escreveu — nunca
copiados das avaliações do Google (termos do Google e dado de terceiros). Lista vazia = a vitrine
fica sem essa parte.

## Vitrines (resumo)

| Endpoint | O que faz |
|---|---|
| `POST /api/clients/{id}/showcases` | gera os 3 modelos (clássico, moderno, minimal) numa versão nova + PNGs + ZIPs |
| `GET /api/clients/{id}/showcases` | todas as versões, da mais nova para a mais antiga |
| `GET /preview/{slug}` | HTML autocontido (CSS, fontes e fotos em data URI), CSP sem scripts |
| `GET /preview/{slug}/media/{arquivo}` | os vídeos da versão para a prévia (só nomes do snapshot; `Range`) |
| `GET /api/showcases/{id}/png?device=desktop\|mobile` | PNG 1440 px ou 390 px (2x; página muito comprida, escala menor) — o que vai no WhatsApp |
| `GET /api/showcases/{id}/zip` | site estático publicável: `index.html` + `assets/` |

- **Render**: Thymeleaf standalone (`templates/showcase/`), só `th:text`/`th:href` com dado do
  cliente; o HTML não tem script e a CSP proíbe todos.
- **Idioma**: rótulos em `showcase/i18n/labels_{locale}.properties` (8 idiomas: pt-BR, pt-PT,
  es, en, fr, de, it e pl); dias da semana pelo Java no idioma do cliente. No Reino Unido, Irlanda,
  Austrália e Nova Zelândia o inglês é o de lá ("Toilets", "Takeaway"): `labels_en_GB.properties`
  tem só as palavras que mudam.
- **Imagem inteira**: o PNG vai até o fim da página. Com muitos serviços, ele sai em escala menor
  para caber em 14.000 px de altura; antes a página era cortada em 7.000 px e perdia o endereço.
- **Cidade uma vez só**: se o endereço já diz a cidade ("…, 1900-042 Lisboa"), ela não aparece de
  novo na linha de baixo nem no aviso de privacidade.
- **Fontes**: woff2 dos pacotes Fontsource 5.3.0 (OFL), em `showcase/fonts/` com a licença de
  cada família — nada de Google Fonts remoto. Dois subsets por fonte, com o `unicode-range`
  oficial: `latin` (pt, es, fr, de, it) e `latin-ext` (polonês: ą ć ę ł ń ś ź ż, e nomes do
  Leste Europeu em qualquer idioma).
- **Seções**: topo → **destaques** (até 4: nota no Google, como atende, dias abertos, pagamento,
  acessibilidade, WhatsApp, cidade) → sobre → serviços (**"Cardápio"** para comida) →
  **comodidades** por grupo (aba "Sobre" do Google) → **avaliações** (nota, estrelas e "Ver
  avaliações no Google", o link do lugar) → **o que dizem os clientes** (depoimentos do cadastro)
  → chamada → horário e contato. Mesmo um lead do Maps sem textos rende uma página de vários
  scrolls; versões antigas (snapshot sem esses dados) continuam renderizando.
- **Sem foto**: gradiente das cores do tema + ícone próprio da categoria (desenhos do projeto).
- **Fundo do topo e galeria** (caixas do cadastro): o fundo é a foto/vídeo enviado — ou a foto
  principal, se a caixa está ligada sem arquivo — com uma película escura e o texto branco por
  cima, nos 3 modelos; a galeria entra depois dos serviços (2 por linha no celular). Vídeos
  mudos, em loop, com a capa embaixo: no PNG e no vídeo de rolagem (que não carregam nada da
  rede) aparece a capa; quem pede menos movimento (`prefers-reduced-motion`) também só vê a
  capa. No HTML da prévia, fotos e capas vão em data URI e os vídeos vêm de
  `/preview/{slug}/media/` (CSP `media-src 'self'`); no ZIP, tudo em `assets/media/`, com a
  galeria em `loading="lazy"`.
- **O que dizem os clientes**: os depoimentos do cadastro em cartões (estrelas, texto e autor)
  logo depois das avaliações, nos 3 modelos; seção só aparece se houver algum. As estrelas usam
  `--star`, um âmbar com 3:1 sobre o fundo (no claro, mais fechado), porque ali são a única nota
  visível; leitor de tela ouve "Nota 4 de 5". No clássico, o menu "Avaliações" leva aos
  depoimentos quando não há nota do Google.
- **Composição**: o item com `includes` mostra o que inclui. Para comida, uma linha como num
  cardápio ("Vem com pão · burger · queijo"); para os outros, uma lista com ✓ ("O que está
  incluso"). No moderno, cartão com lista fica mais largo e o preço vem antes dela.
- **Privacidade** (RGPD/GDPR, LGPD): todo rodapé tem "Privacidade", um `<details>` que abre sem
  script, com quem responde pelos dados, o que o site faz, o que acontece com quem entra em
  contato, a base legal, os direitos e a autoridade do país (`PrivacyNotice`; textos nos 8
  idiomas). Com `legalInfo`, o título vira "Informações legais e privacidade" (em alemão,
  "Impressum und Datenschutz"). **Não há banner de cookies porque não há cookie**: a vitrine não
  grava nada no navegador, não tem script nem formulário e não carrega nada de fora. Se um dia
  entrar mapa embutido, análise de visitas ou formulário, o texto e essa decisão mudam.
- **Texto**: clicar e arrastar não pinta o texto (`user-select: none`); contato e rodapé continuam
  copiáveis, com a seleção nas cores do site.
- **Categoria e cidade**: a categoria da lista sai no idioma do cliente ("Lava-rápido" → "Car
  wash", `CategoryNames`); a digitada fica como está. A região some quando repete a cidade
  ("Lisboa · Lisboa") ou é uma letra só ("Dublin · D").
- **Aparecer ao rolar** (só no moderno): títulos e cartões entram subindo e clareando conforme a
  rolagem, e os que ficam lado a lado entram um depois do outro. É só CSS (`animation-timeline:
  view()`, no fim de `moderno.css`), porque a vitrine não tem script e a CSP proíbe. O topo não
  anima e, no desktop, os destaques também não (caem na dobra da tela). Navegador sem suporte e
  quem pede menos movimento veem tudo no lugar. O PNG é capturado sem o efeito; o vídeo de
  rolagem mostra.
- **Cores**: secundária/destaque opcionais são derivadas; toda cor de texto é escolhida pelo
  contraste (WCAG).
- **Versões**: regerar cria a versão seguinte; cada versão guarda o snapshot dos dados e uma
  cópia da foto e da mídia ligada (`media/hero.*`, `media/gallery-{n}.*`) em
  `../storage/showcases/{pasta do cliente}/v{n}/`, junto com PNGs e ZIPs — trocar ou remover a
  mídia do cliente depois não mexe numa versão já gerada.
- **Vídeo**: nenhuma nasce com vídeo; o dono compara as 3 e escolhe a que vira vídeo (ver abaixo).
- **No primeiro contato** vai, sem escolha na hora: a vitrine do vídeo; sem vídeo, a do modelo
  preferido do cadastro; sem preferência, o clássico (com foto ou fundo) ou o minimal.

## Vídeo da vitrine (resumo)

| Endpoint | O que faz |
|---|---|
| `GET /api/showcases/{id}/video?variant=master\|envio\|poster` | arquivos do vídeo pronto (atende `Range`); `master` só nos vídeos antigos que ainda o têm (404 nos outros) |
| `POST /api/showcases/{id}/video` | esta é a vitrine do vídeo: entra na fila com as tentativas zeradas (202). Serve para gerar, tentar de novo e trocar de modelo. 409 em versão antiga ou com um vídeo da versão sendo gerado |

- **Quando**: quando o dono clica em "Gerar vídeo" numa vitrine — uma por versão; escolher
  outra apaga o vídeo da anterior. No jeito "texto + vídeo" do primeiro contato, a Fila do dia
  também pede, para quem entra nela e ainda não tem vídeo na versão mais nova (a vitrine que vai
  no primeiro contato; `VideoRequests`). Fila de **1 thread** (Chromium + FFmpeg pesam). Ao subir o
  app: o que estava GERANDO vira ERRO ("interrompido") e PENDENTE/ERRO com menos de 3 tentativas
  voltam para a fila — só da versão mais recente de cada cliente.
- **Captura** quadro a quadro (não o `recordVideo` do Playwright): tela 390×844 em 3x, fontes
  prontas, imagens decodificadas, nada que ande com o relógio (só o que segue a rolagem, como os
  cartões do moderno); 1 s parado → rolagem em velocidade constante, 320 px/s (uma tela a cada
  2,6 s, com 0,8 s para acelerar e 0,8 s para frear) → 1,5 s parado; 8–45 s. O easing cúbico de
  antes passava ao triplo da velocidade média no meio da página, que é onde estão os serviços. Os
  PNGs vão direto no stdin do FFmpeg (nada de quadros em disco).
- **Saídas** em `../storage/videos/{pasta do cliente}/v{n}/`:
  - `master.mp4` — 1080 px, 60 fps, libx264 slow CRF 14, sem áudio. É só o passo do meio: o
    envio e a capa saem dele, e ele é apagado assim que os dois passam na validação (V30);
  - `envio.mp4` — o que vai para o cliente: 30 fps, 2 passadas, perfil Main **sem B-frames**
    (o WhatsApp no Android não toca High com B-frames), sem áudio, ≤ 15 MB. Bitrate: o da
    fórmula do HANDOFF (teto de 15 MB), limitado ao bitrate do próprio master (piso 2,5 Mbps) —
    mais bits que o master não deixa nada mais nítido, só o upload mais pesado;
  - `poster.jpg` — o primeiro quadro.
- **Validação** com `ffprobe` (codec h264, perfil Main, 0 B-frames, sem áudio, 1080 px, ≤ 15 MB);
  falhou → `ERRO` com o motivo na tela.
- **Gerar não é enviar**: o vídeo só vai para o cliente depois de `AMOSTRA_ACEITA` (regra 10),
  a não ser no jeito "texto + vídeo" do primeiro contato.
- **Limpeza** (`VideoCleanup`, ao subir e de hora em hora; V30): de quem saiu do funil — recusou,
  sem resposta, sem WhatsApp ou "não contatar" — há mais de 1 dia (contado da última novidade do
  cliente), os arquivos do vídeo saem do disco e a vitrine volta a "sem vídeo", com
  `video_discarded_at` (a tela explica). Mesmo HTML = mesmo vídeo: "Gerar vídeo" refaz igual. O
  vídeo sendo gerado (GERANDO) fica; o PENDENTE de quem saiu não é mais gerado. Na primeira rodada
  também sai o master dos vídeos de antes da V30. Medido em 09/12/2026: master ~11 MB, envio ~12 MB.
- Uma vitrine típica dá um vídeo de 15 a 20 s e leva ~3 min. Os testes de vídeo (Chromium + FFmpeg
  de verdade) são pulados se o FFmpeg não estiver instalado.

## Contato pelo WhatsApp (resumo)

Modo assistido: o app monta o link da conversa no **WhatsApp Web** com o texto no idioma do
cliente e **registra** o envio; quem aperta "enviar" no WhatsApp é você (a imagem da amostra vai
colada à mão).

| Endpoint | O que faz |
|---|---|
| `GET /api/clients/{id}/contact-preview?kind=&showcaseId=&templateId=` | texto pronto + bloqueios + contador do dia + janela (não registra nada) |
| `POST /api/clients/{id}/contacts` | `{kind: "TEXTO", templateId?}` → registra a conversa e devolve o link da conversa (o primeiro contato → 409: sai pela Fila do dia) |
| `POST /api/contacts/{id}/undo` | desfaz um envio em até 10 s |
| `GET /api/clients/{id}/contacts` | histórico de envios do cliente |
| `GET /api/clients/{id}/whatsapp-link` | link da conversa sem texto (409 antes do primeiro contato) |
| `GET` · `PUT /api/settings` | remetente (nome, empresa, assinatura), limite diário, intervalo mínimo, limite por hora e como é o primeiro contato (`firstContactTextOnly`) |
| `PUT /api/settings/queue` | Fila do dia: janela do cliente, minha disponibilidade, horário de geração, diversificação e freio |
| `GET` · `POST /api/message-templates`, `PUT` · `DELETE /api/message-templates/{id}` | templates por idioma e finalidade (primeiro contato com imagem / só texto / com vídeo / vídeo depois do aceite / benefícios após o primeiro contato / benefícios após o vídeo do aceite / proposta) |
| `POST /api/message-templates/preview` | `{body, purpose?}` → prévia com dados de exemplo e variáveis desconhecidas |
| `GET` · `POST /api/do-not-contact`, `DELETE /api/do-not-contact/{id}` | lista de não contatar (telefone e/ou `place_id`) |
| `POST /api/clients/{id}/do-not-contact` | põe o cliente na lista (pedido de parada / LGPD) |

- **Três jeitos de primeiro contato** (Configurações, `first_contact_mode`; V22 e V29):
  - `IMAGEM` — **texto + imagem** (o padrão): o texto, o PNG colado e a frase de benefícios
    (template `AMOSTRA`);
  - `TEXTO` — **só texto**: uma mensagem que pede para mandar o vídeo e diz como parar de receber
    (template `CONVITE`), sem PNG nem frase. Quem diz que sim vira "amostra aceita" e recebe o
    vídeo, pela mesma regra 10;
  - `VIDEO` — **texto + vídeo** (teste de 09/12/2026): o texto (template `AMOSTRA_VIDEO`), o
    `envio.mp4` anexado e a mesma frase de benefícios da imagem. A Fila pede o vídeo de quem entra
    nela (gerar, fixar, completar e a cada atualização) e o envio fica bloqueado até ele ficar
    `PRONTO`. O clique baixa o vídeo (o navegador não copia vídeo para a área de transferência) e
    abre a conversa.

  A vitrine continua obrigatória nos três: a mensagem fala de um exemplo pronto. Cada envio guarda
  de que jeito saiu (`contact_attempt.first_contact_mode`), e os relatórios comparam (`dim=message`).
- **Site fora do ar** (V32): quem tem `dead_website` e não tem `website` recebe outro texto, o template
  `SITE_FORA_DO_AR`: avisa que o link do Google leva a `{{siteAntigo}}`, que dá para só tirar o link, e pergunta
  se quer ver o exemplo. Sai sempre **só texto**, qualquer que seja o jeito em Configurações (a pergunta não
  faria sentido com o vídeo junto) e sem mudar esse ajuste; conta como `TEXTO` nos relatórios. No jeito
  `VIDEO` o vídeo é gerado do mesmo jeito, para estar pronto se a pessoa disser que quer ver. Na fila e na hora
  de enviar o DNS é perguntado de novo: se o domínio voltou, o envio é bloqueado com o motivo e a fila pula o
  cliente. Apagar "Site fora do ar" no cadastro volta à mensagem normal. O link da ficha não é relido no dia do
  envio (custaria uma consulta): a tela tem o link do Maps para conferir.
- **Ficha sem horário** (V35): quem tem `google_hours_missing`, não tem `website` nem site fora do ar (que vem
  antes) recebe o template `SEM_HORARIO`: avisa que a ficha do Google não mostra o horário, que dá para colocar de
  graça, e pergunta se quer ver o exemplo. Vale o mesmo que para o site fora do ar: sempre **só texto**, vídeo
  gerado assim mesmo, `TEXTO` nos relatórios e a ficha não é relida no dia do envio. É o horário da **ficha**: o do
  cadastro (vitrine e janela de envio) pode estar preenchido. Desmarcar "A ficha do Google está sem horário" no
  cadastro volta à mensagem normal.
- **Tipos**: `AMOSTRA` (primeiro contato: com a imagem, só texto ou com o vídeo), `TEXTO` (conversa depois
  dele, não conta no limite), `VIDEO` — só com o cliente em `AMOSTRA_ACEITA` (regra 10; ver
  "Histórico e resultado") — e `PROPOSTA` (ver "Níveis, preços e proposta").
- **Trava do primeiro contato** (`FirstContactGuard`), checada com a linha da fila do dia
  travada (`SELECT … FOR UPDATE`), então dois cliques ao mesmo tempo não furam o limite:
  não contatar · telefone sem WhatsApp · telefone/`place_id` que já recebeu amostra em outro
  cadastro · limite diário (padrão 20, teto fixo 50 no código e no banco; metade com o freio) ·
  intervalo mínimo entre primeiros contatos (padrão 3 min) · limite por hora (padrão 5 em qualquer
  janela de 60 minutos, 0 = sem; V31) · janela do cliente aberta agora e
  dentro da minha disponibilidade. "Hoje" é o dia no fuso do dono (`America/Sao_Paulo`).
- **Templates**: variáveis `{{estabelecimento}}`, `{{cidade}}`, `{{meuNome}}`,
  `{{minhaEmpresa}}`, `{{link}}` (e `{{siteAntigo}}`, só no do site fora do ar); variável desconhecida é
  recusada ao salvar. Seeds em pt-BR,
  pt-PT, es, en, fr, de, it (V3), pl (V10), as frases de benefícios (V11) e o primeiro contato só
  texto (V22). Cada idioma + finalidade tem exatamente um padrão.
- **Frase de benefícios** (V11): os motivos para ter o site, numa mensagem à parte depois da
  mídia — `BENEFICIOS_AMOSTRA` (curta, depois da imagem do primeiro contato) e
  `BENEFICIOS_VIDEO` (completa, em tópicos, depois do vídeo). Sai pronta no `followUp` da
  prévia, do item da fila, do `open`, do `send-video` e do histórico, e fica gravada em
  `contact_attempt.follow_up_message`. Não entra no link (a área de transferência está com
  a imagem): a tela tem "Copiar frase de benefícios". Opcional: sem template padrão, ou com
  `{{meuNome}}` vazio, simplesmente não há frase — nunca bloqueia o envio.
- **Link**: `https://web.whatsapp.com/send?phone={dígitos do E.164}&text=…`, direto no WhatsApp
  Web — o `wa.me`, no computador, para numa página intermediária ("Continuar para a conversa" →
  "usar o WhatsApp Web") a cada envio. Texto em UTF-8 e espaço como `%20` (o `URLEncoder` é de
  formulário e põe `+` no lugar do espaço, que o WhatsApp mostraria no texto; um `+` de verdade
  sai como `%2B`). O botão de WhatsApp da **vitrine** continua `wa.me` (quem abre o site está no
  celular).
- **Desfazer**: 10 s (+3 s de folga para a rede); o envio desfeito sai da contagem do dia e o
  cliente volta de `ENVIADO` para `VITRINE_GERADA` se não sobrou outra amostra ativa.

## Níveis, preços e proposta (resumo)

Cinco níveis de venda (`proposal/Tier`): 1 vitrine · 2 pedidos de orçamento · 3 agenda e painel ·
4 catálogo, pedidos e pagamento · 5 sob medida. **O Vitrify gera só o site do nível 1**: os outros
entram aqui como preço, proposta e fechamento; o sistema deles é feito à parte.

| Endpoint | O que faz |
|---|---|
| `GET /api/tiers` | os níveis: nome, o que inclui, quando oferecer, custo de hospedagem |
| `GET /api/tier-prices` · `PUT /api/tier-prices/{país}` | preços por país (mínimo e máximo da criação e da mensalidade, moeda); o `PUT` troca a tabela inteira do país |
| `GET /api/clients/{id}/proposal` | os níveis com o preço do país do cliente, o sugerido e por quê, a última proposta e o que impede o envio |
| `POST /api/clients/{id}/proposal/preview` | `{tier, setup, monthly}` → o texto que sairia (não registra nada) |
| `POST /api/clients/{id}/proposals` | o mesmo corpo → registra e devolve o link da conversa; 409 com o motivo |

- **Preços** (V14): vieram da planilha do dono, para 16 países (a Argentina em dólar; a Espanha não
  estava na planilha e começa sem tabela). País sem tabela: a proposta sai com os valores digitados,
  na moeda do país.
- **Sugestão** (`Tier.suggestedFor`): pela família da categoria, a mesma das comodidades. Beleza,
  saúde, academia e pet → 3; comida e loja → 4; o resto → 2. É só uma indicação na tela.
- **Quando pode**: depois que o cliente respondeu, e também para quem já fechou (o próximo nível).
  Antes da resposta, depois de uma recusa ou na lista de não contatar, não sai. Não conta no
  limite diário, não muda o funil e tem os 10 s de desfazer.
- **Texto** (V15): template `PROPOSTA`, um por idioma, com três variáveis só dele: `{{pacote}}`,
  `{{itens}}` e `{{valores}}`. O nome e os itens vêm de `proposal/i18n/proposal_*.properties`; os
  valores saem no idioma e no país do cliente (`ClientMoney`), sem centavos quando são redondos.
  Sem mensalidade (ou sem criação), a linha some. O envio guarda nível, valores e moeda.
- **Fechamento** (V16): `outcome.tier` e `outcome.monthly_value`, os dois opcionais. A tela começa
  pelos valores da última proposta.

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
  fecha a janela mais cedo; empate, a ordem da fila. Respeita os limites e o intervalo. Quem virou
  "não contatar" (ou foi contatado por outro cadastro) depois da geração sai sozinho.
- **Janelas** (`SendWindows`): janela do cliente (padrão seg–sex, 09:00–11:30 e 14:00–17:30) no
  fuso dele, cruzada com a minha disponibilidade (padrão seg–sex, 08:00–19:00 em
  `America/Sao_Paulo`). Fuso do cliente: o do cadastro → o padrão do país → o meu.
- **Virada do dia** (meia-noite no meu fuso): o que não saiu vira `ADIADO` e volta amanhã com
  prioridade; no 3º adiamento sai da seleção automática e vai para "revisar" (só volta se fixar).
- **Freio de qualidade** (`QualityBrake`): 2+ "bloqueou/denunciou" em 7 dias → o limite cai pela
  metade por 7 dias. Recusa educada não conta (V34). Com o percentual das Configurações acima de 0,
  "sem interesse", "recebe muitas ofertas" e "faz com IA" também ligam o freio (com pelo menos 5
  respostas; "sem resposta" não conta). Calculado dos resultados registrados (sem estado guardado);
  cada cliente conta uma vez, pelo último resultado, então corrigir um clique errado desfaz o freio.
- **Agendador** (`app.queue.scheduler-enabled`, a cada 15 s): gera no horário, vira o dia e
  libera o próximo mesmo sem a tela aberta. Com o PC dormindo nada se perde — a próxima chamada
  faz o mesmo, liberando um por vez (nunca vários de uma vez).

## Busca no Google Places (resumo)

| Endpoint | O que faz |
|---|---|
| `POST /api/searches` | `{countryCode, region?, city, district?, categoryLabel, placesType?, filters, mode?, requestBudget?}` → cria `RUNNING` (409 sem chave ou sem cota) e executa em segundo plano; `mode: "GRADE"` = a cidade inteira, com o teto confirmado |
| `POST /api/searches/estimate` | o mesmo corpo → a grade e quanto ela pode custar, antes de executar (não chama o Text Search) |
| `GET /api/searches` · `GET /api/searches/{id}` | últimas 50 buscas · uma busca (a tela faz polling a cada 2 s) |
| `GET /api/searches/{id}/results?semSite=&comTelefone=&notaMin=&minAvaliacoes=&semHorario=&descartados=` | resultados com badge do site, tipo do telefone, score e o que já se sabia do negócio |
| `POST /api/searches/{id}/results/{resultId}/import` · `POST /api/searches/{id}/results/import` | importar um (vira cliente `MAPS` pré-preenchido) · em lote `{resultIds}` (cada um na sua transação; os recusados voltam com o motivo) |
| `POST /api/search-results/{id}/discard` | descartar (`{"discarded": false}` restaura) |
| `POST /api/searches/{id}/web-check` | verifica na web quem ainda não foi (202; no máximo 200 por vez) — depois de cada busca roda sozinho |
| `POST /api/search-results/{id}/web-link` | `{kind: "WEBSITE"\|"INSTAGRAM"\|"FACEBOOK", mine}` → "é dele" ou "não é dele" (não volta mais) |
| `POST /api/clients/{id}/web-check` · `POST /api/clients/{id}/google-details` | no cadastro: site e redes pela web · comodidades e nota pelo Google (1 consulta de detalhes) |
| `GET /api/place-types` · `GET /api/usage/maps` | lista curada de tipos · uso do mês × cota grátis × limite local, custo estimado (+ o uso do Geocoding, dos detalhes e da web) |
| `PUT /api/settings/maps` | limites locais por mês: `mapsMonthlyLimitEnterprise` (busca), `mapsMonthlyLimitEssentials` (Geocoding), `mapsMonthlyLimitDetails` (detalhes do lugar) e `webSearchMonthlyLimit` (verificação na web), de 0 até o teto de cada um no `.env` |

- **Chamada**: Text Search (New), `POST /v1/places:searchText` com o field mask fixo do HANDOFF
  (SKU Text Search Enterprise; nada de `reviews` nem `photos`), `includedType` +
  `strictTypeFiltering` quando o tipo é da lista curada (23 tipos, conferidos na Table A do
  Places em 28/11/2026), `languageCode` = idioma do país, `regionCode`, `pageSize: 20`, até 3
  páginas por `pageToken` (60 resultados). Retry com backoff em 429/5xx (até 3); `pageToken`
  recusado → espera 2 s e tenta 1 vez. Timeout de 10 s para conectar e 30 s para responder.
- **Trava de cota** (`MapsQuota`): antes de **cada** chamada (retries incluídos), conta o mês e
  reserva a chamada em `api_usage_log` sob um lock do Postgres; no limite, não chama e a busca
  para com o motivo ("Parou na página 2 de 3: …"). Limite = o de Configurações, nunca acima de
  `MAPS_MONTHLY_LIMIT_ENTERPRISE` (padrão 900; o Google dá 1.000 grátis). O mês é contado no
  horário do Pacífico (o do Google) — o lado seguro.
- **Texto da busca no idioma do país**: "car wash, Birmingham, United Kingdom", e não "lava-rápido,
  Birmingham, Reino Unido" (as categorias da lista têm nome nos 8 idiomas em
  `client/i18n/categories*.properties`; texto livre vai como foi digitado). A região é opcional.
- **Só a cidade pesquisada**: o Text Search casa o texto também com nome e rua (na 1ª busca
  real, "padaria, Chapecó, SC" trouxe a "Padaria mercearia Chapecó", na Rua Chapecó de
  Mandaguaçu/PR). Resultado cuja cidade no endereço do Google não é a pesquisada (sem acento,
  maiúsculas nem espaços; UF quando os dois lados são sigla) não entra nem fica como visto; a
  busca guarda quantos foram (`outsideCity`) e de quais cidades (`outsideCities`, V17), e a tela
  avisa. Sem cidade no endereço, entra. O distrito postal não conta: "Dublin 8" é Dublin.
  A cidade vem de `locality` e de `postal_town` (no Reino Unido é só essa; antes valia o condado e
  "Birmingham" saía como "West Midlands"); só sem as duas vale o município (`admin_area_level_2`).
  Cidade escrita em português ("Turim"): se a 1ª página não trouxer nenhum lugar dela, 1 consulta
  ao Geocoding (cache de 30 dias, trava própria) diz o nome do Google ("Torino") e os dois valem.
  Sem a Geocoding API na chave, vale só o nome digitado, e a busca diz o motivo.
  Na **Austrália** o endereço só tem o bairro ("West End QLD"), nunca a cidade, então vale a
  distância: até 30 km do centro dos resultados da 1ª página que trazem o nome da cidade (ou de
  todos, se nenhum traz); na cobertura total, o retângulo da cidade. O cliente entra com a cidade
  pesquisada. É para isso que o field mask pede `places.location` (SKU Pro; a chamada já é Enterprise
  e não muda de preço).
  Se nada da 1ª página é da cidade, a busca **para nela** em vez de gastar mais 2 consultas, e avisa.
- **Resultados**: só `OPERATIONAL`; o mesmo lugar em duas páginas entra uma vez. Site
  classificado em `NONE`/`SOCIAL`/`DEAD`/`SITE` (Instagram, Facebook, Linktree, wa.me… contam como rede
  social). Score: site fora do ar +50, sem site +40, só rede social +30, celular +20, 20+ avaliações +10.
- **Site fora do ar** (`DEAD`, V32; `search/DeadSites`, `shared/web/SiteDns`): o Google tem o link, mas o
  domínio não existe mais. Contava como "tem site" e sumia da lista; agora aparece em "Só sem site", com o
  maior score, e a tela diz quantos são.
  - **Como se sabe**: só pelo DNS, grátis e sem abrir a página. Fora do ar é quando os dois servidores
    (`app.site-dns.servers`: 1.1.1.1 e 8.8.8.8) respondem que o domínio **não existe**, com e sem `www.`. Página
    com erro, certificado vencido, demora ou falta de resposta **não** contam: na dúvida, fica "tem site".
    Domínio que hoje é de outra pessoa também não aparece (ele existe). Vazio desliga (vitrify-qa).
  - **Quando**: no fim de cada busca; e os guardados que ainda não importei, a cada 3 dias
    (`DeadSites.scheduled`, 75 s depois de subir e a cada 6 h). Quem renovou o domínio volta a "tem site".
  - **Verificação na web**: quem está com o site fora do ar também é verificado. Site novo achado com certeza →
    "tem site"; o mesmo endereço morto, que a busca ainda lembra, não conta como site.
  - **Ao importar**, confere de novo o domínio e o link que o Google mostra hoje (vem nos detalhes do lugar,
    sem custo a mais): tiraram o link → importa como sem site; outro site, ou o domínio voltou → 409 com o
    motivo, e o resultado passa a "tem site". O endereço morto vai para `client.dead_website`, nunca para
    `website` (que vira link na vitrine).
- **Importar**: nome, endereço, cidade/UF (dos componentes do endereço), telefone,
  site/Instagram/Facebook e horário de funcionamento vêm do resultado; o tema começa neutro.
  Mesmo `place_id` já cadastrado → liga ao cadastro existente. Sem telefone ou na lista "não
  contatar" → recusado com o motivo.
- **Sem horário no Google** (V35): cada resultado diz se a ficha não mostra o horário (`withoutHours`), com o filtro
  `semHorario` e a conta por busca (só os sem site, em aberto). Não muda o score. Ao importar vale o que o Google
  mostra hoje (o horário vem nos detalhes do lugar, na mesma consulta): se já colocaram, ele vai para o cadastro
  sem a marca; só quem não tem horário nem na busca nem hoje fica com `client.google_hours_missing`.
- **Detalhes do lugar na importação** (1 consulta por cliente novo, Place Details (New), SKU
  Enterprise + Atmosphere: 1.000 grátis/mês, depois US$ 25 por 1.000; trava própria,
  `MAPS_MONTHLY_LIMIT_DETAILS`, padrão 900): as **comodidades** da aba "Sobre" do Maps (entrega,
  para viagem, café da manhã, acessibilidade, pagamento, estacionamento…, editáveis no cadastro)
  e a **nota** com o número de avaliações e o link do lugar (só leitura; a vitrine mostra se
  "mostrar a nota na vitrine" — marcado sozinho quando a nota é 4,0 ou mais). Feita fora da
  transação; sem chave, sem cota ou com erro do Google, importa do mesmo jeito sem comodidades.
  Quem ficou sem tem **"Buscar no Google"** no cadastro: 1 consulta na mesma cota, atualiza a nota
  e marca o que achar sem desmarcar o que já estava; as comodidades só valem ao salvar.
  **Por tipo de negócio** (pela categoria, o mesmo classificador do ícone da vitrine: comida, loja,
  beleza, saúde, academia, pet, automotivo, escritório, serviços em casa, outros): cada um vê as
  suas comodidades (loja: provador, troca facilitada, retirada na loja; beleza: hora marcada…) e
  as comuns a todos (acessibilidade, pagamento com Pix e parcelamento, estacionamento, banheiro,
  Wi-Fi, ar-condicionado). `GET /api/amenities?category=` devolve o catálogo da categoria; ao
  salvar, o que não vale para a categoria é descartado. As que o Google não informa (provador,
  hora marcada…) são marcadas no cadastro.
  O texto das avaliações não é trazido (termos do Google e dado de terceiros) nem o cardápio
  (a API não tem); o cardápio entra pelo "colar lista" do cadastro.
- **Verificação na web** (`search/web/`, V21): muito negócio tem site ou Instagram e não os ligou à
  ficha do Maps. O bloco "Resultados da web" do Maps mostra; a Places API não entrega. Depois de
  cada busca (até 60 por vez), o nome e a cidade de quem está sem site vão para a busca da
  **Tavily**, e `WebPresence` decide, só com regras, o que é dele:
  - **site**: o endereço tem que ser o nome do negócio (`save-h2o.com`), sozinho ou com palavras do
    ramo e da cidade. É isso que separa o site dele do guia que só cita o nome
    (`locallyirish.ie/business/save-h2o`), sem depender de uma lista de guias — que existe
    (`search/listing-sites.txt`) para os guias com nome parecido;
  - **Instagram e Facebook**: só perfil (nada de post, reel ou grupo), com o nome do negócio;
  - **com certeza** quando a página tem o telefone dele ou, com nome bem próprio, a cidade; o resto
    sai como "Confira". Num perfil, a cidade só basta se o nome estiver no @: se ele aparece só no
    título, pode ser um xará da mesma cidade. Só o que é certo muda o badge, o score e o filtro "sem
    site" e entra no cadastro ao importar. "Não é" guarda o endereço, para não voltar;
  - **palavras que não provam nada**: as do ramo (`search/generic-words.txt`, também escritas juntas:
    `carwash`) e as de rua (`search/street-words.txt`). "Moss Lane Hand Car Wash" precisa do nome
    inteiro no endereço ou do telefone, porque a rua tem outros negócios.

  O resumo da busca quase nunca tem o telefone, então o `SiteReader` abre a página inicial de até 3
  candidatos (grátis, fora da cota) e para no primeiro que se confirma; ela também diz qual é o perfil
  dele. O endereço vem da internet: só abre http(s) na porta padrão, com todos os IPs públicos, e
  confere de novo a cada redirecionamento; sem isso, um resultado poderia apontar para a rede de casa.
  São 10 s e 2 MB no máximo, sem executar nada. `app.web-search.open-sites=false` desliga (vitrify-qa).

  **O que a busca não mostra** (18/12/2026), também grátis, só abrindo páginas:
  - **página de links** (Linktree, Beacons, bio.site, Taplink…): se é o "site" da ficha do Google, ou se a
    busca a achou com o nome e o telefone dele, o app abre e segue até 3 links. Site com o nome dele, ali, é
    certo sem outra prova, porque foi ele quem pôs; sem o nome, precisa do telefone. Ela também diz qual é o
    Instagram dele. Ao importar, o site certo entra no lugar do Linktree;
  - **endereço óbvio** (`AddressGuess`): sem site certo até aí, tenta até 12 endereços montados com o nome e
    as terminações do país (`azlandrivingschool.com`), todos ao mesmo tempo, com 5 s no total. Só é certo com
    o **telefone** dele na página; o nome inteiro com a cidade fica em "Confira"; menos que isso é ignorado.

  Os jeitos de montar o endereço saíram dos 4.300 negócios do banco com site no Google: o endereço certo está
  entre os palpites em 52% deles. Medido abrindo de verdade: em 150 desses, 53 saíram certos (todos com o
  telefone na página) e 8 corretos para conferir, nenhum errado; em 150 sem site no Google, 3 tinham site e
  apareceram como certos, sem nenhum palpite errado. O nome e a cidade não bastam: `mauropereira.pt` é de um
  consultor imobiliário xará do massagista, também de Lisboa. Custa uns 3 s por negócio sem site, então uma
  busca com 60 leva uns 3 minutos a mais.

  Medido com a Tavily de verdade em 04/12/2026, com 21 negócios de site conhecido: 16 saíram certos, 2
  corretos para conferir, 1 errado para conferir, 1 não foi achado e 1 só tem página de agendamento; nenhum
  "certo" errado. As regras foram ajustadas com essa mesma amostra, então espere um pouco menos. O que a
  medição ensinou: pedir 20 resultados (custa o mesmo que 5), **não** pedir `include_raw_content` (o texto
  quase nunca vem e some com sites da lista) e, se voltam menos de 5, perguntar de novo com o país no texto.

  Primeiro uso de verdade, no mesmo dia: 26 lava-rápidos de Liverpool e Dublin, 30 verificações. Um Instagram
  saiu como certo sem prova (um xará da mesma cidade) e três endereços em "Confira" vinham de palavras como
  "lane" e "carwash"; as regras acima são a correção e os casos viraram teste. Quem não tem telefone no Maps
  não é verificado.

  O resultado fica em `web_check` por lugar e vale 30 dias (o mesmo lugar em duas buscas não gasta
  duas vezes; a retenção apaga com 60, menos os recusados). O botão do cadastro, dentro dos 30 dias e sem
  site certo, tenta de novo só a parte grátis (o Linktree e o endereço óbvio). Para a Tavily só vão o nome
  e a cidade.
  Trava própria (`sku = WEB_SEARCH`, limite em Configurações, teto `WEB_SEARCH_MONTHLY_LIMIT`,
  padrão 900; 0 = desligada), antes de cada tentativa. Sem chave ou com erro, a busca segue igual e
  a tela diz o motivo. A Custom Search do Google não serve (fechada para clientes novos) e ler a
  página do Maps por robô é contra os termos.

  **Reserva: Exa** (V28). Quando a Tavily diz que os créditos do mês acabaram (HTTP 432/433) ou chega ao
  limite local, a mesma pergunta segue pela Exa (`POST /search`, busca `lite`, 10 resultados, país em
  ISO, trechos de 500 caracteres no lugar do resumo). Depois da recusa, as perguntas vão direto para a
  Exa por 12 horas; passado isso, uma volta a tentar a Tavily (a recusa não é cobrada). A Exa tem a sua
  trava (`sku = WEB_SEARCH_EXA`, limite em Configurações, teto `EXA_MONTHLY_LIMIT`, padrão 2.000;
  0 = sem reserva) e dá US$ 10 por mês sem cartão: acabou, ela recusa com 402. Sem `EXA_API_KEY`, tudo
  fica como antes. `web_check.provider` guarda quem respondeu, para comparar a qualidade das duas.

  Medido com a Exa de verdade em 07/12/2026, com 50 negócios de site conhecido (5 por país: PL, PT, AU,
  NZ, CL, CO, MX, IE, GB e IT; US$ 0,20): 30 certos, 5 corretos para conferir, 2 errados para conferir e
  12 não achados (3 são redes grandes). Dois "certos" pareciam errados, mas eram o site de verdade de
  quem só tem página de agendamento no Maps. O único "certo" errado foi "Pogotowie Elektryczne"
  (Varsóvia), que quer dizer só "eletricista de plantão": `generic-words.txt` não tinha as formas
  polonesas. A lista foi completada com as palavras de ramo que se repetem nos nomes do banco
  (`elektryczne`, `pogotowie`, `24h`, `canalizador`, `contadores`, `juridico`, `urgencias`…), e o nome
  passou a casar com o plural em "-es" (esquentador → reparacaoesquentadoresbraga.pt). Depois disso, o
  mesmo eletricista vai para "Confira" e nenhum outro dos 50 mudou. A Exa acha menos que a Tavily, mas
  o que ela diz que é certo é certo: serve de reserva.
- **`known_place`** (só `place_id` + status, para sempre): VISTO → DESCARTADO → IMPORTADO →
  CONTATADO (o primeiro contato da fila marca; o "desfazer" volta para IMPORTADO). A tela de
  resultados mostra "Já contatado em 12/11", "Já importado", "Visto em…".
- **Retenção**: resultado não importado sai depois de 30 dias (ao subir e a cada 6 h).
- Os testes usam um Google simulado (WireMock, `src/test/resources/wiremock/`) — nunca a API real.

### Cidade inteira: busca em grade (fase 8)

- **Estimativa antes**: `POST /api/searches/estimate` acha o retângulo da cidade no Geocoding
  (`geometry.bounds`, ou o `viewport` se não vier), divide em células de ~8 km (de 1×1 até 6×6) e
  devolve: células, mínimo (1 requisição por célula), máximo sem dividir nenhuma (3 por célula),
  teto sugerido (o dobro, até o que sobra no mês) e quanto sobra. A tela mostra isso e só cria a
  busca no "Confirmar", com o teto (`requestBudget`) que ficou no campo: entre o mínimo e o que
  sobra no mês (400 fora disso). Bairro não vale na grade.
- **Execução**: cada célula vai no `locationRestriction.rectangle` (o mesmo em todas as páginas),
  com só a categoria no texto. Célula que volta cheia (60) é dividida em 4 (quadtree, até 4
  níveis). O mesmo `place_id` em várias células entra uma vez. A busca mostra o andamento
  (células feitas / previstas / divididas e requisições / teto).
- **Teto da busca**: a trava conta as requisições desta busca junto com a do mês; ao chegar no
  teto para sem chamar e termina `DONE` com o aviso "Parou antes de cobrir tudo: … N célula(s)
  ficaram sem busca." (sem nenhuma página → `FAILED`).
- **Geocoding** é outro SKU (Essentials: 10.000 grátis/mês, US$ 5 por 1.000), com trava própria
  em `api_usage_log` (`sku = GEOCODING_ESSENTIALS`): limite em Configurações, nunca acima de
  `MAPS_MONTHLY_LIMIT_ESSENTIALS` (padrão 9.000). As coordenadas ficam 30 dias em `geocode_cache`
  (o máximo dos termos; a retenção apaga as vencidas), então estimar de novo e executar não
  consultam outra vez. Recusas viram mensagem: cidade não encontrada, chave sem a Geocoding API…

## Histórico e resultado (resumo)

| Endpoint | O que faz |
|---|---|
| `PUT /api/clients/{id}/outcome` | registra um resultado (fica no histórico): `AMOSTRA_ACEITA` · `FECHADO` (`dealValue`, `currency` — vazio = a do país, `tier`, `monthlyValue`, `chosenTemplate`) · `RECUSOU` (`refusalReason`; `OUTRO` exige `refusalNote`; `addToDoNotContact`); `decidedOn` opcional (nem no futuro, nem antes do primeiro contato) |
| `POST /api/clients/{id}/responded` · `POST /api/clients/{id}/notes` | "o cliente respondeu" (`note` e `respondedOn` opcionais) · nota livre |
| `GET /api/answers` | tela "Respostas": `waiting`, quem recebeu o primeiro contato e ainda pode responder (os "sem resposta", até 90 dias), e `recent`, o que foi registrado nas últimas 24 h |
| `POST /api/answers/{id}/undo` | desfaz um "respondeu" ou um resultado: 204; 409 se passou de 24 h ou se o cliente já tem algo mais novo |
| `GET /api/clients/{id}/timeline` | tudo o que aconteceu, mais recente primeiro, + quando vira "sem resposta" |
| `GET /api/videos/pending` | painel "Vídeos a enviar": quem aceitou a amostra, com o status do vídeo |
| `POST /api/clients/{id}/send-video` | `{waUrl, videoUrl}`: registra o envio do vídeo (fora do limite diário) |

- **Funil** (§4.6): `ENVIADO → RESPONDEU → AMOSTRA_ACEITA → VIDEO_ENVIADO → FECHADO`, com
  `RECUSOU` e `SEM_RESPOSTA` a qualquer momento depois do contato. Resultado só depois do
  primeiro contato; "sem resposta" não se registra à mão.
- **Registro com um clique** (V33): os motivos `RECEBE_MUITAS_OFERTAS` e `FAZ_COM_IA`, a data real da
  resposta (outro dia = meio-dia, ou logo depois do que já aconteceu nele) e o "desfazer". Para
  isso, `outcome` e `client_event` guardam quando foram registrados (`registered_at`) e a situação
  do cliente antes e depois. Desfazer apaga a linha: relatórios e freio voltam a como estavam, o
  telefone marcado sem WhatsApp volta, e sai do "não contatar" quem entrou por aquele registro.
- **"Sem resposta" automático** (`NoResponseJob`, ao subir e de hora em hora): quem espera o
  cliente (`ENVIADO`, `RESPONDEU`, `VIDEO_ENVIADO`) e passou N dias (Configurações, padrão 7)
  sem nenhuma atualização — envio, resposta, nota ou resultado — vira `SEM_RESPOSTA`, com um
  resultado "automático" na timeline. Uma resposta registrada com atraso conta a partir do registro.
  Se o cliente aparecer depois, "respondeu" volta o funil.
- **Vídeo só depois do aceite** (regra 10): `send-video` exige `AMOSTRA_ACEITA` (ou reenvio em
  `VIDEO_ENVIADO`), vídeo `PRONTO` na versão mais nova, fora do "não contatar" e template de
  vídeo no idioma do cliente; não conta no limite diário; "desfazer" em 10 s volta para `AMOSTRA_ACEITA`.
  Quem já recebeu o vídeo no primeiro contato (jeito "texto + vídeo") não aparece em "Vídeos a enviar".
- **Bloqueio ou denúncia** alimenta o freio de qualidade da Fila do dia (recusa educada, só com o
  percentual ligado); com `addToDoNotContact`, põe o cliente no "não contatar" na hora. Moeda sem país mapeado: BRL.
- **Timeline**: cadastro (e a busca de origem), vitrines, Fila do dia (pulado/adiado), envios
  (desfeitos riscados), respostas, notas, resultados e "não contatar".

## Relatórios (resumo)

Todos aceitam os filtros globais: `?from=2026-11-01&to=2026-11-30&country=BR&city=Maringá&category=Padaria&template=moderno&searchId=…`
(datas no meu fuso, inclusivas; tudo opcional).

| Endpoint | O que traz |
|---|---|
| `GET /api/reports/summary` | KPIs: buscas, leads encontrados, cadastrados, vitrines, primeiros contatos, taxas de resposta / aceite / fechamento, recusas, valor fechado e mensalidades por moeda, tempo médio até a resposta (h) e até fechar (dias) |
| `GET /api/reports/funnel` | encontrados → cadastrados → com vitrine → primeiro contato → responderam → aceitaram → fecharam |
| `GET /api/reports/by-dimension?dim=country|city|category|template|message` | enviados, respostas, aceites, fechamentos e recusas por país, cidade, categoria, modelo ou jeito do primeiro contato (`IMAGEM` / `TEXTO` / `VIDEO`: compare a resposta, não o aceite — só com texto, aceitar é pedir para ver) |
| `GET /api/reports/refusal-reasons` | motivos de recusa |
| `GET /api/reports/timeseries?granularity=week|month` | primeiros contatos (pela data do envio) × aceites (pela data do aceite), sem buracos |
| `GET /api/reports/send-timing` | taxa de resposta por dia da semana e hora do envio — quando abordar |
| `GET /api/reports/queue` | Fila do dia por dia: selecionados, enviados, pulados, adiados, limite, freio; média da liberação ao envio |
| `GET /api/reports/maps-usage?months=12` | requisições por mês (horário do Pacífico) × cota grátis, custo estimado |
| `GET /api/reports/export.csv?type=clientes|envios|resultados` | os meus dados em CSV |

- **Coorte do primeiro contato**: as taxas olham quem recebeu o primeiro contato no período (e
  passa nos filtros) e contam o que aconteceu com essas pessoas, quando quer que tenha sido.
  "Respondeu" = marcou "respondeu" ou registrou qualquer resultado (aceite, fechou, recusou);
  "aceitou" inclui quem fechou; "recusou" = o último resultado é recusa. O modelo é o da vitrine
  que foi no primeiro contato. Volumes (buscas, leads, cadastros, vitrines) contam o período.
- **Valor fechado**: o último fechamento de cada nível de cada cliente. Fechar de novo no mesmo
  nível corrige o valor; fechar em outro nível soma. Sem nível (os antigos) conta como nível 1.
  **Mensalidades**: a do último fechamento que a informou; 0 = deixou de ter.
- **CSV**: UTF-8 com BOM, `;`, vírgula decimal, datas no meu fuso. Nunca resultado bruto de
  busca do Google (termos, §9). Célula que começa com `= + - @` ganha `'` na frente (proteção
  contra fórmula no Excel) — por isso os telefones aparecem como `'+5544…`.
- Índices da V6 para as consultas por período e para a coorte (primeiro contato por cliente).

## Testes

```powershell
mvn test    # sobe um Postgres descartável via Testcontainers (Docker precisa estar ligado)
```

O Google (Places e Geocoding) e a Tavily são simulados com WireMock (respostas em
`src/test/resources/wiremock/`), e nenhum site de exemplo é aberto (`PlacesMockConfiguration.FakeSites`).

De fora para dentro (fase 9): o `..\vitrify-qa` testa o app rodando — REST Assured nos endpoints e
Playwright na jornada completa pela tela — num ambiente próprio (`env\up.cmd`: Postgres na 5436,
este backend na 8091, o frontend na 5175, Google simulado). Ver o README de lá.

## Portas

| Serviço | Endereço |
|---|---|
| Backend | `127.0.0.1:8081` |
| Postgres | `127.0.0.1:5435` |

Tudo com bind explícito em `127.0.0.1` — nada fica exposto na rede local.

## Estrutura

```
src/main/java/com/joao/vitrify/   módulos por feature (auth, search, client, showcase,
                                  outreach, proposal, outcome, report, settings, shared)
src/main/resources/db/migration/  Flyway: V1 esquema, V2 países, V3 templates de mensagem,
                                  V4 campos de importação dos resultados do Google, V5 client_event,
                                  V6 índices dos relatórios, V7 busca em grade + geocode_cache,
                                  V8 resultados de outra cidade, V9 comodidades e nota do Google,
                                  V10 polonês (país PL + templates), V11 frases de benefícios
                                  (finalidades novas + contact_attempt.follow_up_message),
                                  V12 fotos e vídeos da vitrine (client_media + 3 caixas),
                                  V13 depoimentos ("O que dizem os clientes"),
                                  V14 preços por nível e país, V15 proposta (templates + o que foi
                                  proposto em contact_attempt), V16 nível e mensalidade no resultado,
                                  V17 nomes das cidades na busca, V18 dados legais no cadastro,
                                  V19 pasta do cliente com o nome dele, V20 limite dos detalhes do
                                  lugar, V21 verificação na web (web_check + limite), V22 primeiro
                                  contato só com texto, V32 site fora do ar (search_result.site_dead,
                                  client.dead_website, template SITE_FORA_DO_AR), V33 registro
                                  rápido de respostas (motivos novos + o que "desfazer" precisa),
                                  V34 recusa educada fora do freio, V35 ficha do Google sem horário
                                  (client.google_hours_missing, template SEM_HORARIO)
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
| 5 | Busca Google Places + trava de cota | ✅ (falta a 1ª busca real, com a chave no `.env`) |
| 6 | Histórico, resultado e job "sem resposta" | ✅ |
| 7 | Relatórios + dashboard + CSV | ✅ |
| 8 | Busca com grade (quadtree) + estimativa | ✅ (falta a 1ª busca real: chave com Places API (New) **e** Geocoding API) |
| 9 | `vitrify-qa` (REST Assured + Playwright E2E) | ✅ (repositório próprio em `..\vitrify-qa`) |
