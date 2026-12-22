package com.joao.vitrify.search;

import com.joao.vitrify.client.ClientDtos.ClientResponse;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.search.web.SiteReader;
import com.joao.vitrify.search.web.WebPresence;
import com.joao.vitrify.search.web.WebPresence.Bio;
import com.joao.vitrify.search.web.WebPresence.Business;
import com.joao.vitrify.search.web.WebPresence.Found;
import com.joao.vitrify.search.web.WebPresence.Page;
import com.joao.vitrify.search.web.WebSearchClient;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import com.joao.vitrify.shared.i18n.CountryInfo;
import com.joao.vitrify.shared.web.SiteDns;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Verificação na web, depois de toda busca: quem parece não ter site na ficha do Google é pesquisado
 * na web pelo nome, porque muito negócio tem site ou Instagram e não ligou ao Maps. Achou o site com
 * certeza → o resultado passa a contar como "tem site" (sai do "só sem site" e perde os pontos).
 *
 * <p>O que a busca não mostra eu tento sem gastar consulta: o site no Linktree dele e os endereços que o site
 * teria com o nome dele (azlandrivingschool.com), que só são certeza com o telefone dele na página.
 *
 * <p>Quem tem o site fora do ar ({@link DeadSites}) também entra: pode ter só trocado de endereço.
 *
 * <p>Uma consulta por negócio (duas se a primeira volta quase vazia), com a trava de cota; o que já foi
 * verificado há menos de 30 dias é reaproveitado. Se algo falha (chave, créditos, rede), para e mostra o motivo: a busca não é afetada.
 * Quem responde é a Tavily; acabou o crédito ou o limite dela, a Exa, se houver chave (ver {@link WebSearchClient}).
 */
@Component
class WebChecker {

    /** Uma cidade inteira pode trazer centenas: o resto eu mando verificar pelo botão. */
    static final int AUTOMATIC_MAX = 60;
    static final int BUTTON_MAX = 200;
    private static final int MAX_QUERY = 400;
    /** Uma busca normal traz de 10 a 20. */
    private static final int FEW_RESULTS = 5;

    enum State {
        /** Faltam as duas chaves no .env (TAVILY_API_KEY e EXA_API_KEY). */
        NO_KEY,
        /** Limite 0 em Configurações (nos serviços que têm chave). */
        OFF,
        ON
    }

    /**
     * O andamento numa busca. toConfirm = com algum endereço para eu conferir; byExa = verificados pela
     * Exa, a reserva; via = quem responde a próxima pergunta (null com a verificação desligada).
     */
    record Progress(State state, boolean running, int checked, int pending, int sites, int toConfirm, String error,
                    int byExa, WebSearchClient.Provider via) {
    }

    /** O que achei para um cliente do cadastro. */
    record ClientCheck(WebPresence.Link website, WebPresence.Link instagram, WebPresence.Link facebook,
                       boolean reused) {
    }

    record Requested(UUID searchId) {
    }

    private static final Logger log = LoggerFactory.getLogger(WebChecker.class);

    private final SearchRepository searches;
    private final SearchResultRepository results;
    private final WebChecks checks;
    private final KnownPlaces known;
    private final WebSearchClient web;
    private final SiteReader sites;
    private final SiteDns dns;
    private final PhoneNumbers phones;
    private final CountryCatalog countries;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    private final Set<UUID> running = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> errors = new ConcurrentHashMap<>();

    WebChecker(SearchRepository searches, SearchResultRepository results, WebChecks checks, KnownPlaces known,
               WebSearchClient web, SiteReader sites, SiteDns dns, PhoneNumbers phones,
               CountryCatalog countries,
               ApplicationEventPublisher events, PlatformTransactionManager transactions) {
        this.searches = searches;
        this.results = results;
        this.checks = checks;
        this.known = known;
        this.web = web;
        this.sites = sites;
        this.dns = dns;
        this.phones = phones;
        this.countries = countries;
        this.events = events;
        this.tx = new TransactionTemplate(transactions);
    }

    State state() {
        if (!web.isConfigured()) {
            return State.NO_KEY;
        }
        return web.isOn() ? State.ON : State.OFF;
    }

    /** Quem responde a próxima pergunta (null com a verificação desligada): a Exa só quando a Tavily não pode. */
    WebSearchClient.Provider via() {
        return state() == State.ON ? web.next() : null;
    }

    boolean exaConfigured() {
        return web.isExaConfigured();
    }

    // ── Depois da busca ───────────────────────────────────────────────────────

    /** Antes de a busca terminar: sem isto, a tela veria "pronta" e pararia de olhar antes de a verificação começar. */
    void expect(UUID searchId) {
        if (state() == State.ON) {
            running.add(searchId);
        }
    }

    /** Na mesma thread da busca, quando ela termina. Nunca lança: a busca já está gravada. */
    void afterSearch(UUID searchId) {
        try {
            run(searchId, AUTOMATIC_MAX);
        } finally {
            running.remove(searchId);
        }
    }

    /** Botão "Verificar na web": os que faltaram (mais de 60, créditos, rede). 409 com o motivo se não der. */
    void request(UUID searchId) {
        Search search = searches.findById(searchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Busca não encontrada."));
        if (search.getStatus() == Search.Status.RUNNING) {
            throw new ApiException(HttpStatus.CONFLICT, "Espere a busca terminar.");
        }
        requireOn();
        if (running.add(searchId)) {
            events.publishEvent(new Requested(searchId));
        }
    }

    @Async
    @EventListener
    public void onRequested(Requested event) {
        try {
            run(event.searchId(), BUTTON_MAX);
        } finally {
            running.remove(event.searchId());
        }
    }

    private void requireOn() {
        switch (state()) {
            case NO_KEY -> throw new ApiException(HttpStatus.CONFLICT, "A verificação na web precisa de uma chave "
                    + "grátis da Tavily (ou da Exa): preencha TAVILY_API_KEY no .env do backend e reinicie.");
            case OFF -> throw new ApiException(HttpStatus.CONFLICT,
                    "A verificação na web está desligada: o limite em Configurações é 0.");
            case ON -> web.requireAvailable();
        }
    }

    private void run(UUID searchId, int max) {
        errors.remove(searchId);
        Search search = searches.findById(searchId).orElse(null);
        if (search == null || search.getStatus() != Search.Status.DONE) {
            return;
        }
        try {
            List<SearchResult> candidates = candidates(searchId);
            Map<String, WebChecks.Check> before = checks.find(placeIds(candidates));
            candidates.stream().filter(r -> before.containsKey(r.getPlaceId()))
                    .forEach(r -> apply(r.getPlaceId(), before.get(r.getPlaceId()), search.getCountryCode()));
            if (state() != State.ON) {
                return;
            }
            List<SearchResult> pending = candidates.stream()
                    .filter(r -> !checks.isFresh(before.get(r.getPlaceId()))).limit(max).toList();
            for (SearchResult result : pending) {
                check(search, result);
            }
        } catch (ApiException | WebSearchClient.WebSearchException e) {
            errors.put(searchId, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("Verificação na web da busca {}: erro inesperado ({})", searchId, e.toString());
            errors.put(searchId, "Erro inesperado na verificação na web.");
        }
    }

    private void check(Search search, SearchResult result) {
        Business business = new Business(result.getDisplayName(), search.getCategoryLabel(),
                cities(result.getLocality(), search.getCity()),
                result.getRegion() != null ? result.getRegion() : search.getRegion(), search.getCountryCode(),
                phones.lastDigits(result.getPhoneInternational(), search.getCountryCode()));
        String query = query(business);
        Verified verified;
        try {
            verified = find(business, result.getWebsiteUri(), query, search.getId());
        } catch (WebSearchClient.WebSearchException e) {
            if (!e.onlyThisQuery()) {
                throw e;
            }
            errors.put(search.getId(), result.getDisplayName() + ": " + e.getMessage());
            return;
        }
        apply(result.getPlaceId(), checks.save(result.getPlaceId(), query, verified.found(), verified.provider()),
                search.getCountryCode());
    }

    /**
     * Quem vale uma consulta, do melhor para o pior: sem site no Google (ou fora do ar), com telefone (sem ele não dá
     * para abordar), não descartado e que ainda não virou cliente.
     */
    private List<SearchResult> candidates(UUID searchId) {
        List<SearchResult> open = results.findBySearchIdOrderByScoreDescDisplayNameAsc(searchId).stream()
                .filter(r -> withoutSiteOnGoogle(r) && r.getPhoneInternational() != null && !r.isDiscarded()
                        && r.getImportedClientId() == null)
                .toList();
        Map<String, KnownPlaces.Known> history = known.find(placeIds(open));
        return open.stream().filter(r -> {
            KnownPlaces.Known k = history.get(r.getPlaceId());
            return k == null || k.status() == KnownPlaces.Status.VISTO || k.status() == KnownPlaces.Status.DESCARTADO;
        }).toList();
    }

    // ── Ver e decidir ─────────────────────────────────────────────────────────

    Progress progress(UUID searchId) {
        List<SearchResult> all = results.findBySearchIdOrderByScoreDescDisplayNameAsc(searchId).stream()
                .filter(WebChecker::withoutSiteOnGoogle).toList();
        Map<String, WebChecks.Check> found = checks.find(placeIds(all));
        // Importar ou descartar não desfaz a verificação: o total conta todos. O que falta, só os em aberto.
        List<WebChecks.Check> checked = all.stream().map(r -> found.get(r.getPlaceId()))
                .filter(checks::isFresh).toList();
        List<WebChecks.Check> open = candidates(searchId).stream().map(r -> found.get(r.getPlaceId())).toList();
        State state = state();
        return new Progress(state, running.contains(searchId), checked.size(),
                (int) open.stream().filter(c -> !checks.isFresh(c)).count(),
                (int) checked.stream().filter(c -> WebChecks.Check.isSure(c.website())).count(),
                (int) open.stream().filter(checks::isFresh)
                        .filter(c -> Stream.of(c.website(), c.instagram(), c.facebook())
                                .anyMatch(link -> link != null && !link.sure())).count(),
                errors.get(searchId),
                (int) checked.stream().filter(c -> c.provider() == WebSearchClient.Provider.EXA).count(),
                state == State.ON ? web.next() : null);
    }

    private static boolean withoutSiteOnGoogle(SearchResult result) {
        return result.googleKind() != LeadScore.WebsiteKind.SITE;
    }

    /** "É dele" / "Não é dele" num endereço que a verificação achou. */
    void decide(SearchResult result, WebChecks.Kind kind, boolean mine, String countryCode) {
        WebChecks.Check check = checks.decide(result.getPlaceId(), kind, mine);
        if (check == null) {
            throw new ApiException(HttpStatus.CONFLICT, "Este endereço já não está na lista: atualize a página.");
        }
        apply(result.getPlaceId(), check, countryCode);
    }

    /** "Buscar site e redes na web" do cadastro. Com o mesmo nome e cidade há menos de 30 dias, não gasta consulta. */
    ClientCheck checkClient(ClientResponse client) {
        Business business = new Business(client.businessName(), client.category(), cities(client.city(), null),
                client.region(), client.countryCode(), phones.lastDigits(client.phoneE164(), client.countryCode()));
        String query = query(business);
        String placeId = client.placeId();
        WebChecks.Check before = placeId == null ? null : checks.find(List.of(placeId)).get(placeId);
        if (checks.isFresh(before) && before.query().equals(query)) {
            // Não repete a pergunta; sem site certo, tenta de novo só o que é grátis: abrir páginas.
            if (!WebChecks.Check.isSure(before.website())) {
                before = checks.add(placeId, before, look(business, client.website(), List.of()));
                apply(placeId, before, client.countryCode());
            }
            return new ClientCheck(before.website(), before.instagram(), before.facebook(), true);
        }
        requireOn();
        Verified verified;
        try {
            verified = find(business, client.website(), query, null);
        } catch (WebSearchClient.WebSearchException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
        Found found = verified.found();
        if (placeId != null) {
            WebChecks.Check check = checks.save(placeId, query, found, verified.provider());
            apply(placeId, check, client.countryCode());
            return new ClientCheck(check.website(), check.instagram(), check.facebook(), false);
        }
        return new ClientCheck(found.website(), found.instagram(), found.facebook(), false);
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    /** O que achei e quem respondeu a pergunta. */
    private record Verified(Found found, WebSearchClient.Provider provider) {
    }

    /** Pergunta à busca e confere o que ela mostrou e o que não mostrou. */
    private Verified find(Business business, String onGoogle, String query, UUID searchId) {
        WebSearchClient.Answer answer = ask(business, query, searchId);
        return new Verified(look(business, onGoogle, answer.pages()), answer.provider());
    }

    /**
     * Para ter prova, abre a página de links dele (Linktree) e as páginas iniciais dos candidatos, até um se
     * confirmar. Nenhum: tenta os endereços que o site teria com o nome dele. Só abre página: não gasta cota.
     *
     * @param onGoogle o "site" da ficha do Google ou do cadastro, que pode ser o Linktree (null se não tem)
     */
    private Found look(Business business, String onGoogle, List<Page> pages) {
        Bio bio = bio(business, onGoogle, pages);
        Found found = WebPresence.find(business, pages, bio, List.of());
        for (String url : WebPresence.sitesToOpen(business, pages)) {
            Page opened = sites.open(url);
            if (opened == null) {
                continue;
            }
            pages = WebPresence.withOpened(business, pages, opened);
            found = WebPresence.find(business, pages, bio, List.of());
            if (WebChecks.Check.isSure(found.website())) {
                break;
            }
        }
        return withLiveSite(WebChecks.Check.isSure(found.website()) ? found
                : WebPresence.find(business, pages, bio, sites.openHomes(WebPresence.guesses(business))));
    }

    /** A busca na web lembra por meses de sites que já não existem. */
    private Found withLiveSite(Found found) {
        return found.website() != null && dns.check(found.website().url()) == SiteDns.Answer.GONE
                ? new Found(null, found.instagram(), found.facebook()) : found;
    }

    private Bio bio(Business business, String onGoogle, List<Page> pages) {
        for (String url : WebPresence.biosToOpen(business, onGoogle, pages)) {
            Page page = sites.open(url);
            if (page != null && WebPresence.isOwnBio(business, onGoogle, page)) {
                return new Bio(page, WebPresence.sitesInBio(business, page).stream().map(sites::open)
                        .filter(Objects::nonNull).toList());
            }
        }
        return Bio.NONE;
    }

    /**
     * Às vezes, com o país como preferência, quase nada volta: aí pergunta de novo com ele no texto. Fica
     * como quem respondeu o último que perguntei (a Tavily pode ter acabado entre as duas).
     */
    private WebSearchClient.Answer ask(Business business, String query, UUID searchId) {
        String country = countryHint(business.countryCode());
        WebSearchClient.Answer first = web.search(query, business.countryCode(), country, searchId);
        if (country == null || first.pages().size() >= FEW_RESULTS) {
            return first;
        }
        WebSearchClient.Answer second = web.search(
                SearchWriter.cut(query + " " + englishName(business.countryCode()), MAX_QUERY), null, null, searchId);
        List<Page> more = new ArrayList<>(first.pages());
        more.addAll(second.pages());
        return new WebSearchClient.Answer(second.provider(), more);
    }

    /** A classificação e o score do lugar em todas as buscas em que ele apareceu (a fila usa o maior). */
    private void apply(String placeId, WebChecks.Check check, String countryCode) {
        tx.executeWithoutResult(status -> {
            for (SearchResult r : results.findByPlaceId(placeId)) {
                r.classify(check, phones.inspect(r.getPhoneInternational(), countryCode));
            }
        });
    }

    private String query(Business business) {
        String query = WebPresence.query(business);
        if (countryHint(business.countryCode()) == null) {
            query += " " + englishName(business.countryCode());
        }
        return SearchWriter.cut(query, MAX_QUERY);
    }

    /** O nome do país como a Tavily espera; os de country_locale foram conferidos na lista dela. */
    private String countryHint(String countryCode) {
        return countries.find(countryCode).filter(CountryInfo::mapped)
                .map(c -> englishName(countryCode).toLowerCase(Locale.ROOT)).orElse(null);
    }

    private static String englishName(String countryCode) {
        return Locale.of("", countryCode).getDisplayCountry(Locale.ENGLISH);
    }

    private static List<String> cities(String first, String second) {
        return Stream.of(first, second).filter(Objects::nonNull).distinct().toList();
    }

    private static List<String> placeIds(List<SearchResult> results) {
        return results.stream().map(SearchResult::getPlaceId).toList();
    }
}
