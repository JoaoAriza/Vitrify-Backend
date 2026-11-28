-- Fase 5: o que a importação precisa para pré-preencher o cadastro sem nova chamada ao Google
-- (Place Details custaria ~10x mais por lead). Fica em search_result, que tem retenção de
-- 30 dias para não importados (termos do Google, §9).
alter table search_result
    add column locality      varchar(120),
    add column region        varchar(120),
    add column opening_hours jsonb;
