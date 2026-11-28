package com.joao.vitrify.search;

import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.outreach.contact.FirstContactRecorded;
import com.joao.vitrify.outreach.contact.FirstContactUndone;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * known_place (HANDOFF §4.2, item 6): o único dado do Google que pode ficar para sempre é o
 * place_id. Guarda o que já aconteceu com cada negócio para a tela de resultados marcar
 * "já contatado em 12/11" e ninguém ser abordado duas vezes.
 *
 * <p>Status só sobe (VISTO → DESCARTADO → IMPORTADO → CONTATADO); o "desfazer" do primeiro
 * contato é a única volta (CONTATADO → IMPORTADO).
 */
@Component
public class KnownPlaces {

    public enum Status { VISTO, DESCARTADO, IMPORTADO, CONTATADO }

    public record Known(Status status, Instant firstSeenAt, Instant lastStatusAt, UUID clientId) {
    }

    private final JdbcClient jdbc;
    private final ClientRepository clients;
    private final Clock clock;

    KnownPlaces(JdbcClient jdbc, ClientRepository clients, Clock clock) {
        this.jdbc = jdbc;
        this.clients = clients;
        this.clock = clock;
    }

    /** Antes de gravar uma página: o que já se sabia destes lugares (para "visto antes"). */
    public Map<String, Known> find(Collection<String> placeIds) {
        Map<String, Known> known = new HashMap<>();
        if (placeIds.isEmpty()) {
            return known;
        }
        jdbc.sql("""
                        select place_id, last_status, first_seen_at, last_status_at, client_id
                        from known_place where place_id in (:ids)""")
                .param("ids", placeIds)
                .query((rs, n) -> known.put(rs.getString(1), new Known(Status.valueOf(rs.getString(2)),
                        rs.getTimestamp(3).toInstant(), rs.getTimestamp(4).toInstant(),
                        rs.getObject(5, UUID.class))))
                .list();
        return known;
    }

    /** Apareceu numa busca: registra se ainda não conhecia (não rebaixa quem já foi contatado). */
    public void seen(String placeId) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into known_place (place_id, first_seen_at, last_status, last_status_at)
                        values (:id, :now, 'VISTO', :now) on conflict (place_id) do nothing""")
                .param("id", placeId)
                .param("now", now)
                .update();
    }

    /** Sobe o status (nunca desce): descartar um lugar já contatado não apaga o "contatado". */
    public void mark(String placeId, Status status, UUID clientId) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into known_place (place_id, first_seen_at, last_status, last_status_at, client_id)
                        values (:id, :now, :status, :now, :client)
                        on conflict (place_id) do update
                           set last_status = excluded.last_status, last_status_at = excluded.last_status_at,
                               client_id = coalesce(excluded.client_id, known_place.client_id)
                         where array_position(array['VISTO','DESCARTADO','IMPORTADO','CONTATADO'], excluded.last_status)
                            >= array_position(array['VISTO','DESCARTADO','IMPORTADO','CONTATADO'], known_place.last_status)""")
                .param("id", placeId)
                .param("now", now)
                .param("status", status.name())
                .param("client", new SqlParameterValue(Types.OTHER, clientId))
                .update();
    }

    /** Primeiro contato registrado (qualquer tela): o negócio vira "contatado". */
    @EventListener
    void onFirstContact(FirstContactRecorded event) {
        clients.findById(event.clientId())
                .filter(client -> client.getPlaceId() != null)
                .ifPresent(client -> mark(client.getPlaceId(), Status.CONTATADO, client.getId()));
    }

    /** Desfeito em 10 s: volta a ser só "importado". */
    @EventListener
    void onFirstContactUndone(FirstContactUndone event) {
        clients.findById(event.clientId())
                .filter(client -> client.getPlaceId() != null)
                .ifPresent(client -> jdbc.sql("""
                                update known_place set last_status = 'IMPORTADO', last_status_at = :now
                                where place_id = :id and last_status = 'CONTATADO'""")
                        .param("now", Timestamp.from(clock.instant()))
                        .param("id", client.getPlaceId())
                        .update());
    }
}
