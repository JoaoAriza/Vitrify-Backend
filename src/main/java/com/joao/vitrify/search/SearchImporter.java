package com.joao.vitrify.search;

import com.joao.vitrify.client.GoogleFacts;
import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.search.places.PlaceDetails;
import com.joao.vitrify.search.places.PlacesClient;
import com.joao.vitrify.search.web.WebPresence;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientDtos.ClientRequest;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.ClientService;
import com.joao.vitrify.client.theme.FontPair;
import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.client.theme.ThemeMode;
import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.outreach.phone.PhoneInfo;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.search.web.WebPresence;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.web.Urls;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * "Importar" (HANDOFF §4.2, passo 5): o resultado vira cliente MAPS pré-preenchido — nome,
 * endereço, cidade, telefone, site/redes e horário —, sem nova chamada ao Google. O resto
 * (tema, foto, serviços) eu completo no cadastro. Em lote, cada um numa transação própria:
 * um que falha não desfaz os outros.
 */
@Component
class SearchImporter {

    private static final Logger log = LoggerFactory.getLogger(SearchImporter.class);

    /** Tema inicial neutro: as paletas por categoria ficam a um clique no cadastro. */
    static final Theme DEFAULT_THEME = new Theme("#0f766e", null, null, ThemeMode.LIGHT, FontPair.MODERNA);

    /** Resultado de um item. clientId != null = importado (ou já estava). */
    record Outcome(UUID resultId, String businessName, UUID clientId, boolean alreadyImported, String error) {
    }

    private final SearchRepository searches;
    private final SearchResultRepository results;
    private final ClientRepository clients;
    private final ClientService clientService;
    private final DoNotContactService doNotContact;
    private final PhoneNumbers phones;
    private final KnownPlaces known;
    private final WebChecks webChecks;
    private final PlacesClient places;
    private final DeadSites deadSites;
    private final TransactionTemplate tx;

    SearchImporter(SearchRepository searches, SearchResultRepository results, ClientRepository clients,
                   ClientService clientService, DoNotContactService doNotContact, PhoneNumbers phones,
                   KnownPlaces known, WebChecks webChecks, PlacesClient places, DeadSites deadSites,
                   PlatformTransactionManager transactions) {
        this.searches = searches;
        this.results = results;
        this.clients = clients;
        this.clientService = clientService;
        this.doNotContact = doNotContact;
        this.phones = phones;
        this.known = known;
        this.webChecks = webChecks;
        this.places = places;
        this.deadSites = deadSites;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Um só: erro vira 409 com o motivo (a tela mostra ao lado do resultado). */
    Outcome importOne(UUID searchId, UUID resultId) {
        Outcome outcome = attempt(searchId, resultId);
        if (outcome.error() != null) {
            throw new ApiException(HttpStatus.CONFLICT, outcome.error());
        }
        return outcome;
    }

    List<Outcome> importMany(UUID searchId, List<UUID> resultIds) {
        List<Outcome> outcomes = new ArrayList<>();
        for (UUID resultId : resultIds.stream().distinct().toList()) {
            outcomes.add(attempt(searchId, resultId));
        }
        return outcomes;
    }

    private Outcome attempt(UUID searchId, UUID resultId) {
        // Fora da transação: a chamada ao Google não segura conexão do banco.
        PlaceDetails details = detailsIfNew(searchId, resultId);
        try {
            recheckDeadSite(searchId, resultId, details);
            return tx.execute(status -> importInTransaction(searchId, resultId, details));
        } catch (ApiException e) {
            String name = results.findById(resultId).map(SearchResult::getDisplayName).orElse(null);
            if (e.getStatus() == HttpStatus.NOT_FOUND) {
                throw e;
            }
            return new Outcome(resultId, name, null, false, e.getMessage());
        }
    }

    /**
     * Os detalhes do lugar (comodidades da aba "Sobre", nota e horário) — 1 consulta, só quando a
     * importação vai mesmo criar um cadastro. Sem chave, sem cota ou com erro do Google, importa
     * do mesmo jeito, sem as comodidades (dá para marcar à mão no cadastro).
     */
    private PlaceDetails detailsIfNew(UUID searchId, UUID resultId) {
        if (!places.isConfigured()) {
            return null;
        }
        SearchResult result = results.findById(resultId).filter(r -> r.getSearchId().equals(searchId)).orElse(null);
        if (result == null || result.getPhoneInternational() == null
                || (result.getImportedClientId() != null && clients.existsById(result.getImportedClientId()))
                || clients.findFirstByPlaceId(result.getPlaceId()).isPresent()) {
            return null;
        }
        try {
            return places.details(result.getPlaceId(), searchId);
        } catch (ApiException | PlacesClient.PlacesException e) {
            log.warn("Importação sem os detalhes do lugar (comodidades e nota): {}", e.getMessage());
            return null;
        }
    }

    /**
     * O resultado pode ter semanas, e a mensagem vai dizer que o site dele não abre. Confere o link que o
     * Google tem agora e o DNS: se tiraram o link, segue como sem site; se há um site que existe, para aqui e
     * diz por quê (importar de novo cria o cadastro como o de quem tem site).
     */
    private void recheckDeadSite(UUID searchId, UUID resultId, PlaceDetails details) {
        SearchResult result = results.findById(resultId).filter(r -> r.getSearchId().equals(searchId)).orElse(null);
        if (result == null || !result.isSiteDead() || clients.findFirstByPlaceId(result.getPlaceId()).isPresent()) {
            return;
        }
        String before = result.getWebsiteUri();
        String now = details == null ? before : details.websiteUri();
        if (deadSites.recheck(resultId, now) != LeadScore.WebsiteKind.SITE) {
            return;
        }
        String host = Urls.displayHost(now).orElse(now);
        throw conflict(Urls.sameHost(before, now)
                ? "O endereço do site (" + host + ") voltou a existir. Abra o link antes de falar com este negócio."
                : "O Google agora mostra outro site (" + host + "): este negócio parece já ter resolvido.");
    }

    private Outcome importInTransaction(UUID searchId, UUID resultId, PlaceDetails details) {
        Search search = searches.findById(searchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Busca não encontrada."));
        SearchResult result = results.findById(resultId)
                .filter(r -> r.getSearchId().equals(searchId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Resultado não encontrado."));

        if (result.getImportedClientId() != null && clients.existsById(result.getImportedClientId())) {
            return new Outcome(resultId, result.getDisplayName(), result.getImportedClientId(), true, null);
        }
        Optional<Client> existing = clients.findFirstByPlaceId(result.getPlaceId());
        if (existing.isPresent()) {
            // Importado por outra busca: liga este resultado ao cadastro que já existe.
            result.markImported(existing.get().getId());
            known.mark(result.getPlaceId(), KnownPlaces.Status.IMPORTADO, existing.get().getId());
            return new Outcome(resultId, result.getDisplayName(), existing.get().getId(), true, null);
        }
        if (result.getPhoneInternational() == null) {
            throw conflict("Sem telefone no Google: dá para cadastrar à mão se você conseguir o número.");
        }
        PhoneInfo phone = phones.inspect(result.getPhoneInternational(), search.getCountryCode());
        if (doNotContact.isBlocked(phone.valid() ? phone.e164() : null, result.getPlaceId())) {
            throw conflict("Este negócio está na lista \"não contatar\".");
        }

        ClientRequest request = requestFrom(search, result, details,
                webChecks.find(List.of(result.getPlaceId())).get(result.getPlaceId()));
        UUID clientId;
        try {
            clientId = clientService.createFromMaps(request, result.getPlaceId(), searchId, facts(result, details)).id();
        } catch (ApiException e) {
            String reason = e.getFieldErrors() == null || e.getFieldErrors().isEmpty()
                    ? e.getMessage() : String.join(" ", e.getFieldErrors().values());
            throw conflict("Não deu para importar: " + reason);
        }
        result.markImported(clientId);
        known.mark(result.getPlaceId(), KnownPlaces.Status.IMPORTADO, clientId);
        return new Outcome(resultId, result.getDisplayName(), clientId, false, null);
    }

    /** Nota e link do Maps: dos detalhes (mais novos) ou, sem eles, do resultado da busca. */
    static GoogleFacts facts(SearchResult result, PlaceDetails details) {
        BigDecimal rating = details != null && details.rating() != null
                ? BigDecimal.valueOf(details.rating()).setScale(1, RoundingMode.HALF_UP)
                : result.getRating();
        Integer count = details != null && details.userRatingCount() != null
                ? details.userRatingCount() : result.getRatingCount();
        String mapsUri = details != null && details.googleMapsUri() != null
                ? details.googleMapsUri() : result.getGoogleMapsUri();
        return new GoogleFacts(rating, count, SearchWriter.cut(mapsUri, 2048));
    }

    /**
     * O cadastro pré-preenchido: o que o Google deu, o que a busca sabe (país, categoria) e, no que o
     * Google não tem, o site e as redes que a verificação na web achou com certeza. O que ficou para
     * conferir não entra: iria parar na vitrine o link de outro negócio. O link de um site fora do ar também
     * não vai para a vitrine: fica à parte, para a mensagem.
     */
    static ClientRequest requestFrom(Search search, SearchResult result, PlaceDetails details, WebChecks.Check web) {
        String website = null;
        String deadWebsite = null;
        String instagram = null;
        String facebook = null;
        if (result.getWebsiteUri() != null) {
            String host = LeadScore.host(result.getWebsiteUri());
            if (host != null && (host.equals("instagram.com") || host.endsWith(".instagram.com"))) {
                instagram = result.getWebsiteUri();
            } else if (host != null && (host.equals("facebook.com") || host.endsWith(".facebook.com")
                    || host.equals("fb.com") || host.equals("fb.me"))) {
                facebook = result.getWebsiteUri();
            } else if (result.googleKind() == LeadScore.WebsiteKind.DEAD) {
                deadWebsite = result.getWebsiteUri();
            } else if (!LeadScore.isWhatsapp(host)) {
                // Um wa.me no lugar do site não é site: o WhatsApp já é o botão principal da vitrine.
                website = result.getWebsiteUri();
            }
        }
        if (web != null) {
            // O Linktree da ficha só fica se ele não tiver um site de verdade.
            String site = Urls.sameHost(sureUrl(web.website()), deadWebsite) ? null : sureUrl(web.website());
            website = website == null || site != null && WebPresence.isBioLink(website) ? site : website;
            instagram = instagram != null ? instagram : sureUrl(web.instagram());
            facebook = facebook != null ? facebook : sureUrl(web.facebook());
        }
        Map<Weekday, List<TimeRange>> openingHours = openingHours(result, details);
        return new ClientRequest(
                SearchWriter.cut(result.getDisplayName(), 200),
                capitalize(search.getCategoryLabel()),
                search.getCountryCode(),
                result.getRegion() != null ? result.getRegion() : search.getRegion(),
                result.getLocality() != null ? result.getLocality() : search.getCity(),
                result.getFormattedAddress(),
                result.getPhoneInternational(),
                null, null, website, instagram, facebook, null, null, List.of(),
                openingHours, null, null, DEFAULT_THEME, null, null,
                details == null ? List.of() : details.amenities(), null, null, null, null, null, null,
                servesAtCustomer(details), deadWebsite,
                openingHours == null && (details == null || details.regularOpeningHours() == null));
    }

    /**
     * O horário que o Google mostra hoje ou, sem ele, o do dia da busca. Só quem não tem nem um nem outro conta
     * como "ficha sem horário": a mensagem vai afirmar isso, e na dúvida sai a normal.
     */
    private static Map<Weekday, List<TimeRange>> openingHours(SearchResult result, PlaceDetails details) {
        Map<Weekday, List<TimeRange>> today = details == null ? null
                : SearchWriter.openingHours(details.regularOpeningHours());
        return today != null ? today : result.getOpeningHours();
    }

    /**
     * O Google só marca quem esconde o endereço ("pure service area business"). Eletricista e encanador
     * com endereço no Maps também vão até o cliente: sem a marca, quem decide é o ramo (null).
     */
    static Boolean servesAtCustomer(PlaceDetails details) {
        return details != null && Boolean.TRUE.equals(details.pureServiceAreaBusiness()) ? Boolean.TRUE : null;
    }

    private static String sureUrl(WebPresence.Link link) {
        return WebChecks.Check.isSure(link) ? link.url() : null;
    }

    private static String capitalize(String label) {
        String trimmed = label.trim();
        return trimmed.isEmpty() ? trimmed : trimmed.substring(0, 1).toUpperCase(Locale.ROOT) + trimmed.substring(1);
    }

    private static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, message);
    }
}
