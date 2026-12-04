-- V21 — verificação na web: depois da busca no Google, o nome de quem parece não ter site é
-- pesquisado na web (Tavily), porque muito negócio tem site ou Instagram e não ligou à ficha do Maps.
--
-- web_check guarda o que foi achado por lugar (não é dado do Google): a mesma padaria em duas buscas
-- não é pesquisada duas vezes. "sure" = a página tem o telefone ou a cidade dele; sem isso fica para
-- conferir. rejected = endereços que eu disse que não são dele, para não voltarem.

create table web_check (
    place_id        varchar(255) primary key,
    query           varchar(400) not null,
    checked_at      timestamptz  not null,
    website         varchar(300),
    website_sure    boolean      not null default false,
    instagram       varchar(300),
    instagram_sure  boolean      not null default false,
    facebook        varchar(300),
    facebook_sure   boolean      not null default false,
    rejected        text[]       not null default '{}'
);
create index ix_web_check_checked_at on web_check (checked_at);

-- Limite local por mês (0 = não verificar). O teto é WEB_SEARCH_MONTHLY_LIMIT, do .env.
alter table app_settings add column web_search_monthly_limit integer not null default 900
    check (web_search_monthly_limit >= 0);
