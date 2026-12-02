-- V10 — polonês (pl): país, templates de mensagem (primeiro contato e envio do vídeo).
-- Os rótulos da vitrine ficam em showcase/i18n/labels_pl.properties.
--
-- Textos sem verbo no passado: em polonês o passado muda com o gênero de quem fala
-- (znalazłem/znalazłam), e o template não sabe quem envia. Tratamento "Państwo" (formal).
-- Dollar quoting ($$…$$) como na V3.

insert into country_locale (country_code, default_locale, alt_locales, currency, default_time_zone, single_time_zone) values
    ('PL', 'pl', '{}', 'PLN', 'Europe/Warsaw', true);

insert into message_template (locale, purpose, name, body, is_default) values
('pl', 'AMOSTRA', 'Primeiro contato', $$Dzień dobry! Nazywam się {{meuNome}} i tworzę strony internetowe dla lokalnych firm. Na podstawie profilu {{estabelecimento}} w Mapach Google mam dla Państwa bezpłatny i niezobowiązujący podgląd tego, jak mogłaby wyglądać Państwa strona — przesyłam obrazek. Jeśli się spodoba, dopasuję go do prawdziwych informacji i zdjęć. Czy mogę pokazać więcej?$$, true),

('pl', 'VIDEO', 'Envio do vídeo', $$Dzień dobry! Zgodnie z ustaleniami przesyłam film z podglądem strony {{estabelecimento}}. Jeśli chcą Państwo coś zmienić, proszę dać znać.$$, true);
