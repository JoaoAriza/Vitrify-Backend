package com.joao.vitrify.outcome;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.ClientStatus;
import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.shared.error.ApiException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tela "Respostas": quem recebeu o primeiro contato e ainda pode responder, para registrar com um
 * clique, e o que foi registrado há pouco, para desfazer. O registro em si é o de sempre
 * ({@link OutcomeService}).
 */
@Service
public class AnswerService {

    /** O mesmo prazo da limpeza de vídeos: enquanto dá para desfazer, o de quem recusou ainda existe. */
    static final Duration UNDO_WINDOW = Duration.ofHours(24);
    /** Quem já virou "sem resposta" ainda pode responder; depois disto, só pela lista de clientes. */
    static final Duration LATE_ANSWERS = Duration.ofDays(90);

    public record Waiting(UUID clientId, String businessName, String category, String city, String countryCode,
                          String phoneInternational, ClientStatus status, Instant sentAt) {
    }

    /**
     * @param answer         "RESPONDEU" ou o resultado
     * @param answeredAt     a data da resposta
     * @param registeredAt   quando foi registrado
     * @param undoable       é o último registro do cliente e a situação dele não mudou depois
     */
    public record Registered(UUID id, UUID clientId, String businessName, String answer,
                             Outcome.RefusalReason refusalReason, Instant answeredAt, Instant registeredAt,
                             boolean undoable) {
    }

    public record Answers(List<Waiting> waiting, List<Registered> recent) {
    }

    private final JdbcClient jdbc;
    private final OutcomeRepository outcomes;
    private final ClientEventRepository events;
    private final ClientRepository clients;
    private final DoNotContactService doNotContact;
    private final PhoneNumbers phones;
    private final Clock clock;

    AnswerService(JdbcClient jdbc, OutcomeRepository outcomes, ClientEventRepository events, ClientRepository clients,
                  DoNotContactService doNotContact, PhoneNumbers phones, Clock clock) {
        this.jdbc = jdbc;
        this.outcomes = outcomes;
        this.events = events;
        this.clients = clients;
        this.doNotContact = doNotContact;
        this.phones = phones;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Answers list() {
        return new Answers(waiting(), recent());
    }

    /** O contato mais recente primeiro: é de quem a resposta costuma chegar. */
    private List<Waiting> waiting() {
        return jdbc.sql("""
                        select c.id, c.business_name, c.category, c.city, c.country_code, c.phone_e164, c.status, fc.sent_at
                        from client c
                        join (select a.client_id, min(a.sent_at) as sent_at from contact_attempt a
                              where a.kind = 'AMOSTRA' and not a.undone group by a.client_id) fc on fc.client_id = c.id
                        where c.status in ('ENVIADO', 'RESPONDEU', 'AMOSTRA_ACEITA', 'VIDEO_ENVIADO')
                           or (c.status = 'SEM_RESPOSTA' and fc.sent_at >= :late)
                        order by fc.sent_at desc, c.business_name""")
                .param("late", Timestamp.from(clock.instant().minus(LATE_ANSWERS)))
                .query((rs, n) -> new Waiting(rs.getObject("id", UUID.class), rs.getString("business_name"),
                        rs.getString("category"), rs.getString("city"), rs.getString("country_code"),
                        phones.formatInternational(rs.getString("phone_e164")),
                        ClientStatus.valueOf(rs.getString("status")), rs.getTimestamp("sent_at").toInstant()))
                .list();
    }

    private List<Registered> recent() {
        return jdbc.sql("""
                        select x.id, x.client_id, c.business_name, x.answer, x.refusal_reason, x.at, x.registered_at,
                               x.registered_at = max(x.registered_at) over (partition by x.client_id)
                                   and x.status_after = c.status as undoable
                        from (select o.id, o.client_id, o.result as answer, o.refusal_reason, o.decided_at as at,
                                     o.registered_at, o.status_after
                              from outcome o
                              union all
                              select e.id, e.client_id, 'RESPONDEU', null, e.at, e.registered_at, e.status_after
                              from client_event e where e.kind = 'RESPONDEU') x
                        join client c on c.id = x.client_id
                        where x.registered_at > :since
                        order by x.registered_at desc""")
                .param("since", Timestamp.from(clock.instant().minus(UNDO_WINDOW)))
                .query((rs, n) -> {
                    String reason = rs.getString("refusal_reason");
                    return new Registered(rs.getObject("id", UUID.class), rs.getObject("client_id", UUID.class),
                            rs.getString("business_name"), rs.getString("answer"),
                            reason == null ? null : Outcome.RefusalReason.valueOf(reason),
                            rs.getTimestamp("at").toInstant(), rs.getTimestamp("registered_at").toInstant(),
                            rs.getBoolean("undoable"));
                })
                .list();
    }

    /**
     * Clicou errado: o registro some (relatórios e freio de qualidade voltam a como estavam) e o
     * cliente volta à situação de antes, inclusive o WhatsApp marcado e a lista "não contatar".
     */
    @Transactional
    public void undo(UUID id) {
        Outcome outcome = outcomes.findById(id).orElse(null);
        ClientEvent event = outcome != null ? null : events.findById(id).orElse(null);
        if (outcome == null && event == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Este registro já foi desfeito.");
        }
        UUID clientId = outcome != null ? outcome.getClientId() : event.getClientId();
        Registration registration = outcome != null ? outcome.getRegistration() : event.getRegistration();
        if (registration == null || !registration.at().isAfter(clock.instant().minus(UNDO_WINDOW))) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Passou o prazo de 24 horas para desfazer: registre o certo no Histórico do cliente.");
        }
        Client client = clients.findByIdForUpdate(clientId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
        if (client.getStatus() != registration.after() || hasNewer(clientId, registration.at())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "O cliente já tem algo mais novo que este registro: não dá mais para desfazer.");
        }
        client.revertAnswer(registration.before());
        if (outcome == null) {
            events.delete(event);
            return;
        }
        if (outcome.isAddedDoNotContact()) {
            doNotContact.removeClient(clientId);
        }
        outcomes.delete(outcome);
    }

    private boolean hasNewer(UUID clientId, Instant registeredAt) {
        return jdbc.sql("""
                        select exists (select 1 from outcome where client_id = :id and registered_at > :at)
                            or exists (select 1 from client_event where client_id = :id and registered_at > :at)""")
                .param("id", clientId)
                .param("at", Timestamp.from(registeredAt))
                .query(Boolean.class)
                .single();
    }
}
