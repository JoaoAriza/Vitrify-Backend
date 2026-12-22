-- V32 — site fora do ar (pedido do dono em 22/12/2026).
-- De 4.193 resultados com site no Google, 65 têm o link para um domínio que não existe mais. Eles
-- contavam como "tem site" e sumiam da lista; na verdade são quem mais precisa: já tiveram site, e o
-- Google manda quem procura para uma página de erro.
--
-- DEAD = "Site fora do ar" (o DNS diz que o domínio não existe). site_dead guarda o que o DNS disse
-- do link do Google, separado da classificação, que também junta a verificação na web (quem trocou de
-- endereço e já tem site novo volta a ser SITE).
alter table search_result
    add column site_dead boolean not null default false,
    add column site_checked_at timestamptz;
alter table search_result drop constraint search_result_website_kind_check;
alter table search_result add constraint search_result_website_kind_check
    check (website_kind in ('NONE', 'SOCIAL', 'DEAD', 'SITE'));

-- O endereço antigo fica no cadastro, fora do campo "website": aquele vira link na vitrine.
alter table client add column dead_website varchar(2048);

-- O primeiro contato de quem tem o site fora do ar é outro texto: avisa do link quebrado, diz que
-- dá para só tirar o link e pergunta se quer ver o exemplo. Vai só texto, qualquer que seja o jeito em
-- Configurações: ele pergunta se a pessoa quer ver, e com o vídeo junto a pergunta não faria sentido.
-- {{siteAntigo}} = só o domínio ("padaria.com.br"). Nada que mude com o gênero de quem escreve.
alter table message_template drop constraint message_template_purpose_check;
alter table message_template add constraint message_template_purpose_check
    check (purpose in ('AMOSTRA', 'CONVITE', 'AMOSTRA_VIDEO', 'SITE_FORA_DO_AR', 'VIDEO', 'BENEFICIOS_AMOSTRA',
                       'BENEFICIOS_VIDEO', 'PROPOSTA'));

insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'SITE_FORA_DO_AR', 'Primeiro contato: site fora do ar', $$Olá, tudo bem? Aqui é {{meuNome}}, eu faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e reparei que o link do site leva para {{siteAntigo}}, que não abre mais: quem clica encontra um erro.

Se vocês não precisam mais do site, é só tirar o link do perfil do Google. Se quiserem voltar a ter um, já deixei pronto, sem compromisso, um exemplo.

Querem ver? Se não for do interesse, é só avisar que não mando mais mensagens.$$, true),

('pt-PT', 'SITE_FORA_DO_AR', 'Primeiro contato: site fora do ar', $$Olá, bom dia! O meu nome é {{meuNome}} e faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e reparei que o link do site leva a {{siteAntigo}}, que já não abre: quem clica encontra um erro.

Se já não precisam do site, basta retirar o link do perfil do Google. Se quiserem voltar a ter um, preparei, sem compromisso, um exemplo.

Querem ver? Se não tiverem interesse, basta dizer e não volto a escrever.$$, true),

('es', 'SITE_FORA_DO_AR', 'Primeiro contato: site fora do ar', $$¡Hola! ¿Qué tal? Soy {{meuNome}} y hago sitios web para negocios locales.

Vi {{estabelecimento}} en Google Maps y noté que el enlace del sitio web lleva a {{siteAntigo}}, que ya no abre: quien hace clic encuentra un error.

Si ya no necesitan el sitio, basta con quitar el enlace del perfil de Google. Si quieren volver a tener uno, les preparé, sin compromiso, un ejemplo.

¿Quieren verlo? Si no les interesa, me lo dicen y no les vuelvo a escribir.$$, true),

('en', 'SITE_FORA_DO_AR', 'Primeiro contato: site fora do ar', $$Hi, I'm {{meuNome}} and I build websites for local businesses.

I came across {{estabelecimento}} on Google Maps and noticed that the website link goes to {{siteAntigo}}, which no longer opens: anyone who clicks it gets an error.

If you don't need the website any more, you can simply remove the link from your Google profile. If you'd like to have one again, I've put together a free, no-obligation example for you.

Would you like to see it? If you're not interested, just say so and I won't message you again.$$, true),

('fr', 'SITE_FORA_DO_AR', 'Primeiro contato: site fora do ar', $$Bonjour ! Je m'appelle {{meuNome}} et je crée des sites web pour les commerces de proximité.

J'ai vu {{estabelecimento}} sur Google Maps et j'ai remarqué que le lien du site mène à {{siteAntigo}}, qui ne s'ouvre plus : les personnes qui cliquent tombent sur une erreur.

Si vous n'avez plus besoin du site, il suffit de retirer le lien de votre fiche Google. Si vous souhaitez en avoir un à nouveau, je vous ai préparé, sans engagement, un exemple.

Voulez-vous le voir ? Si cela ne vous intéresse pas, dites-le-moi et je ne vous écrirai plus.$$, true),

('de', 'SITE_FORA_DO_AR', 'Primeiro contato: site fora do ar', $$Guten Tag! Mein Name ist {{meuNome}} und ich erstelle Websites für lokale Unternehmen.

Ich habe {{estabelecimento}} auf Google Maps gesehen und bemerkt, dass der Website-Link zu {{siteAntigo}} führt. Diese Seite lässt sich nicht mehr öffnen: Wer darauf klickt, sieht nur eine Fehlermeldung.

Wenn Sie die Website nicht mehr brauchen, können Sie den Link einfach aus Ihrem Google-Profil entfernen. Wenn Sie wieder eine haben möchten, habe ich Ihnen unverbindlich ein Beispiel vorbereitet.

Möchten Sie es sehen? Wenn Sie kein Interesse haben, genügt eine kurze Nachricht und ich schreibe Ihnen nicht mehr.$$, true),

('it', 'SITE_FORA_DO_AR', 'Primeiro contato: site fora do ar', $$Buongiorno! Mi chiamo {{meuNome}} e realizzo siti web per attività locali.

Ho visto {{estabelecimento}} su Google Maps e ho notato che il link del sito porta a {{siteAntigo}}, che non si apre più: chi clicca trova un errore.

Se il sito non vi serve più, basta togliere il link dal profilo Google. Se invece volete riaverne uno, vi ho preparato, senza impegno, un esempio.

Volete vederlo? Se non vi interessa, basta dirmelo e non vi scriverò più.$$, true),

('pl', 'SITE_FORA_DO_AR', 'Primeiro contato: site fora do ar', $$Dzień dobry! Nazywam się {{meuNome}} i tworzę strony internetowe dla lokalnych firm.

W profilu {{estabelecimento}} w Mapach Google link do strony prowadzi do {{siteAntigo}}, a ta strona już się nie otwiera: po kliknięciu pojawia się błąd.

Jeśli strona nie jest już potrzebna, wystarczy usunąć link z profilu Google. Jeśli chcieliby Państwo znów ją mieć, mam dla Państwa gotowy przykład — bezpłatny i niezobowiązujący.

Czy chcą go Państwo zobaczyć? Jeśli to Państwa nie interesuje, proszę dać znać, a nie będę więcej pisać.$$, true);
