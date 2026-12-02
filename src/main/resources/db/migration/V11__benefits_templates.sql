-- V11 — frase de benefícios depois da mídia, em templates separados:
--   BENEFICIOS_AMOSTRA: curta, depois da imagem do primeiro contato (quem ainda não te conhece:
--                       quanto menor, menos cara de spam);
--   BENEFICIOS_VIDEO:   completa, depois do vídeo (o cliente já aceitou a amostra).
-- Não entram no limite diário nem bloqueiam nada: sem template, só não há frase para copiar.
-- O envio guarda a frase preparada (contact_attempt.follow_up_message) para o histórico.
--
-- Sem promessa exagerada ("mais chances de ser encontrado", não "mais clientes").
-- pl: sem verbo no passado (muda com o gênero de quem fala) e sem o nome do estabelecimento
-- em caso oblíquo (nome não declina).

alter table message_template drop constraint message_template_purpose_check;
alter table message_template alter column purpose type varchar(20);
alter table message_template add constraint message_template_purpose_check
    check (purpose in ('AMOSTRA', 'VIDEO', 'BENEFICIOS_AMOSTRA', 'BENEFICIOS_VIDEO'));

alter table contact_attempt add column follow_up_message text;

-- ── Depois da imagem do primeiro contato (curta) ──────────────────────────
insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'BENEFICIOS_AMOSTRA', 'Benefícios após a imagem', $$Um site próprio ajuda {{estabelecimento}} a ser encontrado no Google, passa mais confiança para quem ainda não conhece vocês e leva o cliente direto para o WhatsApp — a qualquer hora, sem depender só das redes sociais.$$, true),

('pt-PT', 'BENEFICIOS_AMOSTRA', 'Benefícios após a imagem', $$Um site próprio ajuda {{estabelecimento}} a ser encontrado no Google, transmite mais confiança a quem ainda não vos conhece e leva o cliente diretamente para o WhatsApp — a qualquer hora, sem depender apenas das redes sociais.$$, true),

('es', 'BENEFICIOS_AMOSTRA', 'Benefícios após a imagem', $$Un sitio web propio ayuda a que {{estabelecimento}} aparezca en Google, da más confianza a quien todavía no los conoce y lleva al cliente directo a WhatsApp, a cualquier hora y sin depender solo de las redes sociales.$$, true),

('en', 'BENEFICIOS_AMOSTRA', 'Benefícios após a imagem', $$Having your own website helps people find {{estabelecimento}} on Google, builds trust with customers who don't know you yet and sends them straight to WhatsApp — any time of day, without relying only on social media.$$, true),

('fr', 'BENEFICIOS_AMOSTRA', 'Benefícios após a imagem', $$Un site à vous aide {{estabelecimento}} à être trouvé sur Google, rassure les clients qui ne vous connaissent pas encore et les amène directement sur WhatsApp — à toute heure, sans dépendre uniquement des réseaux sociaux.$$, true),

('de', 'BENEFICIOS_AMOSTRA', 'Benefícios após a imagem', $$Mit einer eigenen Website wird {{estabelecimento}} bei Google leichter gefunden, wirkt vertrauenswürdiger auf neue Kunden und bringt sie direkt zu WhatsApp – rund um die Uhr, ohne nur von sozialen Netzwerken abhängig zu sein.$$, true),

('it', 'BENEFICIOS_AMOSTRA', 'Benefícios após a imagem', $$Un sito tutto vostro aiuta {{estabelecimento}} a farsi trovare su Google, dà più fiducia a chi non vi conosce ancora e porta il cliente direttamente su WhatsApp — a qualsiasi ora, senza dipendere solo dai social.$$, true),

('pl', 'BENEFICIOS_AMOSTRA', 'Benefícios após a imagem', $$Własna strona internetowa pomaga klientom znaleźć Państwa w Google, buduje zaufanie u osób, które jeszcze Państwa nie znają, i prowadzi je prosto na WhatsApp — o każdej porze, bez polegania wyłącznie na mediach społecznościowych.$$, true);

-- ── Depois do vídeo (completa) ────────────────────────────────────────────
insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'BENEFICIOS_VIDEO', 'Benefícios após o vídeo', $$O que o site traz para {{estabelecimento}}:
• Mais chances de ser encontrado no Google e no Maps por quem procura o que vocês oferecem
• Confiança: endereço, horário, serviços, fotos e a nota no Google num só lugar
• Contato direto pelo WhatsApp com um clique, a qualquer hora
• Feito para o celular, onde a maioria das pessoas pesquisa
• Um endereço que é de vocês, sem depender do alcance das redes sociais
Se fizer sentido, preparo a versão final com as fotos e as informações de vocês. Posso seguir?$$, true),

('pt-PT', 'BENEFICIOS_VIDEO', 'Benefícios após o vídeo', $$O que o site traz para {{estabelecimento}}:
• Mais hipóteses de ser encontrado no Google e no Maps por quem procura o que oferecem
• Confiança: morada, horário, serviços, fotografias e a classificação no Google num só lugar
• Contacto direto pelo WhatsApp com um clique, a qualquer hora
• Pensado para o telemóvel, onde a maioria das pessoas pesquisa
• Um endereço que é vosso, sem depender do alcance das redes sociais
Se fizer sentido, preparo a versão final com as vossas fotografias e informações. Posso avançar?$$, true),

('es', 'BENEFICIOS_VIDEO', 'Benefícios após o vídeo', $$Lo que el sitio web aporta a {{estabelecimento}}:
• Más posibilidades de aparecer en Google y Maps cuando alguien busca lo que ofrecen
• Confianza: dirección, horario, servicios, fotos y la calificación de Google en un solo lugar
• Contacto directo por WhatsApp con un clic, a cualquier hora
• Pensado para el teléfono, donde la mayoría de la gente busca
• Una dirección propia, sin depender del alcance de las redes sociales
Si les parece bien, preparo la versión final con sus fotos e información. ¿Seguimos?$$, true),

('en', 'BENEFICIOS_VIDEO', 'Benefícios após o vídeo', $$What the website brings to {{estabelecimento}}:
• A better chance of being found on Google and Maps by people looking for what you offer
• Trust: address, opening hours, services, photos and your Google rating in one place
• Direct contact on WhatsApp in one tap, any time
• Built for phones, where most people search
• An address of your own, without depending on social media reach
If you like it, I'll prepare the final version with your photos and details. Shall I go ahead?$$, true),

('fr', 'BENEFICIOS_VIDEO', 'Benefícios após o vídeo', $$Ce que le site apporte à {{estabelecimento}} :
• Plus de chances d'être trouvé sur Google et Maps par ceux qui cherchent ce que vous proposez
• De la confiance : adresse, horaires, services, photos et votre note Google au même endroit
• Un contact direct sur WhatsApp en un clic, à toute heure
• Pensé pour le mobile, là où la plupart des gens cherchent
• Une adresse à vous, sans dépendre de la portée des réseaux sociaux
Si cela vous convient, je prépare la version finale avec vos photos et vos informations. On continue ?$$, true),

('de', 'BENEFICIOS_VIDEO', 'Benefícios após o vídeo', $$Was die Website für {{estabelecimento}} bringt:
• Bessere Chancen, bei Google und Maps von Leuten gefunden zu werden, die genau das suchen, was Sie anbieten
• Vertrauen: Adresse, Öffnungszeiten, Leistungen, Fotos und Ihre Google-Bewertung an einem Ort
• Direkter Kontakt per WhatsApp mit einem Klick, jederzeit
• Für das Smartphone gemacht, wo die meisten Menschen suchen
• Eine eigene Adresse, unabhängig von der Reichweite sozialer Netzwerke
Wenn es Ihnen zusagt, erstelle ich die finale Version mit Ihren Fotos und Informationen. Soll ich weitermachen?$$, true),

('it', 'BENEFICIOS_VIDEO', 'Benefícios após o vídeo', $$Cosa porta il sito a {{estabelecimento}}:
• Più possibilità di essere trovati su Google e Maps da chi cerca quello che offrite
• Fiducia: indirizzo, orari, servizi, foto e la valutazione su Google in un unico posto
• Contatto diretto su WhatsApp con un clic, a qualsiasi ora
• Pensato per lo smartphone, dove la maggior parte delle persone cerca
• Un indirizzo tutto vostro, senza dipendere dalla visibilità dei social
Se vi va, preparo la versione finale con le vostre foto e informazioni. Procedo?$$, true),

('pl', 'BENEFICIOS_VIDEO', 'Benefícios após o vídeo', $$Co daje Państwu własna strona internetowa:
• Większa szansa, że w Google i Mapach znajdą Państwa osoby szukające tego, co Państwo oferują
• Zaufanie: adres, godziny otwarcia, usługi, zdjęcia i ocena w Google w jednym miejscu
• Bezpośredni kontakt przez WhatsApp jednym kliknięciem, o każdej porze
• Strona dopasowana do telefonu, na którym szuka większość osób
• Własny adres w sieci, niezależny od zasięgów w mediach społecznościowych
Jeśli to Państwu odpowiada, przygotuję wersję końcową z Państwa zdjęciami i informacjami — czy mogę zaczynać?$$, true);
