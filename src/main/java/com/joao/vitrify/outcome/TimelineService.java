package com.joao.vitrify.outcome;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.ClientStatus;
import com.joao.vitrify.proposal.ProposalLabels;
import com.joao.vitrify.proposal.Tier;
import com.joao.vitrify.shared.error.ApiException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Timeline do cliente (HANDOFF §4.6): tudo o que aconteceu, do cadastro ao resultado, lido das
 * tabelas de cada módulo — cadastro, vitrines, Fila do dia, envios (com os desfeitos), respostas,
 * notas, resultados e "não contatar". Mais recente primeiro.
 */
@Service
public class TimelineService {

    public enum Type { CADASTRO, VITRINE, FILA, CONTATO, RESPOSTA, NOTA, RESULTADO, NAO_CONTATAR }

    /**
     * @param undone envio desfeito em 10 s (aparece riscado)
     * @param auto   feito pelo sistema (ex.: "sem resposta" automático)
     */
    public record Event(Instant at, Type type, String title, String detail, boolean undone, boolean auto) {
    }

    public record Timeline(UUID clientId, ClientStatus status, int noResponseDays, Instant noResponseAt,
                           List<Event> events) {
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");
    private static final Locale PT_BR = Locale.of("pt", "BR");

    private final JdbcClient jdbc;
    private final ClientRepository clients;
    private final NoResponseJob noResponse;
    private final com.joao.vitrify.settings.SettingsService settings;

    TimelineService(JdbcClient jdbc, ClientRepository clients, NoResponseJob noResponse,
                    com.joao.vitrify.settings.SettingsService settings) {
        this.jdbc = jdbc;
        this.clients = clients;
        this.noResponse = noResponse;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public Timeline of(UUID clientId) {
        Client client = clients.findById(clientId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
        List<Event> events = new ArrayList<>();
        events.add(registration(client));
        events.addAll(showcases(clientId));
        events.addAll(queue(clientId));
        events.addAll(contacts(clientId));
        events.addAll(clientEvents(clientId));
        events.addAll(outcomes(clientId));
        events.addAll(doNotContact(client));
        events.sort(Comparator.comparing(Event::at).reversed());
        return new Timeline(clientId, client.getStatus(), settings.get().getNoResponseDays(),
                noResponse.deadlineFor(clientId, client.getStatus()), events);
    }

    private Event registration(Client client) {
        if (client.getSearchId() == null) {
            String origin = switch (client.getSource()) {
                case MAPS -> "Importado do Google Maps";
                case MANUAL -> "Cadastro manual";
            };
            return new Event(client.getCreatedAt(), Type.CADASTRO, origin, null, false, false);
        }
        String query = jdbc.sql("select text_query from search where id = :id")
                .param("id", client.getSearchId())
                .query(String.class)
                .optional()
                .orElse(null);
        return new Event(client.getCreatedAt(), Type.CADASTRO, "Importado do Google Maps",
                query == null ? null : "Busca: " + query, false, false);
    }

    private List<Event> showcases(UUID clientId) {
        return jdbc.sql("""
                        select version, min(created_at) as at from showcase where client_id = :id
                        group by version order by version""")
                .param("id", clientId)
                .query((rs, n) -> new Event(instant(rs, "at"), Type.VITRINE,
                        "Vitrines geradas (v" + rs.getInt("version") + ")", "Clássico, moderno e minimal", false, false))
                .list();
    }

    private List<Event> queue(UUID clientId) {
        return jdbc.sql("""
                        select q.queue_date, i.status, i.skip_reason, i.postpone_count, i.selection_reason,
                               coalesce(i.released_at, q.generated_at) as at
                        from daily_queue_item i join daily_queue q on q.id = i.queue_id
                        where i.client_id = :id and i.status <> 'ENVIADO'""")
                .param("id", clientId)
                .query((rs, n) -> {
                    LocalDate day = rs.getObject("queue_date", LocalDate.class);
                    String status = rs.getString("status");
                    String title = "Fila do dia " + DAY.format(day) + ": " + switch (status) {
                        case "NA_FILA" -> "na fila";
                        case "LIBERADO" -> "liberado para envio";
                        case "PULADO" -> "pulado";
                        case "ADIADO" -> "adiado (" + rs.getInt("postpone_count") + "×)";
                        default -> status.toLowerCase(Locale.ROOT);
                    };
                    String detail = "FIXADO".equals(rs.getString("selection_reason")) ? "Fixado por você" : null;
                    if (rs.getString("skip_reason") != null) {
                        detail = rs.getString("skip_reason");
                    }
                    return new Event(instant(rs, "at"), Type.FILA, title, detail, false,
                            !"FIXADO".equals(rs.getString("selection_reason")));
                })
                .list();
    }

    private List<Event> contacts(UUID clientId) {
        return jdbc.sql("""
                        select kind, sent_at, undone, locale, message_rendered, proposal_tier, proposal_setup,
                               proposal_monthly, proposal_currency
                        from contact_attempt
                        where client_id = :id""")
                .param("id", clientId)
                .query((rs, n) -> {
                    String title = switch (rs.getString("kind")) {
                        case "AMOSTRA" -> "Primeiro contato enviado (amostra)";
                        case "VIDEO" -> "Vídeo enviado";
                        case "PROPOSTA" -> "Proposta enviada: nível " + rs.getInt("proposal_tier") + ", "
                                + prices(rs.getBigDecimal("proposal_setup"), rs.getBigDecimal("proposal_monthly"),
                                        rs.getString("proposal_currency"));
                        default -> "Conversa aberta no WhatsApp";
                    };
                    boolean undone = rs.getBoolean("undone");
                    return new Event(instant(rs, "sent_at"), Type.CONTATO, undone ? title + " — desfeito" : title,
                            rs.getString("message_rendered"), undone, false);
                })
                .list();
    }

    private List<Event> clientEvents(UUID clientId) {
        return jdbc.sql("select kind, note, at from client_event where client_id = :id")
                .param("id", clientId)
                .query((rs, n) -> "RESPONDEU".equals(rs.getString("kind"))
                        ? new Event(instant(rs, "at"), Type.RESPOSTA, "Cliente respondeu", rs.getString("note"), false, false)
                        : new Event(instant(rs, "at"), Type.NOTA, "Nota", rs.getString("note"), false, false))
                .list();
    }

    private List<Event> outcomes(UUID clientId) {
        return jdbc.sql("""
                        select result, refusal_reason, refusal_note, deal_value, currency, tier, monthly_value,
                               chosen_template, decided_at, notes
                        from outcome where client_id = :id""")
                .param("id", clientId)
                .query((rs, n) -> {
                    String result = rs.getString("result");
                    List<String> details = new ArrayList<>();
                    String title = switch (result) {
                        case "AMOSTRA_ACEITA" -> "Amostra aceita";
                        case "FECHADO" -> {
                            String prices = prices(rs.getBigDecimal("deal_value"), rs.getBigDecimal("monthly_value"),
                                    rs.getString("currency"));
                            yield prices.isEmpty() ? "Fechou" : "Fechou: " + prices;
                        }
                        case "RECUSOU" -> "Recusou: " + OutcomeService.label(
                                Outcome.RefusalReason.valueOf(rs.getString("refusal_reason")));
                        case "SEM_WHATSAPP" -> "WhatsApp não disponível";
                        default -> "Sem resposta";
                    };
                    if (rs.getString("refusal_note") != null) {
                        details.add(rs.getString("refusal_note"));
                    }
                    Tier.of(rs.getInt("tier")).ifPresent(tier -> details.add("Nível " + tier.number() + ": "
                            + ProposalLabels.forLocale(ProposalLabels.OWNER_LOCALE).name(tier)));
                    if (rs.getString("chosen_template") != null) {
                        details.add("Modelo escolhido: " + rs.getString("chosen_template"));
                    }
                    if (rs.getString("notes") != null) {
                        details.add(rs.getString("notes"));
                    }
                    boolean auto = "SEM_RESPOSTA".equals(result)
                            && rs.getString("notes") != null && rs.getString("notes").startsWith("Automático");
                    return new Event(instant(rs, "decided_at"), Type.RESULTADO, title,
                            details.isEmpty() ? null : String.join(" · ", details), false, auto);
                })
                .list();
    }

    private List<Event> doNotContact(Client client) {
        return jdbc.sql("""
                        select reason, created_at from do_not_contact
                        where phone_e164 = :phone or (cast(:place as varchar) is not null and place_id = :place)""")
                .param("phone", client.getPhoneE164())
                .param("place", client.getPlaceId())
                .query((rs, n) -> new Event(instant(rs, "created_at"), Type.NAO_CONTATAR,
                        "Entrou na lista \"não contatar\"", rs.getString("reason"), false, false))
                .list();
    }

    /** "R$ 497,00 + R$ 69,00/mês": só a parte que é cobrada. */
    private static String prices(BigDecimal setup, BigDecimal monthly, String currency) {
        List<String> parts = new ArrayList<>();
        if (setup != null) {
            parts.add(money(setup, currency));
        }
        if (monthly != null && monthly.signum() > 0) {
            parts.add(money(monthly, currency) + "/mês");
        }
        return String.join(" + ", parts);
    }

    private static String money(BigDecimal value, String currency) {
        NumberFormat format = NumberFormat.getCurrencyInstance(PT_BR);
        try {
            format.setCurrency(Currency.getInstance(currency));
        } catch (RuntimeException e) {
            // moeda desconhecida: fica o símbolo padrão
        }
        // pt-BR separa "R$" do valor com espaço não separável: na tela basta o espaço comum.
        return format.format(value).replace(' ', ' ').replace(' ', ' ');
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }
}
