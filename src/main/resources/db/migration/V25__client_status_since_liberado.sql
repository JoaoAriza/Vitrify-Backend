-- Correção da V24: o cliente continua "Na fila" quando o item dele já foi liberado para envio
-- (status LIBERADO), não só enquanto está NA_FILA. Sem isso a data caía na última edição do cadastro.
create or replace view client_status_since as
select c.id as client_id,
       coalesce(case c.status
           when 'NOVO' then c.created_at
           when 'VITRINE_GERADA' then (select min(s.created_at) from showcase s where s.client_id = c.id)
           when 'NA_FILA' then (select max(q.generated_at)
                                from daily_queue_item i
                                join daily_queue q on q.id = i.queue_id
                                where i.client_id = c.id and i.status in ('NA_FILA', 'LIBERADO'))
           when 'ENVIADO' then (select max(a.sent_at) from contact_attempt a
                                where a.client_id = c.id and a.kind = 'AMOSTRA' and not a.undone)
           when 'RESPONDEU' then (select max(e.at) from client_event e
                                  where e.client_id = c.id and e.kind = 'RESPONDEU')
           when 'VIDEO_ENVIADO' then (select max(a.sent_at) from contact_attempt a
                                      where a.client_id = c.id and a.kind = 'VIDEO' and not a.undone)
           -- AMOSTRA_ACEITA, FECHADO, RECUSOU, SEM_RESPOSTA, SEM_WHATSAPP: o resultado registrado.
           else (select max(o.decided_at) from outcome o where o.client_id = c.id and o.result = c.status)
       end, c.updated_at) as status_since
from client c;
