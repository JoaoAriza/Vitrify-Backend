-- V27 — primeiro contato novo, nos 8 idiomas (com imagem e só texto), pedido do dono em 06/12:
--   1. quem sou, em uma linha;
--   2. o que já está pronto para o cliente (o modelo do site, sem compromisso);
--   3. aviso de que é só uma amostra, feita com as informações públicas, e que dá para
--      personalizar com fotos, logo, textos, serviços e preços que o cliente mandar;
--   4. uma pergunta só, fácil de responder: posso mandar o vídeo? (o vídeo continua indo só
--      para quem disser que sim, regra 10);
--   5. a saída educada, que o convite só texto já tinha: diminui bloqueio e denúncia no número.
-- Parágrafos curtos, separados por linha em branco: no WhatsApp a mensagem longa em bloco único
-- é a que ninguém lê.
--
-- O texto antigo fica, com "(anterior)" no nome e fora do padrão: dá para voltar em Configurações,
-- e cada envio guarda o template que usou. Só troca o padrão onde o texto do seed nunca foi
-- mexido (updated_at = created_at); quem editou continua com o dele, e o novo entra como opção.
--
-- Gênero de quem escreve: nada que mude com ele (pl sem verbo no passado na primeira pessoa;
-- nada de "obrigado/obrigada", "encantado/a", "ravi(e)").

update message_template
set name = name || ' (anterior)', is_default = false
where purpose in ('AMOSTRA', 'CONVITE')
  and is_default
  and updated_at = created_at
  and name in ('Primeiro contato', 'Primeiro contato só texto');

insert into message_template (locale, purpose, name, body, is_default)
select v.locale, v.purpose, v.name, v.body,
       not exists (select 1 from message_template d
                   where d.locale = v.locale and d.purpose = v.purpose and d.is_default)
from (values
-- ── Com a imagem (AMOSTRA) ───────────────────────────────────────────────
('pt-BR', 'AMOSTRA', 'Primeiro contato', $$Olá, tudo bem? Aqui é {{meuNome}}, eu faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e já deixei pronto, sem compromisso, um modelo de site para vocês. Segue a imagem de como ele fica no celular.

É só uma amostra: montei com as informações públicas de vocês, e os textos são provisórios. Se quiserem personalizar, é só me mandar fotos, logo, textos, serviços e preços, que eu deixo o site com a cara de vocês.

Posso mandar um vídeo curto mostrando o site inteiro? Se não for do interesse, é só avisar que não mando mais mensagens.$$),

('pt-PT', 'AMOSTRA', 'Primeiro contato', $$Olá, tudo bem? O meu nome é {{meuNome}} e faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e deixei pronto, sem compromisso, um modelo de site para vocês. Segue a imagem de como fica no telemóvel.

É apenas uma amostra, feita com as vossas informações públicas, e os textos são provisórios. Se quiserem personalizá-lo, basta enviarem-me fotografias, logótipo, textos, serviços e preços, e eu deixo o site à vossa medida.

Posso enviar um vídeo curto com o site completo? Se não tiverem interesse, basta dizer e não volto a escrever.$$),

('es', 'AMOSTRA', 'Primeiro contato', $$¡Hola! ¿Qué tal? Soy {{meuNome}} y hago sitios web para negocios locales.

Vi {{estabelecimento}} en Google Maps y les dejé preparado, sin compromiso, un modelo de sitio web. Les envío la imagen de cómo se ve en el teléfono.

Es solo una muestra, hecha con la información pública del negocio, y los textos son provisionales. Si quieren personalizarlo, solo envíenme fotos, logo, textos, servicios y precios, y lo dejo a su medida.

¿Les puedo enviar un video corto con el sitio completo? Si no les interesa, me lo dicen y no les vuelvo a escribir.$$),

('en', 'AMOSTRA', 'Primeiro contato', $$Hi, I'm {{meuNome}} and I build websites for local businesses.

I came across {{estabelecimento}} on Google Maps and put together a free, no-obligation website mock-up for you. Here's how it looks on a phone.

It's just a sample, built from your public details, and the wording is only a draft. If you'd like to make it your own, just send me photos, your logo, any text, services and prices, and I'll adapt the site to you.

Can I send you a short video of the full site? If you're not interested, just say so and I won't message you again.$$),

('fr', 'AMOSTRA', 'Primeiro contato', $$Bonjour ! Je m'appelle {{meuNome}} et je crée des sites web pour les commerces de proximité.

J'ai vu {{estabelecimento}} sur Google Maps et je vous ai préparé, sans engagement, un modèle de site. Voici à quoi il ressemble sur un téléphone.

Ce n'est qu'un exemple, réalisé à partir de vos informations publiques, et les textes sont provisoires. Pour le personnaliser, il suffit de m'envoyer des photos, votre logo, des textes, vos services et vos tarifs : j'adapte le site à votre image.

Puis-je vous envoyer une courte vidéo du site complet ? Si cela ne vous intéresse pas, dites-le-moi et je ne vous écrirai plus.$$),

('de', 'AMOSTRA', 'Primeiro contato', $$Guten Tag! Mein Name ist {{meuNome}} und ich erstelle Websites für lokale Unternehmen.

Ich habe {{estabelecimento}} auf Google Maps gesehen und Ihnen unverbindlich einen Website-Entwurf vorbereitet. Im Bild sehen Sie, wie er auf dem Handy aussieht.

Es ist nur ein Beispiel auf Grundlage Ihrer öffentlichen Angaben, die Texte sind vorläufig. Wenn Sie ihn individuell gestalten möchten, schicken Sie mir einfach Fotos, Ihr Logo, Texte, Leistungen und Preise – dann passe ich die Website ganz an Sie an.

Darf ich Ihnen ein kurzes Video der ganzen Website schicken? Wenn Sie kein Interesse haben, genügt eine kurze Nachricht und ich schreibe Ihnen nicht mehr.$$),

('it', 'AMOSTRA', 'Primeiro contato', $$Buongiorno! Mi chiamo {{meuNome}} e realizzo siti web per attività locali.

Ho visto {{estabelecimento}} su Google Maps e vi ho preparato, senza impegno, un modello di sito. Nell'immagine vedete come appare sullo smartphone.

È solo un esempio, fatto con le vostre informazioni pubbliche, e i testi sono provvisori. Se volete personalizzarlo, basta mandarmi foto, logo, testi, servizi e prezzi: adatto il sito alla vostra attività.

Posso mandarvi un breve video del sito completo? Se non vi interessa, basta dirmelo e non vi scriverò più.$$),

('pl', 'AMOSTRA', 'Primeiro contato', $$Dzień dobry! Nazywam się {{meuNome}} i tworzę strony internetowe dla lokalnych firm.

Na podstawie profilu {{estabelecimento}} w Mapach Google mam dla Państwa gotowy projekt strony — bezpłatny i niezobowiązujący. Na obrazku widać, jak wygląda na telefonie.

To tylko przykład oparty na publicznych informacjach o Państwa firmie, a teksty są robocze. Jeśli chcą Państwo go spersonalizować, wystarczy przesłać mi zdjęcia, logo, teksty, usługi i ceny — dopasuję stronę do Państwa firmy.

Czy mogę przesłać krótki film z całą stroną? Jeśli to Państwa nie interesuje, proszę dać znać, a nie będę więcej pisać.$$),

-- ── Só texto (CONVITE): o cliente ainda não viu nada, então sem "imagem" ──
('pt-BR', 'CONVITE', 'Primeiro contato só texto', $$Olá, tudo bem? Aqui é {{meuNome}}, eu faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e já deixei pronto, sem compromisso, um modelo de site para vocês.

É só uma amostra, feita com as informações públicas de vocês. Se quiserem personalizar, é só me mandar fotos, logo, textos, serviços e preços, que eu deixo o site com a cara de vocês.

Posso mandar um vídeo curto mostrando como ficou? Se não for do interesse, é só avisar que não mando mais mensagens.$$),

('pt-PT', 'CONVITE', 'Primeiro contato só texto', $$Olá, tudo bem? O meu nome é {{meuNome}} e faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e deixei pronto, sem compromisso, um modelo de site para vocês.

É apenas uma amostra, feita com as vossas informações públicas. Se quiserem personalizá-lo, basta enviarem-me fotografias, logótipo, textos, serviços e preços, e eu deixo o site à vossa medida.

Posso enviar um vídeo curto para verem como ficou? Se não tiverem interesse, basta dizer e não volto a escrever.$$),

('es', 'CONVITE', 'Primeiro contato só texto', $$¡Hola! ¿Qué tal? Soy {{meuNome}} y hago sitios web para negocios locales.

Vi {{estabelecimento}} en Google Maps y les dejé preparado, sin compromiso, un modelo de sitio web.

Es solo una muestra, hecha con la información pública del negocio. Si quieren personalizarlo, solo envíenme fotos, logo, textos, servicios y precios, y lo dejo a su medida.

¿Les puedo enviar un video corto para que vean cómo quedó? Si no les interesa, me lo dicen y no les vuelvo a escribir.$$),

('en', 'CONVITE', 'Primeiro contato só texto', $$Hi, I'm {{meuNome}} and I build websites for local businesses.

I came across {{estabelecimento}} on Google Maps and put together a free, no-obligation website mock-up for you.

It's just a sample, built from your public details. If you'd like to make it your own, just send me photos, your logo, any text, services and prices, and I'll adapt the site to you.

Can I send you a short video of how it looks? If you're not interested, just say so and I won't message you again.$$),

('fr', 'CONVITE', 'Primeiro contato só texto', $$Bonjour ! Je m'appelle {{meuNome}} et je crée des sites web pour les commerces de proximité.

J'ai vu {{estabelecimento}} sur Google Maps et je vous ai préparé, sans engagement, un modèle de site.

Ce n'est qu'un exemple, réalisé à partir de vos informations publiques. Pour le personnaliser, il suffit de m'envoyer des photos, votre logo, des textes, vos services et vos tarifs : j'adapte le site à votre image.

Puis-je vous envoyer une courte vidéo pour vous le montrer ? Si cela ne vous intéresse pas, dites-le-moi et je ne vous écrirai plus.$$),

('de', 'CONVITE', 'Primeiro contato só texto', $$Guten Tag! Mein Name ist {{meuNome}} und ich erstelle Websites für lokale Unternehmen.

Ich habe {{estabelecimento}} auf Google Maps gesehen und Ihnen unverbindlich einen Website-Entwurf vorbereitet.

Es ist nur ein Beispiel auf Grundlage Ihrer öffentlichen Angaben. Wenn Sie ihn individuell gestalten möchten, schicken Sie mir einfach Fotos, Ihr Logo, Texte, Leistungen und Preise – dann passe ich die Website ganz an Sie an.

Darf ich Ihnen ein kurzes Video davon schicken? Wenn Sie kein Interesse haben, genügt eine kurze Nachricht und ich schreibe Ihnen nicht mehr.$$),

('it', 'CONVITE', 'Primeiro contato só texto', $$Buongiorno! Mi chiamo {{meuNome}} e realizzo siti web per attività locali.

Ho visto {{estabelecimento}} su Google Maps e vi ho preparato, senza impegno, un modello di sito.

È solo un esempio, fatto con le vostre informazioni pubbliche. Se volete personalizzarlo, basta mandarmi foto, logo, testi, servizi e prezzi: adatto il sito alla vostra attività.

Posso mandarvi un breve video per mostrarvelo? Se non vi interessa, basta dirmelo e non vi scriverò più.$$),

('pl', 'CONVITE', 'Primeiro contato só texto', $$Dzień dobry! Nazywam się {{meuNome}} i tworzę strony internetowe dla lokalnych firm.

Na podstawie profilu {{estabelecimento}} w Mapach Google mam dla Państwa gotowy projekt strony — bezpłatny i niezobowiązujący.

To tylko przykład oparty na publicznych informacjach o Państwa firmie. Jeśli chcą Państwo go spersonalizować, wystarczy przesłać mi zdjęcia, logo, teksty, usługi i ceny — dopasuję stronę do Państwa firmy.

Czy mogę przesłać krótki film z podglądem? Jeśli to Państwa nie interesuje, proszę dać znać, a nie będę więcej pisać.$$)
) as v(locale, purpose, name, body);
