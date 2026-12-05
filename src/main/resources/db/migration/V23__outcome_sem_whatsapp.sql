-- Resultado "WhatsApp não disponível" (pedido de 05/12/2026): o número não tem WhatsApp e a
-- mensagem não saiu. Não é resposta nem recusa: fica fora das taxas dos relatórios e do freio.
alter table client drop constraint client_status_check;
alter table client add constraint client_status_check check (status in (
    'NOVO', 'VITRINE_GERADA', 'NA_FILA', 'ENVIADO', 'RESPONDEU',
    'AMOSTRA_ACEITA', 'VIDEO_ENVIADO', 'FECHADO', 'RECUSOU', 'SEM_RESPOSTA', 'SEM_WHATSAPP'));

alter table outcome drop constraint outcome_result_check;
alter table outcome add constraint outcome_result_check check (result in (
    'AMOSTRA_ACEITA', 'FECHADO', 'RECUSOU', 'SEM_RESPOSTA', 'SEM_WHATSAPP'));

-- Antes desta opção, o jeito era registrar "Recusou: outro" com a nota "WhatsApp não disponível".
update outcome
set result = 'SEM_WHATSAPP', refusal_reason = null, refusal_note = null
where result = 'RECUSOU' and refusal_reason = 'OUTRO'
  and refusal_note ~* '^\s*whats\s*app\s+(n[aã]o\s+(est[aá]\s+)?dispon[ií]vel|indispon[ií]vel)\W*$';

-- Quem tem esse como último resultado: status novo e telefone marcado sem WhatsApp.
update client c
set status = 'SEM_WHATSAPP', whatsapp_enabled = false
where c.status = 'RECUSOU'
  and (select o.result from outcome o
       where o.client_id = c.id and o.result <> 'SEM_RESPOSTA'
       order by o.decided_at desc limit 1) = 'SEM_WHATSAPP';

-- A recusa tinha posto o número na lista "não contatar": ele continua lá, só com o motivo certo.
update do_not_contact d
set reason = 'WhatsApp não disponível'
where d.reason = 'Recusou: outro'
  and exists (select 1 from client c
              where c.status = 'SEM_WHATSAPP'
                and (c.phone_e164 = d.phone_e164 or c.place_id = d.place_id));
