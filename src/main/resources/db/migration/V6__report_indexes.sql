-- Fase 7 (relatórios): índices para as consultas agregadas por período e pela coorte do
-- primeiro contato (HANDOFF §4.7, "SQL agregado no módulo report (com índices)").
create index ix_client_created_at on client (created_at);
create index ix_client_search on client (search_id) where search_id is not null;
create index ix_showcase_created_at on showcase (created_at);
create index ix_daily_queue_item_client on daily_queue_item (client_id);
-- O primeiro contato de cada cliente (a coorte dos relatórios).
create index ix_contact_attempt_first on contact_attempt (client_id, sent_at)
    where kind = 'AMOSTRA' and not undone;
