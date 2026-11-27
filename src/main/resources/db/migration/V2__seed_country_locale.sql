-- V2 — país → idioma, moeda e fuso padrão (HANDOFF §4.5).
-- País fora desta tabela usa o idioma fallback das configurações (padrão 'en').
--
-- single_time_zone = false quando o país tem mais de um fuso (inclusive ilhas: Açores,
-- Canárias, Galápagos, Ilha de Páscoa, Chatham…). Nesses casos o fuso do cliente vem
-- do Places/Time Zone API; default_time_zone é só o último recurso.

insert into country_locale (country_code, default_locale, alt_locales, currency, default_time_zone, single_time_zone) values
    -- português
    ('BR', 'pt-BR', '{}',         'BRL', 'America/Sao_Paulo',              false),
    ('PT', 'pt-PT', '{}',         'EUR', 'Europe/Lisbon',                  false),
    ('AO', 'pt-PT', '{}',         'AOA', 'Africa/Luanda',                  true),
    ('MZ', 'pt-PT', '{}',         'MZN', 'Africa/Maputo',                  true),
    -- espanhol
    ('ES', 'es',    '{}',         'EUR', 'Europe/Madrid',                  false),
    ('MX', 'es',    '{}',         'MXN', 'America/Mexico_City',            false),
    ('AR', 'es',    '{}',         'ARS', 'America/Argentina/Buenos_Aires', true),
    ('CO', 'es',    '{}',         'COP', 'America/Bogota',                 true),
    ('CL', 'es',    '{}',         'CLP', 'America/Santiago',               false),
    ('PE', 'es',    '{}',         'PEN', 'America/Lima',                   true),
    ('UY', 'es',    '{}',         'UYU', 'America/Montevideo',             true),
    ('PY', 'es',    '{}',         'PYG', 'America/Asuncion',               true),
    ('BO', 'es',    '{}',         'BOB', 'America/La_Paz',                 true),
    ('EC', 'es',    '{}',         'USD', 'America/Guayaquil',              false),
    ('VE', 'es',    '{}',         'VES', 'America/Caracas',                true),
    -- inglês
    ('US', 'en',    '{}',         'USD', 'America/New_York',               false),
    ('GB', 'en',    '{}',         'GBP', 'Europe/London',                  true),
    ('IE', 'en',    '{}',         'EUR', 'Europe/Dublin',                  true),
    ('CA', 'en',    '{fr}',       'CAD', 'America/Toronto',                false),
    ('AU', 'en',    '{}',         'AUD', 'Australia/Sydney',               false),
    ('NZ', 'en',    '{}',         'NZD', 'Pacific/Auckland',               false),
    -- francês
    ('FR', 'fr',    '{}',         'EUR', 'Europe/Paris',                   true),
    ('LU', 'fr',    '{de}',       'EUR', 'Europe/Luxembourg',              true),
    ('BE', 'fr',    '{nl}',       'EUR', 'Europe/Brussels',                true),
    -- alemão
    ('CH', 'de',    '{fr,it}',    'CHF', 'Europe/Zurich',                  true),
    ('DE', 'de',    '{}',         'EUR', 'Europe/Berlin',                  true),
    ('AT', 'de',    '{}',         'EUR', 'Europe/Vienna',                  true),
    -- italiano
    ('IT', 'it',    '{}',         'EUR', 'Europe/Rome',                    true);
