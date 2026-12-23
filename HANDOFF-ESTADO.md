# HANDOFF — estado atual do Vitrify (4 de dezembro de 2026)

Para a próxima sessão (outro chat/assistente) que vai continuar o projeto. Leia isto primeiro;
depois, se precisar de detalhe, o `HANDOFF.md` (a especificação original: funcionalidades, modelo
de dados, regras invioláveis em §1) e os READMEs dos 3 repositórios.

---

## 1. O que é

**Vitrify** é um dashboard **pessoal** de prospecção, só em **localhost**, de um único usuário (o
dono, João). Fluxo:

1. Busca estabelecimentos no Google Places (país, estado, cidade, tipo) — uma busca (até 60) ou
   a **cidade inteira** em grade, com estimativa de custo antes.
2. Importa o lead (vira cliente, com as comodidades e a nota do Google) ou cadastra à mão.
3. Gera **vitrines** (sites de exemplo) em 3 modelos — clássico, moderno, minimal — com PNG
   desktop/mobile, ZIP publicável e vídeo (rolagem da página, FFmpeg).
4. Primeiro contato pelo **WhatsApp no modo assistido** (o sistema prepara o link do WhatsApp
   Web com a mensagem no idioma do país; o dono envia) — **só pela Fila do dia**, com trava de limite.
5. Registra resposta, aceite da amostra, recusa, fechamento → histórico → **relatórios**.
6. O vídeo só vai depois que o cliente aceita a amostra — a não ser no jeito "texto + vídeo" do
   primeiro contato (Configurações; teste de 09/12/2026), em que vai já na primeira mensagem.

---

## 2. Repositórios e pastas

```
C:\Projetos\Vitrify\           (pasta comum — NÃO é repositório)
├── Backend\      → github.com/JoaoAriza/Vitrify-backend   (este arquivo e o HANDOFF.md moram aqui)
├── Frontend\     → github.com/JoaoAriza/Vitrify-frontend
├── vitrify-qa\   → github.com/JoaoAriza/Vitrify-qa        (testes de fora: API + E2E)
└── storage\      (uploads, PNGs, ZIPs, vídeos — fora dos repositórios, nunca no git)
```

- Branch `main` nos três. Os três usam `git config core.hooksPath .githooks` (pre-commit com
  **gitleaks** + bloqueio de `.env`/`storage`).
- As pastas precisam ficar **lado a lado** com esses nomes: o backend grava em `..\storage` e o
  `vitrify-qa` usa `..\Backend` e `..\Frontend`.

---

## 3. Stack e portas

| Parte | Tecnologia |
|---|---|
| Backend | Java 21, Spring Boot 4.2 (Spring 7, **Jackson 3 = `tools.jackson`**), Postgres 16 (Docker), Flyway V1–V35, Thymeleaf standalone (vitrines), Playwright Java (PNG), FFmpeg (vídeo), Bucket4j (rate limit), libphonenumber |
| Frontend | React 19, TypeScript, Vite 8, React Router 8, TanStack Query 5, axios, react-hook-form + zod, Recharts, CSS Modules, Vitest |
| QA | REST Assured + JUnit, Playwright Java (E2E), WireMock (Google simulado) |

| Serviço | Desenvolvimento | Ambiente de teste (`vitrify-qa`) |
|---|---|---|
| Backend | 127.0.0.1:8081 | 127.0.0.1:8091 |
| Frontend (Vite) | 127.0.0.1:5174 | 127.0.0.1:5175 |
| Postgres | 127.0.0.1:5435 (container `vitrify-postgres`) | 127.0.0.1:5436 (tmpfs, descartável) |
| Google simulado | — | 127.0.0.1:8099 (WireMock dentro dos testes) |

Tudo com bind em `127.0.0.1` (regra 1 do HANDOFF).

---

## 4. Como rodar

**Desenvolvimento** (dois terminais):
```
cd /d C:\Projetos\Vitrify\Backend && docker compose up -d && mvn spring-boot:run
cd /d C:\Projetos\Vitrify\Frontend && npm run dev            → http://127.0.0.1:5174
```
- O `Backend\.env` **não está no git** (segredos). Criar a partir do `.env.example`: `DB_PASSWORD`,
  `ADMIN_EMAIL`/`ADMIN_PASSWORD` (só semeiam um banco vazio), `GOOGLE_MAPS_API_KEY`, `TAVILY_API_KEY`
  (opcional, verificação na web), `EXA_API_KEY` (opcional, reserva da Tavily), limites de cota.
- Primeira vez numa máquina: instalar o Chromium do Playwright (PNGs), na pasta Backend:
  `mvn exec:java -D exec.mainClass=com.microsoft.playwright.CLI -D exec.args="install --only-shell chromium"`;
  FFmpeg completo (`winget install Gyan.FFmpeg`); gitleaks (`winget install Gitleaks.Gitleaks`).

**Testes:**
```
Backend:     mvn test        (Testcontainers; vídeo precisa do FFmpeg no PATH)      — último: 871/871
Frontend:    npm test ; npm run lint ; npm run build                              — último: 228/228
vitrify-qa:  env\up.cmd  →  mvn test  →  env\down.cmd                             — último: 36/36
```
O `env\up.cmd` compila o backend, sobe Postgres de teste + backend + Vite em portas próprias (pode
rodar com o ambiente de desenvolvimento ligado). Admin de teste em
`vitrify-qa\qa-support\src\main\resources\qa.properties` (só do banco descartável).

---

## 5. Regras de trabalho com o dono (IMPORTANTE)

1. **Responder em português.**
2. **Ele mesmo commita.** Nunca rodar `git add`, `git commit`, `git push` nem `git rm --cached` nos
   repositórios dele — o stage é dele. Ao fim de cada entrega: rodar os testes, parar os servidores
   que você subiu e entregar os **comandos de commit em sintaxe cmd** (`cd /d`, `&&`), separados
   por repositório, mensagens em PT-BR minúsculas e sem acento: `feat(modulo): ...`,
   `fix(...)`, `test(...)`, `docs: ...`, terminando com `git push`.
3. **Uma coisa por vez**: terminou, para e mostra o resultado antes de seguir.
4. **Chamada real paga ao Google é decisão dele** — nunca rodar por conta própria. Testes sempre
   contra o Google simulado (WireMock); a chave real nunca entra em teste, log ou chat.
5. **Não usar o banco nem o login de desenvolvimento dele** para testar. Para ver algo na tela, usar
   o ambiente do `vitrify-qa` (`env\up.cmd`, admin de teste) ou um banco descartável. Leitura no
   banco de dev só para diagnóstico.
6. **Só parar processos que você subiu** (conferir a linha de comando antes de matar).
7. **Downloads/instalações**: pedir permissão antes (dizer o quê, de onde, tamanho).
8. **Sandbox**: as ferramentas do assistente podem rodar num sandbox com visão própria de parte do
   disco (ex.: `%LOCALAPPDATA%\ms-playwright`). O que for instalado por elas pode não existir para
   ele. Validar setup/ambiente no **terminal real** dele, não só na sua shell.
9. Explicar decisões com o porquê; quando algo tiver custo, risco ou termo de uso envolvido
   (Google, WhatsApp, LGPD), dizer antes e deixar a decisão com ele.

---

## 6. Regras do produto (resumo do HANDOFF §1 — não negociar)

1. Tudo em 127.0.0.1. 2. Chave do Google só no backend (`.env`), nunca no frontend/log/git.
3. Trava de cota antes de **toda** chamada ao Google. 4. Testes nunca chamam a API real.
5. Segredos só no `.env`; gitleaks no pre-commit. 6. Thymeleaf: nada de `th:utext` com dado de
cliente/Google (XSS). 7. Nunca fotos do Google Places na vitrine. 8. WhatsApp só assistido (sem
envio automático, sem libs não oficiais, sem Cloud API); todo primeiro contato pela Fila do dia.
9. Commits pequenos, PT-BR; nunca `.env` nem `storage/`. 10. Vídeo só depois de `AMOSTRA_ACEITA`.

Mais: limite fixo de 50 primeiros contatos/dia no código; login com 5 tentativas/min por IP;
sessão com cookie HttpOnly + CSRF (não JWT).

---

## 7. O que já está pronto

As fases 0–9 do HANDOFF §10 estão entregues (cadastro, vitrines 3 modelos + vídeo, contato,
Fila do dia, busca + cota, grade com estimativa, histórico/funil/"sem resposta", relatórios + CSV,
`vitrify-qa`). Depois disso, a pedido do dono:

| Entrega | Onde |
|---|---|
| Busca descarta resultado de **outra cidade** (o Text Search casa o nome da cidade em ruas/nomes) e avisa quantos | `search/CityMatch`, V8 `search.outside_city` |
| Coluna **Website** nos resultados da busca (endereço como no Maps) | `Frontend pages/SearchResultsPage` |
| **Detalhes do lugar na importação** (Place Details Enterprise + Atmosphere, 1 consulta por cliente novo, cota própria `MAPS_MONTHLY_LIMIT_DETAILS`=900): comodidades da aba "Sobre" + nota/avaliações + link do Maps | `search/places/PlaceDetails`, `PlacesClient.details`, `SearchImporter`, V9 |
| **Vitrines completas**: destaques no topo, comodidades por grupo, seção de avaliações (nota, estrelas, "Ver avaliações no Google"), "Cardápio" para comida; 7 idiomas | `showcase/render/*`, `templates/showcase/*`, `showcase/i18n/*` |
| **Polonês (pl)** completo: rótulos da vitrine, templates de primeiro contato e vídeo, país PL (PLN, `Europe/Warsaw`), frontend; fontes com o subset `latin-ext` (ą ć ę ł ń ś ź ż) do Fontsource 5.3.0. Textos sem passado (em polonês o passado muda com o gênero de quem fala) | `SupportedLocales`, `labels_pl.properties`, V10, `ShowcaseFonts` |
| **Frase de benefícios** depois da mídia, em templates separados nos 8 idiomas: curta depois da imagem do primeiro contato (`BENEFICIOS_AMOSTRA`), completa em tópicos depois do vídeo (`BENEFICIOS_VIDEO`). Botão "Copiar frase de benefícios" no aviso de envio (fila, tela do cliente, vídeos pendentes), prévia nos painéis e no item da fila, frase gravada no histórico. Nunca bloqueia: sem template, não há frase | `TemplatePurpose`, `ContactService.followUp`, V11 `contact_attempt.follow_up_message`, `Frontend contact/FollowUp` |
| **Fotos e vídeos da vitrine**: 3 caixas no cadastro (fundo do topo, galeria de fotos, vídeos na galeria); fundo = foto ou vídeo próprio (ou a foto principal) com película escura e texto por cima nos 3 modelos; galeria até 8 fotos + 3 vídeos depois dos serviços. Vídeo convertido pelo FFmpeg (MP4 sem som, ≤ 1280 px, fundo 20 s / galeria 30 s, capa). Versão copia a mídia; PNG/vídeo de rolagem mostram a capa; prévia serve os vídeos com Range; ZIP em `assets/media/` | `client/media/*`, `showcase/video/ClipEncoder`, `render/ShowcaseMedia`, `PreviewController`, V12 `client_media`, `Frontend clients/form/MediaManager` |
| **O que dizem os clientes**: até 6 depoimentos digitados no cadastro (texto, quem escreveu, nota 1–5), com a autorização de quem escreveu — nunca copiados do Google (decisão do §8 mantida). Cartões com estrelas logo depois das avaliações nos 3 modelos e 8 idiomas; só aparece se houver algum; versão guarda os depoimentos no snapshot. Estrelas com `--star` (3:1 no fundo claro) | `client/Testimonial`, V13 `client.testimonials`, `templates/showcase/fragments.html` (`testimonials`), `Frontend clients/form/TestimonialsEditor` |
| **Cartões que aparecem ao rolar** no modelo moderno: fade-in subindo, ligado à rolagem, só com CSS (sem script, CSP intacta). Topo parado; no desktop, destaques também. PNG sai sem o efeito e o vídeo de rolagem mostra. Vale para versões geradas depois dele (as antigas guardam o HTML delas) | `showcase/css/moderno.css` (`@keyframes reveal`), `FrameCapturer` (`STOP_CLOCK`), `ShowcaseScreenshotter` (`ReducedMotion.REDUCE`), `ShowcaseRevealTest` |
| **Níveis, preços e proposta** (parte comercial da planilha do dono): 5 níveis, preços por país editáveis em Configurações (16 países; Espanha sem tabela), nível sugerido pela categoria, proposta pelo WhatsApp Web no idioma e na moeda do cliente (só depois da resposta, fora do limite, desfazer em 10 s), nível e mensalidade no fechamento, que começa pela última proposta. Relatórios: outro nível soma, mesmo nível corrige; KPI de mensalidades; CSV `resultados` com `nivel` e `mensalidade` | `proposal/*`, `proposal/i18n/*`, V14 `tier_price`, V15 `contact_attempt.proposal_*`, V16 `outcome.tier`/`monthly_value`, `Frontend proposal/*` |
| **Comodidades por tipo de negócio** (comida, loja, beleza, saúde, academia, pet, automotivo, escritório, serviços em casa, outros); comuns a todos: acessibilidade, pagamento (com Pix e parcelamento), estacionamento, banheiro, Wi-Fi, ar | `client/Amenity` (+ `Family`), `CategoryIcon.family()`, `GET /api/amenities?category=` |
| "**Colar lista**" no cadastro: uma linha por item, preço no fim; marcadores embaixo do item, "Inclui:"/"Highlights:"/"Ingredientes:" e "pão, carne, queijo" viram a composição; prévia antes de entrar e opção de trocar a lista inteira | `Frontend clients/form/menuList.ts`, `ServicesEditor` |
| **Composição dos serviços e pratos**: o que a lavagem faz, o que vem no hambúrguer; lista com ✓ ou uma linha de cardápio, conforme o negócio; vários preços no mesmo item, separados por `\|` | `client/ServiceItem.includes`, `templates/showcase/fragments.html` (`serviceIncludes`) |
| **Privacidade nas vitrines (RGPD/GDPR, UK GDPR, LGPD)**: aviso no rodapé, sem script, nos 8 idiomas, com a lei e a autoridade do país; dados legais opcionais no cadastro (Impressum, NIF/VAT). Sem banner de cookies: a vitrine não usa nenhum. Textos escritos por nós, **sem revisão de advogado** | `showcase/render/PrivacyNotice`, V18 `client.legal_info`, `ShowcasePrivacyRenderTest` |
| **Ajustes depois do 1º lote de clientes** (04/12): PNG vai até o fim da página (era cortado em 7.000 px), cidade não se repete embaixo do endereço, inglês britânico fora dos EUA, título e texto juntos nos destaques. Valem para versões geradas depois | `showcase/ShowcaseScreenshotter`, `render/ShowcaseRenderer.hasCity`, `labels_en_GB.properties`, `showcase/css/base.css` |
| **Freio de qualidade conta clientes, não cliques** (04/12): corrigir um resultado grava outra linha, e as 3 linhas de um cliente só ligaram o freio e cortaram o limite pela metade | `outreach/contact/QualityBrake` |
| **Texto da vitrine não fica azul** ao clicar e arrastar; contato e rodapé continuam copiáveis | `showcase/css/base.css` |
| **Busca fora do Brasil**: texto no idioma do país, cidade pelo `postal_town` (Reino Unido), "Turim" = "Torino" pelo Geocoding, "Dublin 8" = Dublin, bairro da Austrália pela distância, e a tela diz de quais cidades eram os resultados que ficaram de fora. Se a 1ª página não traz ninguém da cidade, para nela | `client/CategoryNames`, `search/CityMatch`, `SearchRunner`, V17 |
| **Vídeo só da vitrine escolhida**: gerar as vitrines não gera mais vídeo; "Gerar vídeo" no cartão do modelo, um por versão, com troca (apaga o anterior). "Modelo preferido" virou só a sugestão do primeiro contato | `showcase/video/VideoJobs.request`, `ShowcaseService.defaultForContact`, `Frontend showcases/VideoPanel` |
| **Pastas do storage com o nome do cliente** em `showcases/`, `videos/` e `uploads/` (`delicias-da-mari-279d27`); renomear o cliente renomeia a pasta; as antigas (id) são renomeadas ao subir | `client/ClientFolders`, V19 `client.folder`, `Storage.move` |
| **Vídeo mais lento**: velocidade constante de 320 px/s (uma tela a cada 2,6 s) e 8–45 s; o easing cúbico passava ao triplo no meio da página. Vídeo antigo só muda com "Gerar de novo" | `showcase/video/ScrollPlan` |
| **Limite dos detalhes do lugar em Configurações** (antes só no `.env`) e botão **"Buscar no Google"** nas comodidades do cadastro, para quem ficou sem (1 consulta de detalhes) | V20, `search/ClientGoogleDetails`, `Frontend clients/form/AmenitiesEditor` |
| **Verificação na web**: depois de cada busca, quem está sem site no Maps é pesquisado pelo nome (Tavily), e um classificador só de regras separa o site e os perfis dele dos guias que só citam o nome, abrindo a página inicial do candidato para ver o telefone ou a cidade; sem prova, fica "Confira". Desde 18/12, o que a busca não mostra também é tentado, sem gastar consulta: o site dentro do Linktree dele e os endereços óbvios pelo nome (`AddressGuess`), que só são certeza com o telefone na página. Botão nos resultados e no cadastro. Trava e limite próprios (900). **Exa de reserva** (V28): quando a Tavily diz que os créditos acabaram ou chega ao limite, a pergunta segue pela Exa, com trava e limite próprios (2.000); depois da recusa da Tavily, 12 h direto na Exa | `search/web/*`, `search/WebChecker`, `WebChecks`, V21 `web_check`, `Frontend search/WebLinks`, `WebCheckStatus`, `clients/form/WebFinder` |
| **Primeiro contato só com texto** (opção em Configurações; o padrão continua texto + imagem): uma mensagem que pede para mandar o vídeo, nos 8 idiomas; relatório compara a resposta dos dois jeitos | V22 `first_contact_text_only`, `contact_attempt.text_only`, `TemplatePurpose.CONVITE`, `ReportService` (`dim=message`) |
| **Janela pelo horário de funcionamento** (05/12): a fila manda para o cliente enquanto o negócio está aberto (horário do cadastro, no fuso dele, cruzado com a minha disponibilidade); sem horário, a janela padrão, e o item da fila avisa | `outreach/contact/SendWindows`, `FirstContactGuard.windowsOf`, `Frontend pages/QueuePage` |
| **Resultado "WhatsApp não disponível"** (05/12): marca o telefone sem WhatsApp, bloqueia conversa e proposta, fica fora das taxas dos relatórios e do freio e devolve a vaga do dia (ele decidiu; "Completar fila" traz mais um). A V23 passou para ele os "Recusou: outro" com essa nota (3 clientes de 04/12) | `outcome/*`, `report/ReportService.cohort`, `QualityBrake`, `ContactAttemptRepository.countFirstContactsTakingSlot`, V23, `Frontend outcome/OutcomeForm` |
| **Primeiro contato novo** (06/12, ele pediu): nos 8 idiomas, com imagem e só texto. Parágrafos curtos; o que já está pronto; aviso de que é **só uma amostra** feita com as informações públicas e que dá para personalizar com fotos, logo, textos, serviços e preços que o cliente mandar; uma pergunta (posso mandar o vídeo?); e a saída educada também no modo com imagem. O antigo ficou como "(anterior)", fora do padrão; a troca só pegou padrão nunca editado | V27, `ContactIntegrationTests`, `VitrifyApplicationTests` |
| **Primeiro contato com vídeo** (09/12, ele pediu: dos 96 com imagem só 5 responderam, e a imagem do site inteiro chega no WhatsApp como uma tira fina). O jeito do primeiro contato virou um de três em Configurações: texto + imagem (padrão), só texto, **texto + vídeo**. Cada envio guarda o seu, e o relatório (`dim=message`) compara os três. No jeito com vídeo a Fila pede o vídeo de quem entra nela (gerar, fixar, completar e a cada atualização) e só libera o envio com o `envio.mp4` pronto; o clique baixa o vídeo e abre a conversa. Texto novo nos 8 idiomas ("O que acharam?"); a frase de benefícios é a mesma da imagem. Quem recebeu o vídeo de primeira não aparece em "Vídeos a enviar" | V29, `settings/FirstContactMode`, `showcase/video/VideoRequests`, `VideoJobs.requestIfMissing`, `QueueService.ensureVideos`, `ContactService.Draft`, `Frontend contact/sendFlow`, `FirstContactPanel`, `QueuePage` |
| **Limpeza dos vídeos** (09/12, ele pediu: com o primeiro contato com vídeo são ~20 vídeos por dia, ~23 MB cada). O master.mp4 é apagado assim que o envio e a capa passam na validação (a prévia da tela toca o envio). De quem saiu do funil (recusou, sem resposta, sem WhatsApp, "não contatar") há mais de 1 dia, o vídeo sai do disco e a vitrine volta a "sem vídeo", com a data na tela; "Gerar vídeo" refaz igual. O vídeo sendo gerado fica | V30 `showcase.video_discarded_at`, `showcase/video/VideoCleanup`, `VideoGenerator`, `Frontend showcases/VideoPanel` |
| **Limite por hora** (18/12, ele pediu: o WhatsApp começou a restringir a conta e ele não queria aumentar os 3 min; em 17/12 saíram 18 primeiros contatos em uma hora). No máximo 5 em qualquer janela de 60 minutos, ajustável em Configurações (0 = sem). Entra no mesmo "próximo em" do intervalo, e a tela diz quando quem segura é ele. Não muda o limite do dia nem o freio | V31 `app_settings.hourly_send_cap`, `FirstContactGuard.hourlyFreesAt`, `Frontend queue/format`, `SenderSettingsForm` |
| **Site fora do ar** (22/12, ele pediu: a Inglaterra está saturada e "faço com IA" virou resposta; quem tem no Google o link de um site que não existe mais precisa de verdade, e a mensagem começa com um aviso útil). 65 de 4.193 resultados com site estavam assim, escondidos como "tem site". Fora do ar = o DNS diz que o domínio não existe, nos dois servidores, com e sem www; na dúvida fica "tem site". Conferido no fim da busca, a cada 3 dias nos guardados, ao importar (com o link que o Google mostra hoje) e na hora de enviar. Texto próprio nos 8 idiomas com `{{siteAntigo}}`, sempre só texto, sem mexer no jeito escolhido em Configurações. Decidido: o link da ficha não é relido no dia do envio (custaria uma consulta); a tela leva ao Maps para ele conferir | V32, `shared/web/SiteDns`, `search/DeadSites`, `SearchImporter.recheckDeadSite`, `FirstContactGuard.oldSiteIsBack`, `ContactService`, `Frontend contact/DeadSiteNote` |
| **Registro rápido de respostas** (22/12, ele aprovou: tinha parado de registrar em 11/12 porque o formulário é longo, e os relatórios mostravam 8 respostas em 202 envios). Tela "Respostas" com os botões na linha de cada cliente, motivos novos "recebe muitas ofertas" e "faz com IA", data real da resposta e desfazer por 24 h. Decidido: os dois motivos contam no freio como "sem interesse" (era assim que entravam; ver a linha de baixo); a linha registrada fica no lugar até sair da tela, para um clique duplo não cair no cliente de baixo; resposta não pode ter data anterior ao primeiro contato | V33, `outcome/AnswerService`, `Registration`, `OutcomeService.answeredAt`, `QualityBrake.NOT_INTERESTED`, `Frontend pages/AnswersPage`, `outcome/quickAnswers` |
| **Freio só por bloqueio ou denúncia** (22/12, ele aprovou: na Itália o "não" vem educado, e registrar 5 atrasados com data recente cortaria o limite de 20 para 10). O percentual de recusas foi para 0 = não conta, como no limite por hora; acima de 0, a regra antiga volta sem mexer no código. Campo vazio na tela é erro, não 0 | V34, `QualityBrake`, `SettingsService.updateQueue`, `Frontend settings/QueueSettingsForm` |
| **Ficha do Google sem horário** (22/12, ele aprovou: outro motivo concreto para escrever, como o do site fora do ar). 370 de 6.434 resultados não têm horário na ficha; 53 deles bem avaliados, com telefone, sem site e ainda não importados. Selo, conta e filtro "Só sem horário" na busca, e texto próprio nos 8 idiomas, sempre só texto. Decidido: "incompleta" é só o horário (o que o app sabe com certeza e a pessoa arruma de graça); o site fora do ar vem antes; não muda o score (sem prova de que respondem mais); só marca sozinho quem for importado daqui para a frente; a ficha não é relida no dia do envio (custaria uma consulta), a tela leva ao Maps | V35, `SearchImporter.openingHours`, `Client.needsHoursNotice`, `ContactService.firstContactPurpose`, `Frontend contact/MissingHoursNote` |
| Correções: 502 em todas as telas (a JVM caía: ver §9, threads virtuais), 500 nos Relatórios (fila sem envio: `avg` nulo + `findFirst`), boot quebrando com `STORAGE_DIR` relativo padrão (`../storage`) | `report/ReportService.queue`, `shared/storage/Storage` |

**Situação real:** a chave do Google está configurada no PC do dono (faturamento do Google Cloud
deu trabalho: erro `OR_SBADL_05`, conta "encerrada / não está em situação regular", pré-pagamento
de R$ 150 — tudo resolvido por ele). A primeira busca real (padaria em Chapecó/SC) funcionou: 24
resultados, 2 requisições, a cota contou certo.

---

## 8. Decisões tomadas (não refazer sem falar com ele)

- **Texto das avaliações do Google NÃO vai para a vitrine**: os termos exigem autor junto e
  restringem guardar; é dado pessoal (LGPD); escolher só as boas seria propaganda enganosa. A
  vitrine mostra só a nota, o número e o link para as avaliações no próprio Google.
  O caminho escolhido (dez/2026) para "os melhores comentários" é **"O que dizem os clientes"**:
  depoimentos digitados no cadastro, que o próprio cliente recebeu e tem autorização para mostrar.
  **Tirar o nome e mostrar só o comentário também não** (perguntado em dez/2026): o autor junto da
  avaliação é exigência dos termos, e o texto sozinho ainda leva à pessoa numa busca.
- **Sem banner de cookies nas vitrines** (dez/2026): não há cookie, script, formulário nem nada
  carregado de fora, então não há o que consentir. O aviso de privacidade no rodapé basta enquanto
  isso for verdade (um teste confere).
- **Níveis 2 a 5: só a parte comercial mora no Vitrify** (dez/2026). O Vitrify gera o site do nível 1;
  painel, agenda, pedidos e pagamento precisam de servidor no ar e de dados de clientes finais, e o
  Vitrify é só localhost. A ideia do dono é uma base padronizada em outro repositório; ele ainda não
  decidiu se e quando. Os módulos avulsos da planilha ficaram de fora: repetem o que o nível 3 inclui.
- **O vídeo no primeiro contato virou um terceiro jeito, para testar** (09/12/2026, ele decidiu):
  antes a decisão era não mandar (regra 10, com o convite só com texto pedindo para mandar). Com
  5 respostas em 96 envios com imagem, ele quis ver se o vídeo chama mais atenção. A regra 10 vale
  para os outros dois jeitos. Não há estudo sério comparando texto, imagem e vídeo: a decisão é
  medir pelo relatório (`dim=message`: `IMAGEM`, `TEXTO`, `VIDEO`). O padrão continua texto +
  imagem; quem troca é ele, em Configurações.
- **Site e redes pela web: Tavily**, e não raspar o Maps (termos) nem a Custom Search do Google
  (fechada para clientes novos). Na dúvida, "Confira": um link errado iria para a vitrine.
- **Reserva da verificação na web: Exa** (dez/2026), porque dá US$ 10 por mês sem cartão. A Brave
  passou a pedir cartão; a Linkup fica de segunda opção (com e-mail Gmail, só US$ 5 por mês).
- **Cardápio do Maps NÃO**: a API não tem esse campo e scraping é proibido. Entra pelo "colar lista".
- Comodidades que o Google não informa (provador, hora marcada, Pix…) são marcadas à mão.
- Ao salvar o cadastro, o backend **descarta** comodidades que não valem para a categoria.
- Busca em grade: estimativa e teto confirmados antes de gastar; célula cheia (60) divide em 4 até
  4 níveis; Geocoding com cache de 30 dias.
- **Duas máquinas (PC e notebook) = dois bancos**: cota do Google, limite diário e "já contatado"
  NÃO são compartilhados. Orientação dada: usar uma máquina por vez e levar o banco junto
  (`pg_dump`/`pg_restore` + pasta `storage`), ou dividir os limites no `.env` de cada uma.

---

## 9. Pegadinhas conhecidas (já resolvidas — não cair de novo)

- **Não ligar `spring.threads.virtual.enabled` no Windows com Java 21.** Em dez/2026 a JVM inteira
  caiu (código `0xC0000005`, sem `hs_err`) com a Fila do dia abrindo, e todas as telas deram 502. O
  despejo em `%LOCALAPPDATA%\CrashDumps` parou ao retomar uma thread virtual, o quadro do
  [JDK-8335362](https://bugs.openjdk.org/browse/JDK-8335362). Um programa isolado caiu 6 de 6 vezes
  com threads virtuais e 0 de 6 com as comuns; dentro do Vitrify não se repetiu em teste de carga.
  Um teste confere que requisições e `@Async` usam threads comuns.
- `@Scheduled` chamando um `@Transactional` da mesma classe perde a transação (proxy): pôr
  `@Transactional` no próprio método agendado.
- `stream().findFirst()` sobre uma lista com elemento `null` lança NPE (foi o 500 dos relatórios).
- Endereço do Google fora do Brasil: no Reino Unido a cidade é `postal_town` (sem `locality`), na
  Espanha `admin_area_level_2` é a província, e a sigla do estado só faz sentido em BR/US/CA/AU (na
  Irlanda o Google devolve "D" para Dublin). Na Austrália `locality` é o bairro e a cidade não aparece
  em campo nenhum: a 1ª busca de Brisbane descartou os 60 resultados (refeita com a correção, em 04/12: entraram os 60). País novo na prospecção: olhar
  o aviso "de outra cidade" da 1ª busca antes de fazer as outras.
- O conversor de `Path` do Spring rejeita `../algo` num app web (Tomcat): receber `String` e usar
  `Path.of`.
- `env\up` num **comentário Java** vira escape unicode (`\u`) e não compila.
- Todo cliente HTTP novo (Google, Tavily, Exa) precisa ter o base-url apontado para o WireMock nos testes
  (`PlacesMockConfiguration`; no `vitrify-qa`, o `up.ps1`), senão o teste chama o serviço de verdade.
  O `SiteReader` abre qualquer site: nos testes é o `FakeSites`; no `up.ps1`, `open-sites=false`.
- A Tavily simulada precisa devolver 5 resultados ou mais: com menos, o app pergunta de novo.
- Serviço novo de fora só se conhece chamando: a Tavily passou em todos os testes simulados e, na
  primeira pergunta de verdade, não trouxe o site do exemplo. O gabarito para medir já está no banco
  dele: os resultados em que o Maps informa o site.
- **Fuso na Austrália**: todo celular começa com +61 4, então nem o país nem o telefone dizem o fuso, e
  Brisbane e Perth ficaram com o de Sydney (1 e 3 horas adiantado; a Fila abriria cedo demais). Agora vale
  o estado (`shared/i18n/RegionTimeZones`). Os 7 clientes de lá já estão certos no banco.
- Login com rate limit: o `vitrify-qa` usa uma sessão de admin por JVM e roda o teste do 429 por
  último, esperando o Retry-After.
- Vite 8 recusa um 2º dev server do mesmo projeto: o `vitrify-qa` sobe o dele com `--bypass-lock`.
- No `up.ps1`: `Start-Process` com redirecionamento herda o pipe (trava quem lê a saída) e
  `Win32_Process.Create` herda o ambiente do WMI (Playwright não acha o Chromium) — usar
  `Start-Process` sem redirect (ShellExecute) com `cmd /d /s /c "... 1> log 2> err"`.
- `docker compose` com animação de progresso apaga as linhas de cima: usar `--progress plain`.
- Asserções do Playwright esperam só 5 s por padrão; gerar vitrine com Chromium frio leva mais.
- Na shell do assistente, heredoc/`node -e` com aspas simples quebram: escrever o script num
  arquivo e rodar.

---

## 10. Pendências e ideias

- **Fixture real anonimizada do Google** para os testes (HANDOFF §8): exige 1 chamada paga — só com
  o ok dele.
- Mudança para o **notebook** em andamento (instruções no chat anterior: clonar os 3 lado a lado,
  `.env` novo, Chromium/FFmpeg/gitleaks, dump do banco se quiser levar os dados).
- **Verificação na web**: ajustada com respostas reais da Tavily e com o primeiro uso dele (04/12,
  README). Guia novo que passar vai para `search/listing-sites.txt`, mas antes ver **por que** passou:
  o `irishcarwash.ie` passou porque "carwash" junto não estava em `generic-words.txt`. O resumo da
  busca não fica gravado, então para conferir um achado é preciso abrir o endereço.
- **Exa (reserva) medida em 07/12** com 50 perguntas reais (README): 30 certos, 5 para conferir certos,
  nenhum "certo" errado depois de completar `generic-words.txt`. Para medir de novo, o gabarito são os
  resultados em que o Maps informa o site, gastando créditos da Exa, não da Tavily. Palavra de ramo nova
  aparece nos nomes repetida em vários negócios: antes de pôr na lista, ver quais nomes do banco mudam.
- **Geocoding API desligada no projeto dele** (visto no log em 04/12: "This API is not activated on your
  API project"). Sem ela não funcionam a cobertura total nem cidade em português ("Turim"). É ativar no
  Google Cloud e incluir na restrição da chave; 10.000 consultas grátis por mês. Só ele pode fazer.
- **Imagem do primeiro contato no WhatsApp**: vai o PNG da página inteira no celular (780 px de largura
  por até 14.000 de altura). O WhatsApp costuma reduzir imagem grande, e ela pode chegar ilegível. Falta
  ele abrir uma conversa já enviada e conferir; se estiver ruim, a ideia é mandar só as primeiras telas.
- **Apagar um resultado antigo registrado errado**: desde 22/12 dá para desfazer até 24 h depois (tela
  "Respostas"). Passou disso, só registrando outro por cima, e um "amostra aceita" errado continua contando
  como aceite nos relatórios.
- Comparar no relatório o primeiro contato só texto com o que leva imagem, depois de umas dezenas
  de envios de cada.
- **Achados do lote 3 de prospecção (05/12, autônomos em Portugal, Irlanda e Reino Unido):**
  - Corrigido: horário "aberto 24 h" do Google aparecia na vitrine como "00:00–23:59" em todos os dias;
    agora sai "Aberto 24 horas" no idioma do cliente (rótulo `open24h`).
  - Corrigido: quando o "site" do Google era um link `wa.me`/`api.whatsapp.com`, a importação punha no campo
    Site e a vitrine mostrava "wa.me" como site. Agora fica vazio (o WhatsApp já é o botão principal).
  - Não mudei: o Geocoding recusado (API desligada) entrou no contador do mês. É de propósito: a cota reserva
    a chamada antes de ir ao Google, então conta até as que falham. Erra para o lado seguro.
  - Feito em 18/12: o Google (Places API) e a verificação na web não achavam o `sauer.pt`, que a página do Maps
    mostra como site. Agora o app tenta os endereços óbvios pelo nome, e ele aparece como certo.
  - Ideia: o site que o Google tem às vezes está fora do ar (503) ou é domínio estacionado da Hostinger. A
    verificação na web poderia abrir o site e marcar isso; para nós é argumento de venda, não motivo de descarte.
  - Ideia (decisão dele): advogados e dentistas têm regras de publicidade (Ordem dos Advogados; ERS, DL 238/2015).
    Desliguei a nota do Google na mão nos 7 do lote; poderia vir desligada na importação dessas categorias.
  - Ideia: campo de link de marcação (agenda do Google, Calendly) para o botão da vitrine. O Marcio tem um.
  - Ideia: nome do Maps com palavras-chave ("Norte Eléctri Instalações Elétricas - Eletricista") ocupa 4 linhas
    no topo. Encurtei na mão; o cadastro poderia avisar quando o nome é longo ou tem " - ".
- **Achados do lote Polônia (06/12, eletricistas, encanadores, oficinas e unhas em Cracóvia, Varsóvia e Wrocław):**
  - Corrigido: quem fecha à meia-noite aparecia como "07:00–00:00"; agora sai "07:00–24:00".
  - Feito (ele pediu): cadastro tem "Atende no endereço do cliente" (`client.serves_at_customer`, V26). Marcado,
    o cartão da cidade diz "vamos até você" (`hlComeToYouText`, ex.: "Dojeżdżamy do klienta") em vez de "venha
    nos visitar", e a vitrine esconde ambiente, acessibilidade, estacionamento e o link "Como chegar" (o endereço
    continua no contato: passa confiança). Vem marcado quando o Google diz
    `pureServiceAreaBusiness` (campo Pro, já pago junto com os detalhes: não muda o preço) ou, sem isso, pelo
    ramo (eletricista e encanador, o mesmo critério do ícone). O Google só marca quem esconde o endereço; os 14
    da Polônia mostram endereço, por isso o ramo. A V26 marcou os 14 eletricistas e encanadores que já existiam.
    Vitrines geradas antes continuam como estavam até gerar nova versão.
  - Ideia: no PNG de celular o botão flutuante do WhatsApp fica no fim da primeira tela e às vezes cobre texto de
    um cartão (Bahar Beauty Studio: "Karty debetowe"). Na tela do celular ele flutua e o cliente rola; na imagem
    estática parece um defeito. A captura poderia esconder o botão flutuante (o botão grande do topo continua).
  - Ideia: a comodidade "Toaleta" (RESTROOM) aparece sob o título "Atmosfera"; ficaria melhor em outro grupo.
  - A verificação na web confunde "Pogotowie" (emergência) com o SAMU de Cracóvia (kpr.med.pl) e sugere o site
    de outro eletricista com nome genérico ("Elektryk Kraków"). Como é "sem certeza", não entrou no cadastro.
    Desde 07/12 "pogotowie", "elektryczne" e outras formas polonesas estão em `generic-words.txt`.
- **Achado do lote de 23/12 (os 15 "sem horário no Google"):**
  - Corrigido: quem abre 24 horas e fecha um dia por semana aparecia na busca como "sem horário". O Google manda
    esses dias num período só (segunda 00:00 a domingo 00:00), e a leitura descartava o que abre e fecha na mesma
    hora. Agora cada dia fica com o seu pedaço (`SearchWriter.openingHours`, `GoogleHoursTest`). A mensagem não
    errava: ao importar, o app olha se o Google mandou algum horário. Resultados de buscas antigas continuam com o
    selo até uma busca nova ou os 30 dias de retenção.
- Depois de mudar código do backend, o servidor de desenvolvimento dele precisa reiniciar
  (Flyway aplica migrações novas sozinho).

---

## 11. Mapa rápido do código

**Backend** (`com.joao.vitrify`): `auth` (login, CSRF, rate limit) · `client` (cadastro, foto,
tema, `Amenity`, `AmenityController`) · `showcase` (vitrines, `render/` com templates e rótulos,
`video/`) · `outreach` (telefone, templates de mensagem, `contact/` trava do primeiro contato,
`queue/` Fila do dia, não contatar) · `proposal` (níveis, preços por país, proposta) · `search` (busca, `places/` cliente do Google, `grid/`
grade + Geocoding, `web/` verificação na web, `quota/MapsQuota`, `CityMatch`, `SearchImporter`) · `outcome` (resultado,
funil, "sem resposta") · `report` (relatórios, CSV) · `settings` · `shared` (erros, storage,
relógio). Migrações em `src/main/resources/db/migration` (V1–V35).

**Frontend** (`src/`): `pages/` (uma por rota: `/`, `/buscas`, `/buscas/:id`, `/clientes`,
`/clientes/:id` + `/vitrines` `/contato` `/historico`, `/fila`, `/respostas`, `/relatorios`, `/configuracoes`),
`api/` (chamadas tipadas), `clients/form/` (formulário do cliente, comodidades, colar lista),
`search/`, `queue/`, `contact/`, `proposal/`, `outcome/`, `report/`, `settings/`.

**vitrify-qa**: `qa-support` (config, sessão com CSRF, `FakeGoogle`), `api-restassured` (AUTH,
CLI, VIT, BUS, FIL, RES/REL), `e2e-playwright` (jornada completa e login), `env/` (up/down).
