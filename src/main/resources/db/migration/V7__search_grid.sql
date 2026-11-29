-- Fase 8: busca com cobertura total da cidade (grade + quadtree, HANDOFF §4.2).
alter table search
    add column mode           varchar(10) not null default 'SIMPLES' check (mode in ('SIMPLES', 'GRADE')),
    -- teto de requisições que eu confirmei na estimativa (só GRADE): a busca nunca passa disso
    add column request_budget integer check (request_budget is null or request_budget >= 1),
    add column cells_planned  integer not null default 0,
    add column cells_done     integer not null default 0,
    add column cells_split    integer not null default 0;

-- Limites da cidade vindos do Geocoding. Coordenadas do Google só podem ficar 30 dias
-- (termos, §9): a retenção apaga o que venceu e a próxima estimativa consulta de novo.
create table geocode_cache (
    query_key         varchar(400) primary key,
    formatted_address varchar(500),
    south             double precision not null,
    west              double precision not null,
    north             double precision not null,
    east              double precision not null,
    fetched_at        timestamptz not null default now(),
    expires_at        timestamptz not null
);
create index ix_geocode_cache_expires on geocode_cache (expires_at);
