-- V29 — primeiro contato com o vídeo (teste pedido pelo dono em 09/12/2026).
-- A imagem do site inteiro no celular (780 × ~7.800 px) chega no WhatsApp como uma tira fina e
-- ilegível, e dos 96 primeiros contatos com ela só 5 responderam. O teste: mandar já de primeira o
-- vídeo curto (o envio.mp4, vertical, do tamanho da tela do celular), que o WhatsApp mostra inteiro.
--
-- O jeito do primeiro contato deixa de ser sim/não ("só texto") e vira um de três, escolhido em
-- Configurações: IMAGEM (texto + imagem, continua o padrão), TEXTO (só texto, pede para mandar o
-- vídeo) e VIDEO (texto + vídeo). Cada envio guarda o jeito que usou, para o relatório comparar os
-- três; os envios antigos ficam com o que foram (text_only → TEXTO, senão IMAGEM).
--
-- Texto novo (AMOSTRA_VIDEO) nos 8 idiomas, na estrutura da V27: quem sou; o modelo pronto, sem
-- compromisso, e o vídeo dele; o aviso de que é só uma amostra e dá para personalizar; uma pergunta
-- só, aberta e fácil de responder ("o que acharam?"), com o convite para responder quem tiver
-- interesse; a saída educada. Nada que mude com o gênero de quem escreve (pl sem verbo no passado
-- na primeira pessoa). A frase de benefícios depois do vídeo é a mesma da imagem
-- (BENEFICIOS_AMOSTRA): entre os dois jeitos, só a mídia muda.

alter table app_settings
    add column first_contact_mode varchar(10) not null default 'IMAGEM',
    add constraint app_settings_first_contact_mode_check
        check (first_contact_mode in ('IMAGEM', 'TEXTO', 'VIDEO'));
update app_settings set first_contact_mode = 'TEXTO' where first_contact_text_only;
alter table app_settings drop column first_contact_text_only;

alter table contact_attempt add column first_contact_mode varchar(10);
update contact_attempt
set first_contact_mode = case when text_only then 'TEXTO' else 'IMAGEM' end
where kind = 'AMOSTRA';
alter table contact_attempt drop constraint contact_attempt_text_only_check;
alter table contact_attempt drop column text_only;
-- Todo primeiro contato tem o jeito; os outros envios, não.
alter table contact_attempt add constraint contact_attempt_first_contact_mode_check
    check ((kind = 'AMOSTRA') = (first_contact_mode is not null)
           and (first_contact_mode is null or first_contact_mode in ('IMAGEM', 'TEXTO', 'VIDEO')));

alter table message_template drop constraint message_template_purpose_check;
alter table message_template add constraint message_template_purpose_check
    check (purpose in ('AMOSTRA', 'CONVITE', 'AMOSTRA_VIDEO', 'VIDEO', 'BENEFICIOS_AMOSTRA', 'BENEFICIOS_VIDEO',
                       'PROPOSTA'));

insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'AMOSTRA_VIDEO', 'Primeiro contato com vídeo', $$Olá, tudo bem? Aqui é {{meuNome}}, eu faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e já deixei pronto, sem compromisso, um modelo de site para vocês. Segue um vídeo curto mostrando como ele fica no celular.

É só uma amostra: montei com as informações públicas de vocês, e os textos são provisórios. Se quiserem personalizar, é só me mandar fotos, logo, textos, serviços e preços, que eu deixo o site com a cara de vocês.

O que acharam? Se tiverem interesse, me respondam que eu explico como funciona. Se não for do interesse, é só avisar que não mando mais mensagens.$$, true),

('pt-PT', 'AMOSTRA_VIDEO', 'Primeiro contato com vídeo', $$Olá, tudo bem? O meu nome é {{meuNome}} e faço sites para negócios locais.

Vi {{estabelecimento}} no Google Maps e deixei pronto, sem compromisso, um modelo de site para vocês. Segue um vídeo curto de como fica no telemóvel.

É apenas uma amostra, feita com as vossas informações públicas, e os textos são provisórios. Se quiserem personalizá-lo, basta enviarem-me fotografias, logótipo, textos, serviços e preços, e eu deixo o site à vossa medida.

O que acharam? Se tiverem interesse, respondam-me e explico como funciona. Se não tiverem interesse, basta dizer e não volto a escrever.$$, true),

('es', 'AMOSTRA_VIDEO', 'Primeiro contato com vídeo', $$¡Hola! ¿Qué tal? Soy {{meuNome}} y hago sitios web para negocios locales.

Vi {{estabelecimento}} en Google Maps y les dejé preparado, sin compromiso, un modelo de sitio web. Les envío un video corto de cómo se ve en el teléfono.

Es solo una muestra, hecha con la información pública del negocio, y los textos son provisionales. Si quieren personalizarlo, solo envíenme fotos, logo, textos, servicios y precios, y lo dejo a su medida.

¿Qué les parece? Si les interesa, respóndanme y les explico cómo funciona. Si no les interesa, me lo dicen y no les vuelvo a escribir.$$, true),

('en', 'AMOSTRA_VIDEO', 'Primeiro contato com vídeo', $$Hi, I'm {{meuNome}} and I build websites for local businesses.

I came across {{estabelecimento}} on Google Maps and put together a free, no-obligation website mock-up for you. Here's a short video of how it looks on a phone.

It's just a sample, built from your public details, and the wording is only a draft. If you'd like to make it your own, just send me photos, your logo, any text, services and prices, and I'll adapt the site to you.

What do you think? If you're interested, just reply and I'll explain how it works. If not, just say so and I won't message you again.$$, true),

('fr', 'AMOSTRA_VIDEO', 'Primeiro contato com vídeo', $$Bonjour ! Je m'appelle {{meuNome}} et je crée des sites web pour les commerces de proximité.

J'ai vu {{estabelecimento}} sur Google Maps et je vous ai préparé, sans engagement, un modèle de site. Voici une courte vidéo de son rendu sur un téléphone.

Ce n'est qu'un exemple, réalisé à partir de vos informations publiques, et les textes sont provisoires. Pour le personnaliser, il suffit de m'envoyer des photos, votre logo, des textes, vos services et vos tarifs : j'adapte le site à votre image.

Qu'en pensez-vous ? Si cela vous intéresse, répondez-moi et je vous explique comment cela fonctionne. Sinon, dites-le-moi et je ne vous écrirai plus.$$, true),

('de', 'AMOSTRA_VIDEO', 'Primeiro contato com vídeo', $$Guten Tag! Mein Name ist {{meuNome}} und ich erstelle Websites für lokale Unternehmen.

Ich habe {{estabelecimento}} auf Google Maps gesehen und Ihnen unverbindlich einen Website-Entwurf vorbereitet. Im kurzen Video sehen Sie, wie er auf dem Handy aussieht.

Es ist nur ein Beispiel auf Grundlage Ihrer öffentlichen Angaben, die Texte sind vorläufig. Wenn Sie ihn individuell gestalten möchten, schicken Sie mir einfach Fotos, Ihr Logo, Texte, Leistungen und Preise – dann passe ich die Website ganz an Sie an.

Wie gefällt er Ihnen? Bei Interesse antworten Sie einfach, dann erkläre ich Ihnen, wie es funktioniert. Wenn nicht, genügt eine kurze Nachricht und ich schreibe Ihnen nicht mehr.$$, true),

('it', 'AMOSTRA_VIDEO', 'Primeiro contato com vídeo', $$Buongiorno! Mi chiamo {{meuNome}} e realizzo siti web per attività locali.

Ho visto {{estabelecimento}} su Google Maps e vi ho preparato, senza impegno, un modello di sito. Nel breve video vedete come appare sullo smartphone.

È solo un esempio, fatto con le vostre informazioni pubbliche, e i testi sono provvisori. Se volete personalizzarlo, basta mandarmi foto, logo, testi, servizi e prezzi: adatto il sito alla vostra attività.

Cosa ne pensate? Se vi interessa, rispondetemi e vi spiego come funziona. Se non vi interessa, basta dirmelo e non vi scriverò più.$$, true),

('pl', 'AMOSTRA_VIDEO', 'Primeiro contato com vídeo', $$Dzień dobry! Nazywam się {{meuNome}} i tworzę strony internetowe dla lokalnych firm.

Na podstawie profilu {{estabelecimento}} w Mapach Google mam dla Państwa gotowy projekt strony — bezpłatny i niezobowiązujący. W krótkim filmie widać, jak wygląda na telefonie.

To tylko przykład oparty na publicznych informacjach o Państwa firmie, a teksty są robocze. Jeśli chcą Państwo go spersonalizować, wystarczy przesłać mi zdjęcia, logo, teksty, usługi i ceny — dopasuję stronę do Państwa firmy.

Jak się Państwu podoba? Jeśli są Państwo zainteresowani, proszę odpisać — wyjaśnię, jak to działa. Jeśli nie, proszę dać znać, a nie będę więcej pisać.$$, true);
