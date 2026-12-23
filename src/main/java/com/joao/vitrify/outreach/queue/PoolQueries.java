package com.joao.vitrify.outreach.queue;

import com.joao.vitrify.outreach.template.TemplatePurpose;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Quem pode entrar na fila (HANDOFF §4.9, "Quem entra no pool") — as regras que dependem só
 * do banco, num SQL só. As de horário (janela × minha disponibilidade) ficam no QueueService.
 */
@Component
class PoolQueries {

    /** Um cliente do pool, com o que a seleção precisa. */
    record PoolClient(UUID clientId, String category, String city, java.time.Instant createdAt, int score) {
    }

    /** O último item deste cliente em filas de dias anteriores. */
    record History(QueueItem.Status status, int postponeCount) {
    }

    private final JdbcClient jdbc;

    PoolQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * VITRINE_GERADA com vitrine, telefone com WhatsApp, fora do "não contatar" (telefone e
     * place_id), nunca recebeu primeiro contato (nem o mesmo telefone ou place_id em outro
     * cadastro), com template padrão no idioma dele e que ainda não está na fila de hoje.
     * O PNG sai da vitrine na hora do envio (é gerado quando pedido).
     *
     * @param purpose o template do primeiro contato em uso (com a imagem, só texto ou com o vídeo); quem tem o
     *                site fora do ar usa o dele (Client.hasDeadSite), e quem está sem horário na ficha do Google
     *                também (Client.needsHoursNotice)
     */
    List<PoolClient> eligible(UUID queueId, TemplatePurpose purpose) {
        return jdbc.sql("""
                        select c.id, c.category, c.city, c.created_at,
                               coalesce((select max(r.score) from search_result r where r.place_id = c.place_id), 0)
                        from client c
                        where c.status = 'VITRINE_GERADA'
                          and c.whatsapp_enabled
                          and exists (select 1 from showcase s where s.client_id = c.id)
                          and not exists (select 1 from do_not_contact d
                                          where d.phone_e164 = c.phone_e164
                                             or (c.place_id is not null and d.place_id = c.place_id))
                          and not exists (select 1 from contact_attempt a
                                          where a.kind = 'AMOSTRA' and not a.undone
                                            and (a.client_id = c.id or a.phone_e164 = c.phone_e164))
                          and not (c.place_id is not null and exists (
                                          select 1 from contact_attempt a join client o on o.id = a.client_id
                                          where a.kind = 'AMOSTRA' and not a.undone and o.place_id = c.place_id))
                          and exists (select 1 from message_template t
                                      where t.locale = c.locale and t.is_default
                                        and t.purpose = case when c.website is not null then :purpose
                                                             when c.dead_website is not null then 'SITE_FORA_DO_AR'
                                                             when c.google_hours_missing then 'SEM_HORARIO'
                                                             else :purpose end)
                          and not exists (select 1 from daily_queue_item i
                                          where i.queue_id = :queueId and i.client_id = c.id)""")
                .param("queueId", queueId)
                .param("purpose", purpose.name())
                .query((rs, n) -> new PoolClient(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getTimestamp(4).toInstant(), rs.getInt(5)))
                .list();
    }

    /** Para cada cliente que já passou por alguma fila antes de hoje: como foi a última vez. */
    Map<UUID, History> lastItemBefore(LocalDate date) {
        Map<UUID, History> history = new HashMap<>();
        jdbc.sql("""
                        select distinct on (i.client_id) i.client_id, i.status, i.postpone_count
                        from daily_queue_item i join daily_queue q on q.id = i.queue_id
                        where q.queue_date < :date
                        order by i.client_id, q.queue_date desc""")
                .param("date", date)
                .query((rs, n) -> history.put(rs.getObject(1, UUID.class),
                        new History(QueueItem.Status.valueOf(rs.getString(2)), rs.getInt(3))))
                .list();
        return history;
    }
}
