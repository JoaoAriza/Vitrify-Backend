-- V28 — Exa como reserva da verificação na web. Quando a Tavily diz que os créditos do mês acabaram
-- (ou chega ao limite local dela), as verificações seguintes vão para a Exa (US$ 10 grátis por mês,
-- sem cartão). Cada serviço tem o seu contador em api_usage_log (sku WEB_SEARCH e WEB_SEARCH_EXA).

-- Limite local por mês da Exa (0 = sem reserva). O teto é EXA_MONTHLY_LIMIT, do .env.
alter table app_settings add column exa_monthly_limit integer not null default 2000
    check (exa_monthly_limit >= 0);

-- Quem respondeu cada verificação, para comparar a qualidade depois. As de antes foram todas da Tavily.
alter table web_check add column provider varchar(10) not null default 'TAVILY'
    check (provider in ('TAVILY', 'EXA'));
