-- V34 — recusa educada não liga mais o freio de qualidade (decisão do dono em 22/12/2026).
-- Na Itália quase todo mundo responde "não" com educação, e 5 respostas assim numa semana cortavam o
-- limite do dia pela metade. O risco para o número é bloqueio e denúncia: esses continuam contando.
-- 0 = recusa não conta; de 1 a 100, volta a valer o percentual de antes (Configurações → Fila do dia).
alter table app_settings
    drop constraint app_settings_brake_refusal_pct_check,
    add constraint app_settings_brake_refusal_pct_check check (brake_refusal_pct between 0 and 100),
    alter column brake_refusal_pct set default 0;

update app_settings set brake_refusal_pct = 0;
