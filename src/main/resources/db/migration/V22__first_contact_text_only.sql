-- V22 — primeiro contato só com texto: uma mensagem curta que pede para mandar o vídeo, em vez de
-- texto + imagem + frase de benefícios para quem ainda não me conhece. Quem diz que sim vira
-- "amostra aceita" e recebe o vídeo, como já era.
--
-- Escolhe-se em Configurações; sem escolher, continua como estava (texto + imagem). Cada primeiro
-- contato guarda de que jeito saiu, para o relatório comparar os dois.
--
-- pl: sem verbo no passado (muda com o gênero de quem fala).

alter table app_settings add column first_contact_text_only boolean not null default false;

alter table contact_attempt
    add column text_only boolean not null default false,
    add constraint contact_attempt_text_only_check check (not text_only or kind = 'AMOSTRA');

alter table message_template drop constraint message_template_purpose_check;
alter table message_template add constraint message_template_purpose_check
    check (purpose in ('AMOSTRA', 'CONVITE', 'VIDEO', 'BENEFICIOS_AMOSTRA', 'BENEFICIOS_VIDEO', 'PROPOSTA'));

insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'CONVITE', 'Primeiro contato só texto', $$Olá! Aqui é {{meuNome}}, faço sites para negócios locais. Vi {{estabelecimento}} no Google Maps e montei, sem compromisso, um exemplo de como poderia ficar o site de vocês. Posso mandar um vídeo curto mostrando? Se não for do interesse, é só me dizer que não escrevo mais.$$, true),

('pt-PT', 'CONVITE', 'Primeiro contato só texto', $$Olá! O meu nome é {{meuNome}} e faço sites para negócios locais. Vi {{estabelecimento}} no Google Maps e preparei, sem compromisso, um exemplo de como poderia ficar o vosso site. Posso enviar um vídeo curto para verem? Se não tiverem interesse, basta dizer e não volto a escrever.$$, true),

('es', 'CONVITE', 'Primeiro contato só texto', $$¡Hola! Soy {{meuNome}} y hago sitios web para negocios locales. Vi {{estabelecimento}} en Google Maps y preparé, sin compromiso, un ejemplo de cómo podría quedar su sitio web. ¿Les puedo enviar un video corto para que lo vean? Si no les interesa, me lo dicen y no les vuelvo a escribir.$$, true),

('en', 'CONVITE', 'Primeiro contato só texto', $$Hi! I'm {{meuNome}} and I build websites for local businesses. I came across {{estabelecimento}} on Google Maps and put together a free, no-obligation example of what your website could look like. Can I send you a short video of it? If you're not interested, just say so and I won't message you again.$$, true),

('fr', 'CONVITE', 'Primeiro contato só texto', $$Bonjour ! Je m'appelle {{meuNome}} et je crée des sites web pour les commerces de proximité. J'ai vu {{estabelecimento}} sur Google Maps et j'ai préparé, sans engagement, un exemple de ce que pourrait être votre site. Puis-je vous envoyer une courte vidéo pour vous le montrer ? Si cela ne vous intéresse pas, dites-le-moi et je ne vous écrirai plus.$$, true),

('de', 'CONVITE', 'Primeiro contato só texto', $$Guten Tag! Mein Name ist {{meuNome}} und ich erstelle Websites für lokale Unternehmen. Ich habe {{estabelecimento}} auf Google Maps gesehen und unverbindlich ein Beispiel vorbereitet, wie Ihre Website aussehen könnte. Darf ich Ihnen ein kurzes Video davon schicken? Wenn Sie kein Interesse haben, genügt eine kurze Nachricht und ich schreibe Ihnen nicht mehr.$$, true),

('it', 'CONVITE', 'Primeiro contato só texto', $$Buongiorno! Mi chiamo {{meuNome}} e realizzo siti web per attività locali. Ho visto {{estabelecimento}} su Google Maps e ho preparato, senza impegno, un esempio di come potrebbe essere il vostro sito. Posso mandarvi un breve video per mostrarvelo? Se non vi interessa, basta dirmelo e non vi scriverò più.$$, true),

('pl', 'CONVITE', 'Primeiro contato só texto', $$Dzień dobry! Nazywam się {{meuNome}} i tworzę strony internetowe dla lokalnych firm. Na podstawie profilu {{estabelecimento}} w Mapach Google mam dla Państwa bezpłatny i niezobowiązujący przykład tego, jak mogłaby wyglądać Państwa strona. Czy mogę przesłać krótki film z podglądem? Jeśli to Państwa nie interesuje, proszę dać znać, a nie będę więcej pisać.$$, true);
