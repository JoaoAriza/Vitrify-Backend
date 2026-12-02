package com.joao.vitrify.proposal;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.outreach.contact.ContactAttempt;
import com.joao.vitrify.outreach.contact.ContactService;
import com.joao.vitrify.outreach.contact.ProposalTerms;
import com.joao.vitrify.outreach.template.MessageComposer;
import com.joao.vitrify.outreach.template.MessageRenderer;
import com.joao.vitrify.outreach.template.MessageTemplate;
import com.joao.vitrify.outreach.template.MessageTemplateService;
import com.joao.vitrify.outreach.template.TemplatePurpose;
import com.joao.vitrify.settings.SettingsService;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import com.joao.vitrify.shared.i18n.CountryInfo;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proposta de preço pelo WhatsApp: o nível escolhido, o que ele inclui e os valores, no idioma
 * e na moeda do cliente. O envio é assistido, como todos (abre a conversa com o texto pronto).
 *
 * <p>Só depois que o cliente respondeu: mandar preço para quem ainda não falou nada é a cara de
 * spam que o resto do Vitrify evita. Vale também para quem já fechou — é a venda do próximo nível.
 */
@Service
public class ProposalService {

    /** Moeda quando o país não está em country_locale. */
    static final String FALLBACK_CURRENCY = "USD";

    /** @param price a faixa do país do cliente; nula se ele não tem tabela (ou este nível não tem preço) */
    public record TierOption(int number, String name, List<String> items, String trigger, String infraCost,
                             PriceTable.Price price) {
    }

    public record LastProposal(int tier, BigDecimal setup, BigDecimal monthly, String currency, Instant sentAt) {
    }

    /**
     * @param hasPriceTable false: o país não tem tabela; os valores são digitados na hora
     * @param last          a última proposta enviada (o fechamento começa por ela)
     * @param blockers      por que a proposta não pode sair agora
     */
    public record Options(String locale, String countryName, String currency, boolean hasPriceTable,
                          int suggestedTier, String suggestionReason, List<TierOption> tiers, LastProposal last,
                          List<String> blockers) {
    }

    /** setup/monthly nulos ou zero = não cobra essa parte (as duas vazias não dá). */
    public record ProposalRequest(Integer tier, BigDecimal setup, BigDecimal monthly) {
    }

    public record Preview(String message, List<String> blockers) {
    }

    private record Draft(Client client, ProposalTerms terms, MessageTemplate template, String message,
                         List<String> blockers) {
    }

    private final ClientRepository clients;
    private final PriceTable prices;
    private final CountryCatalog countries;
    private final MessageTemplateService templates;
    private final MessageComposer composer;
    private final SettingsService settings;
    private final ContactService contacts;

    ProposalService(ClientRepository clients, PriceTable prices, CountryCatalog countries,
                    MessageTemplateService templates, MessageComposer composer, SettingsService settings,
                    ContactService contacts) {
        this.clients = clients;
        this.prices = prices;
        this.countries = countries;
        this.templates = templates;
        this.composer = composer;
        this.settings = settings;
        this.contacts = contacts;
    }

    @Transactional(readOnly = true)
    public Options options(UUID clientId) {
        Client client = find(clientId);
        Optional<PriceTable.CountryPrices> table = prices.find(client.getCountryCode());
        ProposalLabels labels = ProposalLabels.forLocale(ProposalLabels.OWNER_LOCALE);
        Tier.Suggestion suggestion = Tier.suggestedFor(client.getCategory());
        List<TierOption> tiers = Arrays.stream(Tier.values())
                .map(t -> new TierOption(t.number(), labels.name(t), labels.items(t), t.trigger(), t.infraCost(),
                        table.flatMap(p -> p.price(t.number())).orElse(null)))
                .toList();
        return new Options(client.getLocale(),
                countries.find(client.getCountryCode()).map(CountryInfo::name).orElse(client.getCountryCode()),
                currency(client, table), table.isPresent(), suggestion.tier().number(), suggestion.reason(), tiers,
                contacts.lastProposal(clientId).map(ProposalService::toLast).orElse(null), blockers(client));
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID clientId, ProposalRequest request) {
        Draft draft = draft(clientId, request);
        return new Preview(draft.message(), draft.blockers());
    }

    @Transactional
    public ContactService.Sent send(UUID clientId, ProposalRequest request) {
        Draft draft = draft(clientId, request);
        if (!draft.blockers().isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, String.join(" ", draft.blockers()));
        }
        return contacts.recordProposal(draft.client(), draft.template().getId(), draft.message(), draft.terms());
    }

    private Draft draft(UUID clientId, ProposalRequest request) {
        Client client = find(clientId);
        Map<String, String> errors = new LinkedHashMap<>();
        Tier tier = request.tier() == null ? null : Tier.of(request.tier()).orElse(null);
        if (tier == null) {
            errors.put("tier", "Escolha o nível.");
        }
        BigDecimal setup = amount(request.setup(), "setup", errors);
        BigDecimal monthly = amount(request.monthly(), "monthly", errors);
        if (setup == null && monthly == null && !errors.containsKey("setup") && !errors.containsKey("monthly")) {
            errors.put("setup", "Informe a criação, a mensalidade ou as duas.");
        }
        if (!errors.isEmpty()) {
            throw ApiException.invalidFields(errors);
        }
        ProposalTerms terms = new ProposalTerms(tier.number(), setup, monthly,
                currency(client, prices.find(client.getCountryCode())));
        List<String> blockers = new ArrayList<>(blockers(client));
        Optional<MessageTemplate> template = templates.defaultFor(client.getLocale(), TemplatePurpose.PROPOSTA);
        String message = null;
        if (template.isEmpty()) {
            blockers.add("Não há template padrão de proposta em " + client.getLocale()
                    + ". Crie um em Configurações.");
        } else {
            try {
                message = composer.compose(template.get().getBody(), client, settings.get(), "",
                        variables(client, tier, terms));
            } catch (ApiException e) {
                blockers.add(e.getMessage());
            }
        }
        return new Draft(client, terms, template.orElse(null), message, List.copyOf(blockers));
    }

    private static Map<String, String> variables(Client client, Tier tier, ProposalTerms terms) {
        ProposalLabels labels = ProposalLabels.forLocale(client.getLocale());
        List<String> values = new ArrayList<>();
        if (terms.setup() != null) {
            values.add(labels.setup(money(terms.setup(), terms, client)));
        }
        if (terms.monthly() != null) {
            values.add(labels.monthly(money(terms.monthly(), terms, client)));
        }
        return Map.of(
                MessageRenderer.PACOTE, labels.name(tier),
                MessageRenderer.ITENS, labels.items(tier).stream().map(i -> "• " + i).collect(Collectors.joining("\n")),
                MessageRenderer.VALORES, String.join("\n", values));
    }

    private static String money(BigDecimal value, ProposalTerms terms, Client client) {
        return ClientMoney.format(value, terms.currency(), client.getLocale(), client.getCountryCode());
    }

    /** Lista "não contatar", primeiro contato feito e cliente que já respondeu. */
    private List<String> blockers(Client client) {
        List<String> blockers = new ArrayList<>(contacts.conversationBlockers(client));
        switch (client.getStatus()) {
            case ENVIADO, SEM_RESPOSTA -> blockers.add(
                    "O cliente ainda não respondeu. Quando ele responder, registre no Histórico e mande a proposta.");
            case RECUSOU -> blockers.add(
                    "Este cliente recusou. Se ele voltou atrás, registre o novo resultado no Histórico.");
            default -> {
                // antes do primeiro contato já tem o seu aviso; depois da resposta, pode
            }
        }
        return List.copyOf(blockers);
    }

    private String currency(Client client, Optional<PriceTable.CountryPrices> table) {
        return table.map(PriceTable.CountryPrices::currency)
                .or(() -> countries.find(client.getCountryCode()).map(CountryInfo::currency))
                .filter(c -> !c.isBlank())
                .orElse(FALLBACK_CURRENCY);
    }

    private static BigDecimal amount(BigDecimal value, String field, Map<String, String> errors) {
        if (value == null || value.signum() == 0) {
            return null;
        }
        if (value.signum() < 0 || value.compareTo(PriceTable.MAX) > 0) {
            errors.put(field, "Valor entre 0 e 9.999.999.999,99.");
            return null;
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static LastProposal toLast(ContactAttempt attempt) {
        ProposalTerms terms = attempt.getProposal();
        return new LastProposal(terms.tier(), terms.setup(), terms.monthly(), terms.currency(), attempt.getSentAt());
    }

    private Client find(UUID id) {
        return clients.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
    }
}
