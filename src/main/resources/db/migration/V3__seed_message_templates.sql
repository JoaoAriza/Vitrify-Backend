-- V3 — templates padrão de mensagem, um por idioma suportado (HANDOFF §4.5).
-- Variáveis: {{estabelecimento}}, {{cidade}}, {{meuNome}}, {{minhaEmpresa}}, {{link}}.
-- Textos curtos e sem promessa exagerada; editáveis em Configurações.
-- Dollar quoting ($$…$$) para não precisar escapar apóstrofos (fr/it).

-- ── Primeiro contato (vai junto com o PNG da amostra) ─────────────────────
insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'AMOSTRA', 'Primeiro contato', $$Olá! Tudo bem? Meu nome é {{meuNome}} e desenvolvo sites para negócios locais. Vi o perfil de {{estabelecimento}} no Google Maps e preparei, sem compromisso, uma prévia de como poderia ficar o site de vocês — segue a imagem. Se fizer sentido, ajusto com as informações e fotos reais. Posso te mostrar mais?$$, true),

('pt-PT', 'AMOSTRA', 'Primeiro contato', $$Olá! Tudo bem? O meu nome é {{meuNome}} e desenvolvo sites para negócios locais. Vi o perfil de {{estabelecimento}} no Google Maps e preparei, sem compromisso, uma pré-visualização de como poderia ficar o site de vocês — segue a imagem. Se fizer sentido, ajusto com as informações e fotografias reais. Posso mostrar-lhes mais?$$, true),

('es', 'AMOSTRA', 'Primeiro contato', $$¡Hola! ¿Qué tal? Me llamo {{meuNome}} y hago sitios web para negocios locales. Vi el perfil de {{estabelecimento}} en Google Maps y preparé, sin compromiso, una vista previa de cómo podría quedar su sitio web — les envío la imagen. Si les parece bien, la ajusto con su información y fotos reales. ¿Les puedo mostrar más?$$, true),

('en', 'AMOSTRA', 'Primeiro contato', $$Hi! I'm {{meuNome}} and I build websites for local businesses. I came across {{estabelecimento}} on Google Maps and put together a free, no-obligation preview of what your website could look like — here's the image. If you like it, I can adjust it with your real details and photos. Would you like to see more?$$, true),

('fr', 'AMOSTRA', 'Primeiro contato', $$Bonjour ! Je m'appelle {{meuNome}} et je crée des sites web pour les commerces de proximité. J'ai vu la fiche de {{estabelecimento}} sur Google Maps et j'ai préparé, sans engagement, un aperçu de ce que pourrait être votre site — voici l'image. Si cela vous intéresse, je peux l'adapter avec vos vraies informations et photos. Voulez-vous en voir plus ?$$, true),

('de', 'AMOSTRA', 'Primeiro contato', $$Guten Tag! Mein Name ist {{meuNome}} und ich erstelle Websites für lokale Unternehmen. Ich habe das Profil von {{estabelecimento}} auf Google Maps gesehen und unverbindlich eine Vorschau vorbereitet, wie Ihre Website aussehen könnte – das Bild sende ich anbei. Wenn es Ihnen gefällt, passe ich sie gern mit Ihren echten Informationen und Fotos an. Darf ich Ihnen mehr zeigen?$$, true),

('it', 'AMOSTRA', 'Primeiro contato', $$Buongiorno! Mi chiamo {{meuNome}} e realizzo siti web per attività locali. Ho visto il profilo di {{estabelecimento}} su Google Maps e ho preparato, senza impegno, un'anteprima di come potrebbe essere il vostro sito — vi mando l'immagine. Se vi interessa, la adatto con le informazioni e le foto reali. Posso mostrarvi di più?$$, true);

-- ── Envio do vídeo (só depois de AMOSTRA_ACEITA; fora do limite diário) ──
insert into message_template (locale, purpose, name, body, is_default) values
('pt-BR', 'VIDEO', 'Envio do vídeo', $$Oi! Como combinado, segue o vídeo da prévia do site de {{estabelecimento}}. Qualquer ajuste, é só me falar.$$, true),

('pt-PT', 'VIDEO', 'Envio do vídeo', $$Olá! Como combinado, segue o vídeo da pré-visualização do site de {{estabelecimento}}. Qualquer ajuste, é só dizer.$$, true),

('es', 'VIDEO', 'Envio do vídeo', $$¡Hola! Como quedamos, les envío el video de la vista previa del sitio de {{estabelecimento}}. Cualquier ajuste, me avisan.$$, true),

('en', 'VIDEO', 'Envio do vídeo', $$Hi! As promised, here's the video preview of the {{estabelecimento}} website. Just let me know if you'd like any changes.$$, true),

('fr', 'VIDEO', 'Envio do vídeo', $$Bonjour ! Comme convenu, voici la vidéo de l'aperçu du site de {{estabelecimento}}. N'hésitez pas à me dire si vous souhaitez des modifications.$$, true),

('de', 'VIDEO', 'Envio do vídeo', $$Hallo! Wie besprochen sende ich Ihnen das Video der Website-Vorschau für {{estabelecimento}}. Sagen Sie mir gern Bescheid, wenn Sie Änderungen wünschen.$$, true),

('it', 'VIDEO', 'Envio do vídeo', $$Salve! Come d'accordo, vi mando il video dell'anteprima del sito di {{estabelecimento}}. Per qualsiasi modifica, fatemi sapere.$$, true);
