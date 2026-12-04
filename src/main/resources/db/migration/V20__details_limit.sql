-- V20 — limite local das consultas de detalhes do Google (comodidades e nota: 1 por cliente
-- importado) em Configurações, como já era com as buscas e o Geocoding. O teto continua no .env
-- (MAPS_MONTHLY_LIMIT_DETAILS); aqui só dá para baixar dele.

alter table app_settings add column maps_monthly_limit_details integer not null default 900
    check (maps_monthly_limit_details >= 0);
