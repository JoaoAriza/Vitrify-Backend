-- V31 — limite de primeiros contatos por hora (pedido do dono em 17/12/2026).
-- O WhatsApp começou a restringir a conta dele. Com 3 min de intervalo cabem 20 conversas novas
-- numa hora só, e em 17/12 saíram 18 assim (09:22 a 10:23). O intervalo continua; o que muda é que,
-- em qualquer janela de 60 minutos, saem no máximo 5. O total do dia não muda: só se espalha.
-- 0 = sem limite por hora.
alter table app_settings
    add column hourly_send_cap integer not null default 5,
    add constraint app_settings_hourly_send_cap_check check (hourly_send_cap between 0 and 50);
