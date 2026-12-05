package com.joao.vitrify.outcome;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.ClientStatus;
import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.proposal.Tier;
import com.joao.vitrify.settings.SettingsService;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import com.joao.vitrify.shared.i18n.CountryInfo;
import com.joao.vitrify.showcase.TemplateCode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resultado e resposta (HANDOFF §4.6): registra amostra aceita / fechou / recusou (com motivo,
 * valor e modelo escolhido) / WhatsApp não disponível, "respondeu" e notas — e anda o funil do
 * cliente.
 */
@Service
public class OutcomeService {

    /** Moeda quando o país não está em country_locale (decisão em aberto no HANDOFF §13). */
    static final String FALLBACK_CURRENCY = "BRL";
    static final BigDecimal MAX_DEAL = new BigDecimal("9999999999.99");

    /**
     * PUT /api/clients/{id}/outcome. decidedOn null = agora.
     *
     * @param dealValue    criação, pagamento único
     * @param tier         nível vendido, de 1 a 5 (opcional)
     * @param monthlyValue mensalidade combinada (opcional; 0 = sem mensalidade)
     */
    public record OutcomeRequest(
            Outcome.Result result,
            LocalDate decidedOn,
            Outcome.RefusalReason refusalReason,
            String refusalNote,
            BigDecimal dealValue,
            String currency,
            Integer tier,
            BigDecimal monthlyValue,
            TemplateCode chosenTemplate,
            String notes,
            Boolean addToDoNotContact) {
    }

    private final OutcomeRepository outcomes;
    private final ClientEventRepository events;
    private final ClientRepository clients;
    private final DoNotContactService doNotContact;
    private final CountryCatalog countries;
    private final SettingsService settings;
    private final Clock clock;

    OutcomeService(OutcomeRepository outcomes, ClientEventRepository events, ClientRepository clients,
                   DoNotContactService doNotContact, CountryCatalog countries, SettingsService settings, Clock clock) {
        this.outcomes = outcomes;
        this.events = events;
        this.clients = clients;
        this.doNotContact = doNotContact;
        this.countries = countries;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional
    public Outcome register(UUID clientId, OutcomeRequest request) {
        Client client = find(clientId);
        if (!client.wasContacted()) {
            throw new ApiException(HttpStatus.CONFLICT, "Registre o resultado depois do primeiro contato.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        Outcome.Result result = request.result();
        if (result == null) {
            errors.put("result", "Escolha o resultado.");
        } else if (result == Outcome.Result.SEM_RESPOSTA) {
            errors.put("result", "\"Sem resposta\" é automático depois de " + settings.get().getNoResponseDays()
                    + " dias sem atualização.");
        }
        Instant decidedAt = decidedAt(request.decidedOn(), errors);
        String refusalNote = trim(request.refusalNote(), 2000);
        String notes = trim(request.notes(), 2000);
        Outcome.RefusalReason reason = null;
        BigDecimal value = null;
        BigDecimal monthly = null;
        Integer tier = null;
        String currency = null;
        TemplateCode chosen = null;
        if (result == Outcome.Result.RECUSOU) {
            reason = request.refusalReason();
            if (reason == null) {
                errors.put("refusalReason", "Escolha o motivo da recusa.");
            } else if (reason == Outcome.RefusalReason.OUTRO && refusalNote == null) {
                errors.put("refusalNote", "Descreva o motivo.");
            }
        } else if (result == Outcome.Result.FECHADO) {
            value = amount(request.dealValue(), "dealValue", errors);
            monthly = amount(request.monthlyValue(), "monthlyValue", errors);
            tier = request.tier();
            if (tier != null && Tier.of(tier).isEmpty()) {
                errors.put("tier", "O nível vai de 1 a 5.");
            }
            currency = currency(request.currency(), client, errors);
            chosen = request.chosenTemplate();
        } else if (result == Outcome.Result.AMOSTRA_ACEITA) {
            chosen = request.chosenTemplate();
        }
        if (!errors.isEmpty()) {
            throw ApiException.invalidFields(errors);
        }

        Outcome outcome = outcomes.save(new Outcome(clientId, result, reason,
                reason == null ? null : refusalNote, value, value == null && monthly == null ? null : currency,
                chosen, decidedAt, notes).withPlan(tier, monthly));
        client.applyOutcome(ClientStatus.valueOf(result.name()));
        if (result == Outcome.Result.RECUSOU && Boolean.TRUE.equals(request.addToDoNotContact())) {
            doNotContact.addClient(clientId, "Recusou: " + label(reason));
        }
        return outcome;
    }

    /** "Respondeu": o funil anda e o relógio do "sem resposta" zera. */
    @Transactional
    public ClientEvent responded(UUID clientId, String note) {
        Client client = find(clientId);
        if (!client.wasContacted()) {
            throw new ApiException(HttpStatus.CONFLICT, "Ainda não houve primeiro contato com este cliente.");
        }
        ClientEvent event = events.save(new ClientEvent(clientId, ClientEvent.Kind.RESPONDEU, trim(note, 2000),
                clock.instant()));
        client.markResponded();
        return event;
    }

    @Transactional
    public ClientEvent note(UUID clientId, String text) {
        find(clientId);
        String note = trim(text, 2000);
        if (note == null) {
            throw ApiException.invalidFields(Map.of("note", "Escreva a nota."));
        }
        return events.save(new ClientEvent(clientId, ClientEvent.Kind.NOTA, note, clock.instant()));
    }

    // ── Apoio ───────────────────────────────────────────────────────────────

    /** Hoje (ou sem data) = agora; outro dia = meio-dia daquele dia no meu fuso. Futuro não vale. */
    private Instant decidedAt(LocalDate day, Map<String, String> errors) {
        Instant now = clock.instant();
        if (day == null) {
            return now;
        }
        ZoneId zone = settings.get().ownerZone();
        LocalDate today = now.atZone(zone).toLocalDate();
        if (day.isAfter(today)) {
            errors.put("decidedOn", "A data não pode ser no futuro.");
            return now;
        }
        return day.equals(today) ? now : day.atTime(LocalTime.NOON).atZone(zone).toInstant();
    }

    private static BigDecimal amount(BigDecimal value, String field, Map<String, String> errors) {
        if (value == null) {
            return null;
        }
        if (value.signum() < 0 || value.compareTo(MAX_DEAL) > 0) {
            errors.put(field, "Valor entre 0 e 9.999.999.999,99.");
            return null;
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private String currency(String requested, Client client, Map<String, String> errors) {
        String code = requested == null || requested.isBlank() ? null : requested.trim().toUpperCase(Locale.ROOT);
        if (code == null) {
            return countries.find(client.getCountryCode())
                    .map(CountryInfo::currency)
                    .filter(c -> c != null && !c.isBlank())
                    .orElse(FALLBACK_CURRENCY);
        }
        try {
            java.util.Currency.getInstance(code);
            return code;
        } catch (IllegalArgumentException e) {
            errors.put("currency", "Moeda inválida (use o código ISO, ex.: BRL, EUR, USD).");
            return null;
        }
    }

    static String label(Outcome.RefusalReason reason) {
        return switch (reason) {
            case JA_TEM_SITE -> "já tem site";
            case PRECO -> "preço";
            case SEM_INTERESSE -> "sem interesse";
            case SEM_TEMPO_AGORA -> "sem tempo agora";
            case NAO_E_O_DONO -> "não é o dono";
            case BLOQUEOU_OU_DENUNCIOU -> "bloqueou ou denunciou";
            case OUTRO -> "outro";
        };
    }

    private Client find(UUID id) {
        return clients.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
    }

    private static String trim(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
