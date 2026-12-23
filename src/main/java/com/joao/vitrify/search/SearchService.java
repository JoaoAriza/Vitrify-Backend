package com.joao.vitrify.search;

import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.outreach.phone.PhoneInfo;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.search.grid.GeocodingClient;
import com.joao.vitrify.search.grid.GridPlanner;
import com.joao.vitrify.search.places.PlacesClient;
import com.joao.vitrify.search.quota.MapsQuota;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import com.joao.vitrify.shared.i18n.CountryInfo;
import com.joao.vitrify.shared.i18n.PlainText;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Buscas no Google Places (HANDOFF §4.2): criar, acompanhar, ver resultados, importar, descartar. */
@Service
public class SearchService {

    static final int LIST_LIMIT = 50;

    private final SearchRepository searches;
    private final SearchResultRepository results;
    private final SearchImporter importer;
    private final KnownPlaces known;
    private final PlacesClient places;
    private final MapsQuota quota;
    private final CountryCatalog countries;
    private final PhoneNumbers phones;
    private final DoNotContactService doNotContact;
    private final ApplicationEventPublisher events;
    private final GeocodingClient geocoding;
    private final WebChecker webChecker;
    private final WebChecks webChecks;
    private final Clock clock;

    SearchService(SearchRepository searches, SearchResultRepository results, SearchImporter importer,
                  KnownPlaces known, PlacesClient places, MapsQuota quota, CountryCatalog countries,
                  PhoneNumbers phones, DoNotContactService doNotContact, ApplicationEventPublisher events,
                  GeocodingClient geocoding, WebChecker webChecker, WebChecks webChecks, Clock clock) {
        this.searches = searches;
        this.results = results;
        this.importer = importer;
        this.known = known;
        this.places = places;
        this.quota = quota;
        this.countries = countries;
        this.phones = phones;
        this.doNotContact = doNotContact;
        this.events = events;
        this.geocoding = geocoding;
        this.webChecker = webChecker;
        this.webChecks = webChecks;
        this.clock = clock;
    }

    // ── Criar ───────────────────────────────────────────────────────────────

    /**
     * Valida, confere chave e cota (409 com o motivo — nada é gravado) e grava RUNNING. A
     * execução começa depois do commit, em outra thread: a tela acompanha por polling.
     */
    /** O formulário já validado. */
    private record Form(CountryInfo country, String region, String city, String district, String label, String type,
                        Search.Filters filters, Search.Mode mode) {
    }

    /** Valida o formulário (400 com o erro de cada campo) e confere a chave (409). */
    private Form validate(SearchDtos.CreateRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        String country = trim(request.countryCode());
        CountryInfo countryInfo = country == null ? null : countries.find(country).orElse(null);
        if (countryInfo == null) {
            errors.put("countryCode", "Escolha o país.");
        }
        String city = trim(request.city());
        if (city == null) {
            errors.put("city", "Informe a cidade.");
        } else if (city.length() > 120) {
            errors.put("city", "No máximo 120 caracteres.");
        }
        String region = trim(request.region());
        String district = trim(request.district());
        if (region != null && region.length() > 120) {
            errors.put("region", "No máximo 120 caracteres.");
        }
        if (district != null && district.length() > 120) {
            errors.put("district", "No máximo 120 caracteres.");
        }
        Search.Mode mode = request.mode() == null ? Search.Mode.SIMPLES : request.mode();
        if (mode == Search.Mode.GRADE && district != null) {
            errors.put("district", "Na cobertura total não há bairro: a grade cobre a cidade inteira.");
        }
        String label = trim(request.categoryLabel());
        if (label == null) {
            errors.put("categoryLabel", "Escolha ou digite o tipo de estabelecimento.");
        } else if (label.length() > 120) {
            errors.put("categoryLabel", "No máximo 120 caracteres.");
        }
        String type = trim(request.placesType());
        if (type != null && PlaceTypes.byType(type).isEmpty()) {
            errors.put("placesType", "Tipo fora da lista curada (use texto livre).");
        }
        Search.Filters filters = request.filters() == null ? Search.Filters.NONE : request.filters();
        if (filters.notaMin() != null && (filters.notaMin() < 0 || filters.notaMin() > 5)) {
            errors.put("filters.notaMin", "Nota entre 0 e 5.");
        }
        if (filters.minAvaliacoes() != null && filters.minAvaliacoes() < 0) {
            errors.put("filters.minAvaliacoes", "Não pode ser negativo.");
        }
        if (!errors.isEmpty()) {
            throw ApiException.invalidFields(errors);
        }
        if (!places.isConfigured()) {
            throw new ApiException(HttpStatus.CONFLICT, "A chave do Google não está configurada: preencha "
                    + "GOOGLE_MAPS_API_KEY no .env do backend e reinicie (HANDOFF §11).");
        }
        return new Form(countryInfo, region, city, district, label, type, filters, mode);
    }

    /**
     * Valida, confere chave e cota (409 com o motivo — nada é gravado) e grava RUNNING. A
     * execução começa depois do commit, em outra thread: a tela acompanha por polling. Na
     * cobertura total, o teto (requestBudget) que eu confirmei na estimativa é obrigatório.
     */
    @Transactional
    public SearchDtos.SearchView create(SearchDtos.CreateRequest request) {
        Form form = validate(request);
        quota.requireAvailable();
        if (form.mode() == Search.Mode.GRADE) {
            return createGrid(form, request.requestBudget());
        }
        String language = countries.defaultLocale(form.country().code());
        String textQuery = textQuery(PlaceTypes.queryLabel(form.type(), form.label(), language), form.district(),
                form.city(), form.region(), Locale.of("", form.country().code())
                        .getDisplayCountry(Locale.forLanguageTag(language)));
        Search search = searches.save(new Search(form.country().code(), form.region(), form.city(), form.district(),
                form.label(), form.type(), textQuery, form.filters(), clock.instant()));
        events.publishEvent(new SearchRunner.SearchCreated(search.getId()));
        return view(search);
    }

    /**
     * "Até N requisições — confirmar" (HANDOFF §4.2, fase 8): localiza a cidade (Geocoding, em
     * cache por 30 dias) e calcula a grade. Não chama o Text Search.
     */
    @Transactional
    public SearchDtos.Estimate estimate(SearchDtos.CreateRequest request) {
        Form form = validate(new SearchDtos.CreateRequest(request.countryCode(), request.region(), request.city(),
                request.district(), request.categoryLabel(), request.placesType(), request.filters(), Search.Mode.GRADE,
                null));
        GeocodingClient.City city = geocoding.city(form.country().code(), form.region(), form.city(),
                countries.defaultLocale(form.country().code()), null);
        List<GridPlanner.Cell> cells = GridPlanner.initialGrid(city.bounds());
        GridPlanner.Bounds first = cells.getFirst().bounds();
        MapsQuota.Usage usage = quota.usage();
        int maxWithoutSplit = cells.size() * SearchRunner.MAX_PAGES;
        // Sugestão: o dobro do "sem divisão" (espaço para dividir as áreas mais cheias),
        // nunca acima do que sobra no mês.
        int suggested = (int) Math.min(usage.remaining(), 2L * maxWithoutSplit);
        return new SearchDtos.Estimate(city.formattedAddress(), round(city.bounds().widthKm()),
                round(city.bounds().heightKm()), cells.size(), round(Math.max(first.widthKm(), first.heightKm())),
                cells.size(), maxWithoutSplit, suggested, usage.remaining(), usage.limit(), city.fromCache(),
                GridPlanner.MAX_DEPTH);
    }

    private SearchDtos.SearchView createGrid(Form form, Integer budget) {
        GeocodingClient.City city = geocoding.city(form.country().code(), form.region(), form.city(),
                countries.defaultLocale(form.country().code()), null);
        int cells = GridPlanner.initialGrid(city.bounds()).size();
        long remaining = quota.usage().remaining();
        if (budget == null || budget < cells) {
            throw ApiException.invalidFields(Map.of("requestBudget", "No mínimo " + cells
                    + " (uma requisição por célula da grade inicial)."));
        }
        if (budget > remaining) {
            throw ApiException.invalidFields(Map.of("requestBudget", "Sobram " + remaining
                    + " requisições de busca no mês: confirme no máximo isso."));
        }
        String textQuery = form.label() + " em " + form.city() + (form.region() == null ? "" : ", " + form.region())
                + ", " + form.country().name() + " (cidade inteira)";
        Search search = new Search(form.country().code(), form.region(), form.city(), null, form.label(), form.type(),
                textQuery, form.filters(), clock.instant());
        search.planGrid(cells, budget);
        search = searches.save(search);
        events.publishEvent(new SearchRunner.SearchCreated(search.getId()));
        return view(search);
    }

    private static double round(double km) {
        return Math.round(km * 10) / 10.0;
    }

    /**
     * "padaria Zona 7, Maringá, PR, Brasil" (HANDOFF §4.2) — tipo e país no idioma do país:
     * "Electrician, Birmingham, United Kingdom". Estado igual à cidade não se repete.
     */
    static String textQuery(String label, String district, String city, String region, String countryName) {
        StringBuilder query = new StringBuilder(label);
        if (district != null) {
            query.append(' ').append(district);
        }
        query.append(", ").append(city);
        if (region != null && !PlainText.same(region, city)) {
            query.append(", ").append(region);
        }
        return query.append(", ").append(countryName).toString();
    }

    // ── Ler ─────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<SearchDtos.SearchView> list() {
        return searches.findAllByOrderByCreatedAtDesc(PageRequest.of(0, LIST_LIMIT)).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public SearchDtos.SearchView get(UUID id) {
        return view(find(id), webChecker.progress(id));
    }

    /** Resultados com os filtros (os do formulário por padrão; trocar não gasta requisição). */
    @Transactional(readOnly = true)
    public List<SearchDtos.ResultView> results(UUID searchId, SearchDtos.ResultFilters filters) {
        Search search = find(searchId);
        List<SearchResult> all = results.findBySearchIdOrderByScoreDescDisplayNameAsc(searchId);
        List<String> placeIds = all.stream().map(SearchResult::getPlaceId).toList();
        Map<String, KnownPlaces.Known> knownByPlace = known.find(placeIds);
        Map<String, WebChecks.Check> webByPlace = webChecks.find(placeIds);
        List<SearchDtos.ResultView> views = new ArrayList<>();
        for (SearchResult r : all) {
            if (!filters.matches(r)) {
                continue;
            }
            PhoneInfo phone = r.getPhoneInternational() == null ? null
                    : phones.inspect(r.getPhoneInternational(), search.getCountryCode());
            boolean dnc = doNotContact.isBlocked(phone != null && phone.valid() ? phone.e164() : null, r.getPlaceId());
            views.add(SearchDtos.ResultView.of(r, phone, dnc, knownOf(knownByPlace.get(r.getPlaceId()), search),
                    webByPlace.get(r.getPlaceId())));
        }
        return views;
    }

    /**
     * O que já se sabia do lugar ANTES desta busca. "Visto" só conta se foi em outra busca —
     * aparecer nesta mesma não é novidade.
     */
    private static SearchDtos.KnownView knownOf(KnownPlaces.Known k, Search search) {
        if (k == null) {
            return null;
        }
        boolean before = k.firstSeenAt().isBefore(search.getCreatedAt());
        return switch (k.status()) {
            case CONTATADO, IMPORTADO -> new SearchDtos.KnownView(k.status(), k.lastStatusAt(), k.clientId());
            case DESCARTADO, VISTO -> before && k.lastStatusAt().isBefore(search.getCreatedAt())
                    ? new SearchDtos.KnownView(k.status(), k.status() == KnownPlaces.Status.VISTO
                            ? k.firstSeenAt() : k.lastStatusAt(), null)
                    : null;
        };
    }

    // ── Importar e descartar ────────────────────────────────────────────────

    public SearchImporter.Outcome importOne(UUID searchId, UUID resultId) {
        return importer.importOne(searchId, resultId);
    }

    public List<SearchImporter.Outcome> importMany(UUID searchId, List<UUID> resultIds) {
        find(searchId);
        if (resultIds == null || resultIds.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Escolha pelo menos um resultado.");
        }
        return importer.importMany(searchId, resultIds);
    }

    @Transactional
    public SearchDtos.ResultView discard(UUID resultId, boolean discarded) {
        SearchResult result = results.findById(resultId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Resultado não encontrado."));
        result.setDiscarded(discarded);
        if (discarded) {
            known.mark(result.getPlaceId(), KnownPlaces.Status.DESCARTADO, null);
        }
        return viewOf(result);
    }

    /** "É dele" / "Não é dele" num endereço que a verificação na web achou. */
    @Transactional
    public SearchDtos.ResultView decideWebLink(UUID resultId, WebChecks.Kind kind, Boolean mine) {
        if (kind == null || mine == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Diga qual endereço e se é dele.");
        }
        SearchResult result = results.findById(resultId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Resultado não encontrado."));
        webChecker.decide(result, kind, mine, find(result.getSearchId()).getCountryCode());
        return viewOf(result);
    }

    private SearchDtos.ResultView viewOf(SearchResult result) {
        Search search = find(result.getSearchId());
        PhoneInfo phone = result.getPhoneInternational() == null ? null
                : phones.inspect(result.getPhoneInternational(), search.getCountryCode());
        return SearchDtos.ResultView.of(result, phone, false, null,
                webChecks.find(List.of(result.getPlaceId())).get(result.getPlaceId()));
    }

    // ── Apoio ───────────────────────────────────────────────────────────────

    private Search find(UUID id) {
        return searches.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Busca não encontrada."));
    }

    private SearchDtos.SearchView view(Search s) {
        return view(s, null);
    }

    private SearchDtos.SearchView view(Search s, WebChecker.Progress webCheck) {
        long imported = s.getId() == null ? 0 : results.countBySearchIdAndImportedClientIdIsNotNull(s.getId());
        long deadSites = s.getId() == null ? 0 : results
                .countBySearchIdAndWebsiteKindAndDiscardedFalseAndImportedClientIdIsNull(s.getId(),
                        LeadScore.WebsiteKind.DEAD);
        // Só os que receberiam essa mensagem: com site fora do ar, vale a dele; com site, a normal.
        long withoutHours = s.getId() == null ? 0 : results.countWithoutHours(s.getId(),
                List.of(LeadScore.WebsiteKind.NONE, LeadScore.WebsiteKind.SOCIAL));
        return SearchDtos.SearchView.of(s, countries.find(s.getCountryCode()).map(CountryInfo::name).orElse(null),
                imported, deadSites, withoutHours, webCheck);
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
