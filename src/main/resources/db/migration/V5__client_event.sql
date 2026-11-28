-- Fase 6: o que acontece com o cliente e não é envio nem resultado — "respondeu" (o funil
-- anda para RESPONDEU e o relógio do "sem resposta" zera) e notas livres na timeline.
create table client_event (
    id        uuid primary key default gen_random_uuid(),
    client_id uuid        not null references client (id) on delete cascade,
    kind      varchar(20) not null check (kind in ('RESPONDEU', 'NOTA')),
    note      text,
    at        timestamptz not null default now()
);
create index ix_client_event_client_at on client_event (client_id, at);
