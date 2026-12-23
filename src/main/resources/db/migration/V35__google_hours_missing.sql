-- V35 — ficha do Google sem horário (pedido do dono em 22/12/2026).
-- De 6.434 resultados guardados, 370 não têm horário na ficha; 53 deles são bem avaliados, com telefone,
-- sem site e ainda não importados. É outro motivo concreto para escrever: avisa de algo que a pessoa
-- arruma de graça, em vez de começar oferecendo um site.
--
-- O horário que falta é o da ficha do Google, não o do cadastro: dá para eu preencher o do cadastro (vai
-- para a vitrine) e a ficha continuar sem. Só quem for importado daqui para a frente é marcado sozinho.
alter table client add column google_hours_missing boolean not null default false;

-- O texto próprio, como o do site fora do ar (V32): só texto, qualquer que seja o jeito em Configurações.
-- Nada que mude com o gênero de quem escreve, e sem prometer que é rápido (quem nunca confirmou o perfil
-- no Google precisa confirmar antes).
alter table message_template drop constraint message_template_purpose_check;
alter table message_template add constraint message_template_purpose_check
    check (purpose in ('AMOSTRA', 'CONVITE', 'AMOSTRA_VIDEO', 'SITE_FORA_DO_AR', 'SEM_HORARIO', 'VIDEO',
                       'BENEFICIOS_AMOSTRA', 'BENEFICIOS_VIDEO', 'PROPOSTA'));

insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'SEM_HORARIO', 'Primeiro contato: ficha sem horário', $$Olá, tudo bem? Aqui é {{meuNome}}, eu faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e reparei que a ficha não mostra o horário de funcionamento: quem procura vocês não sabe quando pode ir ou ligar.

Dá para colocar o horário de graça, no perfil do Google. Se quiserem ter também um site, já deixei pronto, sem compromisso, um exemplo.

Querem ver? Se não for do interesse, é só avisar que não mando mais mensagens.$$, true),

('pt-PT', 'SEM_HORARIO', 'Primeiro contato: ficha sem horário', $$Olá, bom dia! O meu nome é {{meuNome}} e faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e reparei que a ficha não mostra o horário de funcionamento: quem vos procura não sabe quando pode ir ou ligar.

O horário pode ser acrescentado gratuitamente no perfil do Google. Se quiserem ter também um site, preparei, sem compromisso, um exemplo.

Querem ver? Se não tiverem interesse, basta dizer e não volto a escrever.$$, true),

('es', 'SEM_HORARIO', 'Primeiro contato: ficha sem horário', $$¡Hola! ¿Qué tal? Soy {{meuNome}} y hago sitios web para negocios locales.

Vi {{estabelecimento}} en Google Maps y noté que la ficha no muestra el horario de atención: quien los busca no sabe cuándo puede ir o llamar.

El horario se puede agregar gratis en el perfil de Google. Si además quieren tener un sitio web, les preparé, sin compromiso, un ejemplo.

¿Quieren verlo? Si no les interesa, me lo dicen y no les vuelvo a escribir.$$, true),

('en', 'SEM_HORARIO', 'Primeiro contato: ficha sem horário', $$Hi, I'm {{meuNome}} and I build websites for local businesses.

I came across {{estabelecimento}} on Google Maps and noticed that the listing doesn't show any opening hours, so people looking for you can't tell when to visit or call.

You can add them for free in your Google profile. If you'd also like to have a website, I've put together a free, no-obligation example for you.

Would you like to see it? If you're not interested, just say so and I won't message you again.$$, true),

('fr', 'SEM_HORARIO', 'Primeiro contato: ficha sem horário', $$Bonjour ! Je m'appelle {{meuNome}} et je crée des sites web pour les commerces de proximité.

J'ai vu {{estabelecimento}} sur Google Maps et j'ai remarqué que la fiche n'affiche pas d'horaires : les personnes qui vous cherchent ne savent pas quand venir ou appeler.

Vous pouvez les ajouter gratuitement sur votre fiche Google. Si vous souhaitez aussi avoir un site web, je vous ai préparé, sans engagement, un exemple.

Voulez-vous le voir ? Si cela ne vous intéresse pas, dites-le-moi et je ne vous écrirai plus.$$, true),

('de', 'SEM_HORARIO', 'Primeiro contato: ficha sem horário', $$Guten Tag! Mein Name ist {{meuNome}} und ich erstelle Websites für lokale Unternehmen.

Ich habe {{estabelecimento}} auf Google Maps gesehen und bemerkt, dass dort keine Öffnungszeiten stehen: Wer Sie sucht, weiß nicht, wann man vorbeikommen oder anrufen kann.

Die Zeiten können Sie kostenlos in Ihrem Google-Profil eintragen. Wenn Sie auch eine Website haben möchten, habe ich Ihnen unverbindlich ein Beispiel vorbereitet.

Möchten Sie es sehen? Wenn Sie kein Interesse haben, genügt eine kurze Nachricht und ich schreibe Ihnen nicht mehr.$$, true),

('it', 'SEM_HORARIO', 'Primeiro contato: ficha sem horário', $$Buongiorno! Mi chiamo {{meuNome}} e realizzo siti web per attività locali.

Ho visto {{estabelecimento}} su Google Maps e ho notato che la scheda non mostra gli orari di apertura: chi vi cerca non sa quando può venire o chiamare.

Potete aggiungerli gratis dal profilo Google. Se volete avere anche un sito, vi ho preparato, senza impegno, un esempio.

Volete vederlo? Se non vi interessa, basta dirmelo e non vi scriverò più.$$, true),

('pl', 'SEM_HORARIO', 'Primeiro contato: ficha sem horário', $$Dzień dobry! Nazywam się {{meuNome}} i tworzę strony internetowe dla lokalnych firm.

W profilu {{estabelecimento}} w Mapach Google nie ma godzin otwarcia: kto Państwa szuka, nie wie, kiedy może przyjść lub zadzwonić.

Godziny można dodać bezpłatnie w profilu Google. Jeśli chcieliby Państwo mieć także stronę internetową, mam dla Państwa gotowy przykład — bezpłatny i niezobowiązujący.

Czy chcą go Państwo zobaczyć? Jeśli to Państwa nie interesuje, proszę dać znać, a nie będę więcej pisać.$$, true);
