-- V16 — fechamento com o nível vendido e a mensalidade combinada (os dois opcionais).
-- deal_value continua sendo a criação (pagamento único); a moeda vale para os dois valores.
-- Fechamentos antigos ficam com tier nulo e contam como nível 1 nos relatórios.

alter table outcome
    add column tier          integer check (tier between 1 and 5),
    add column monthly_value numeric(12, 2) check (monthly_value >= 0),
    add constraint outcome_plan_check
        check (result = 'FECHADO' or (tier is null and monthly_value is null));
