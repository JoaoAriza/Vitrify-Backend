package com.joao.vitrify.outcome;

import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.ClientStatus;
import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.settings.SettingsService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Sem resposta" automático (HANDOFF §4.6): quem está esperando o cliente (ENVIADO, RESPONDEU,
 * VIDEO_ENVIADO) e passou N dias sem nenhuma atualização — envio, resposta, nota ou resultado —
 * vira SEM_RESPOSTA, com um resultado registrado (a timeline mostra que foi automático). Uma
 * resposta registrada com atraso conta a partir do registro, não do dia em que chegou.
 *
 * <p>Roda ao subir e de hora em hora (o PC pode ter ficado desligado no horário de um job diário).
 */
@Component
public class NoResponseJob {

    static final String AUTO_NOTE = "Automático: %d dias sem atualização depois do contato.";

    private static final Logger log = LoggerFactory.getLogger(NoResponseJob.class);

    private final JdbcClient jdbc;
    private final ClientRepository clients;
    private final OutcomeRepository outcomes;
    private final SettingsService settings;
    private final Clock clock;

    NoResponseJob(JdbcClient jdbc, ClientRepository clients, OutcomeRepository outcomes, SettingsService settings,
                  Clock clock) {
        this.jdbc = jdbc;
        this.clients = clients;
        this.outcomes = outcomes;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * A transação fica AQUI: o agendador chama este método e ele chama run() na mesma classe —
     * chamada interna não passa pelo proxy, então o @Transactional de run() não valeria sozinho
     * (o resultado era gravado e a mudança de status do cliente se perdia).
     */
    @Scheduled(initialDelayString = "${app.outcome.no-response-initial-delay:120s}",
            fixedDelayString = "${app.outcome.no-response-every:1h}")
    @Transactional
    public void scheduled() {
        int changed = run();
        if (changed > 0) {
            log.info("Sem resposta: {} cliente(s) marcados automaticamente.", changed);
        }
    }

    /** @return quantos clientes viraram SEM_RESPOSTA */
    @Transactional
    public int run() {
        AppSettings current = settings.get();
        Instant now = clock.instant();
        Instant cutoff = now.minus(Duration.ofDays(current.getNoResponseDays()));
        List<UUID> stale = jdbc.sql("""
                        select c.id from client c
                        where c.status in ('ENVIADO', 'RESPONDEU', 'VIDEO_ENVIADO')
                          and coalesce(greatest(
                                (select max(a.sent_at) from contact_attempt a where a.client_id = c.id and not a.undone),
                                (select max(coalesce(e.registered_at, e.at)) from client_event e where e.client_id = c.id),
                                (select max(o.decided_at) from outcome o where o.client_id = c.id)),
                              c.updated_at) < :cutoff""")
                .param("cutoff", Timestamp.from(cutoff))
                .query(UUID.class)
                .list();
        String note = AUTO_NOTE.formatted(current.getNoResponseDays());
        for (UUID id : stale) {
            clients.findById(id).ifPresent(client -> {
                outcomes.save(new Outcome(id, Outcome.Result.SEM_RESPOSTA, null, null, null, null, null, now, note));
                client.applyOutcome(ClientStatus.SEM_RESPOSTA);
            });
        }
        return stale.size();
    }

    /** Quando este cliente vira "sem resposta" se nada acontecer (para a tela avisar). */
    @Transactional(readOnly = true)
    public Instant deadlineFor(UUID clientId, ClientStatus status) {
        if (status != ClientStatus.ENVIADO && status != ClientStatus.RESPONDEU && status != ClientStatus.VIDEO_ENVIADO) {
            return null;
        }
        Instant last = jdbc.sql("""
                        select greatest(
                            (select max(a.sent_at) from contact_attempt a where a.client_id = :id and not a.undone),
                            (select max(coalesce(e.registered_at, e.at)) from client_event e where e.client_id = :id),
                            (select max(o.decided_at) from outcome o where o.client_id = :id))""")
                .param("id", clientId)
                .query((rs, n) -> rs.getTimestamp(1))
                .list().stream()
                .filter(java.util.Objects::nonNull)
                .map(Timestamp::toInstant)
                .findFirst()
                .orElse(null);
        return last == null ? null : last.plus(Duration.ofDays(settings.get().getNoResponseDays()));
    }
}
