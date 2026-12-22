package com.joao.vitrify.search;

import com.joao.vitrify.search.grid.GeocodingClient;
import com.joao.vitrify.search.grid.GridPlanner;
import com.joao.vitrify.search.places.PlacesClient;
import com.joao.vitrify.search.places.PlacesResponse;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Executa a busca depois do commit (HANDOFF §4.2, passo 3): até 3 páginas de 20 (o máximo do
 * Text Search), cada uma passando pela trava de cota. Primeira página falhou → FAILED com o
 * motivo; uma página do meio falhou → DONE com o que veio e o aviso. Se nada da primeira é da
 * cidade, para nela: as outras só gastariam a cota.
 */
@Component
class SearchRunner {

    static final int MAX_PAGES = 3;

    /** Publicado ao criar a busca; a execução só começa depois do commit (a busca já existe). */
    record SearchCreated(UUID searchId) {
    }

    private static final Logger log = LoggerFactory.getLogger(SearchRunner.class);

    private final SearchRepository searches;
    private final SearchWriter writer;
    private final PlacesClient places;
    private final CountryCatalog countries;
    private final GeocodingClient geocoding;
    private final DeadSites deadSites;
    private final WebChecker webChecker;

    SearchRunner(SearchRepository searches, SearchWriter writer, PlacesClient places, CountryCatalog countries,
                 GeocodingClient geocoding, DeadSites deadSites, WebChecker webChecker) {
        this.searches = searches;
        this.writer = writer;
        this.places = places;
        this.countries = countries;
        this.geocoding = geocoding;
        this.deadSites = deadSites;
        this.webChecker = webChecker;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCreated(SearchCreated event) {
        webChecker.expect(event.searchId());
        try {
            run(event.searchId());
        } finally {
            // A busca já está gravada e na tela: daqui em diante é só conferir na web quem parece não ter site.
            webChecker.afterSearch(event.searchId());
        }
    }

    void run(UUID searchId) {
        Search search = searches.findById(searchId).orElse(null);
        if (search == null || search.getStatus() != Search.Status.RUNNING) {
            return;
        }
        if (search.getMode() == Search.Mode.GRADE) {
            runGrid(search);
            return;
        }
        String language = countries.defaultLocale(search.getCountryCode());
        PlacesClient.TextSearch request = new PlacesClient.TextSearch(search.getTextQuery(), search.getPlacesType(),
                language, search.getCountryCode(), null);
        CityMatch city = CityMatch.of(search.getCity(), search.getRegion());
        int pages = 0;
        String warning = null;
        try {
            String token = null;
            do {
                PlacesResponse response = places.searchText(request.withPageToken(token), searchId);
                token = response.nextPageToken() == null || response.nextPageToken().isBlank()
                        ? null : response.nextPageToken();
                if (pages == 0) {
                    city = city.withSuburbs(search.getCountryCode(), response.places());
                    if (noneMatches(city, response.places())) {
                        GoogleNames google = googleNames(search, language);
                        city = city.withNames(google.names());
                        if (noneMatches(city, response.places())) {
                            warning = wrongCity(search, google, token != null);
                            token = null;
                        }
                    }
                }
                writer.savePage(searchId, response.places(), city);
                pages++;
            } while (token != null && pages < MAX_PAGES);
            finish(searchId, Search.Status.DONE, warning);
        } catch (ApiException | PlacesClient.PlacesException e) {
            fail(searchId, pages, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("Busca {}: erro inesperado ({})", searchId, e.toString());
            fail(searchId, pages, "Erro inesperado na busca.");
        }
    }

    /** Há lugares com cidade no endereço, e nenhum com o nome que eu digitei. */
    private static boolean noneMatches(CityMatch city, List<PlacesResponse.Place> places) {
        List<PlacesResponse.Place> withCity = places.stream().filter(p -> !CityMatch.citiesOf(p).isEmpty()).toList();
        return !withCity.isEmpty() && withCity.stream().noneMatch(city::matches);
    }

    /**
     * "Turim" não existe no endereço de ninguém: lá é "Torino". O Geocoding diz como o Google
     * chama a cidade (1 consulta, com a trava dele e cache de 30 dias). Só neste caso: quando o
     * nome bate, a busca não gasta nada a mais. Sem Geocoding (chave, cota), fica só o nome
     * digitado, e a tela mostra de quais cidades eram os resultados.
     */
    private GoogleNames googleNames(Search search, String language) {
        try {
            return new GoogleNames(geocoding.city(search.getCountryCode(), search.getRegion(), search.getCity(),
                    language, search.getId()).names(), null);
        } catch (ApiException e) {
            log.warn("Busca {}: não deu para confirmar o nome da cidade no Google ({})", search.getId(), e.getMessage());
            return new GoogleNames(List.of(), e.getMessage());
        }
    }

    /** @param problem por que o Geocoding não respondeu; null se respondeu */
    private record GoogleNames(List<String> names, String problem) {
    }

    /** Nada da 1ª página é da cidade: as outras seriam iguais, e cada uma gasta uma consulta da cota. */
    private static String wrongCity(Search search, GoogleNames google, boolean morePages) {
        List<String> parts = new ArrayList<>();
        if (morePages) {
            parts.add("Nenhum resultado da primeira página é de “" + search.getCity()
                    + "”: a busca parou nela para não gastar mais consultas.");
        }
        if (google.problem() != null) {
            parts.add("Não deu para confirmar como o Google chama a cidade. " + google.problem());
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    /**
     * Cobertura total (fase 8): a cidade em células; até 3 páginas por célula; a que voltar
     * cheia (60) vira 4 células menores (até 4 níveis). Tudo debaixo do teto confirmado na
     * estimativa — quando ele acaba, a busca para e diz quantas células ficaram de fora.
     */
    private void runGrid(Search search) {
        UUID searchId = search.getId();
        String language = countries.defaultLocale(search.getCountryCode());
        PlacesClient.TextSearch base = new PlacesClient.TextSearch(
                PlaceTypes.queryLabel(search.getPlacesType(), search.getCategoryLabel(), language),
                search.getPlacesType(), language, search.getCountryCode(), null);
        Deque<GridPlanner.Cell> queue = new ArrayDeque<>();
        boolean anyPage = false;
        try {
            GeocodingClient.City city = geocoding.city(search.getCountryCode(), search.getRegion(), search.getCity(),
                    language, searchId);
            CityMatch match = CityMatch.of(search.getCity(), search.getRegion()).withNames(city.names())
                    .within(search.getCountryCode(), city.bounds());
            queue.addAll(GridPlanner.initialGrid(city.bounds()));
            while (!queue.isEmpty()) {
                GridPlanner.Cell cell = queue.peek();
                int found = 0;
                int pages = 0;
                String token = null;
                do {
                    PlacesResponse response = places.searchText(base.within(cell.bounds()).withPageToken(token),
                            searchId, search.getRequestBudget());
                    writer.savePage(searchId, response.places(), match);
                    anyPage = true;
                    found += response.places().size();
                    pages++;
                    token = response.nextPageToken() == null || response.nextPageToken().isBlank()
                            ? null : response.nextPageToken();
                } while (token != null && pages < MAX_PAGES);
                queue.poll();
                boolean split = found >= GridPlanner.FULL_CELL && cell.canSplit();
                if (split) {
                    queue.addAll(GridPlanner.split(cell));
                }
                writer.cellDone(searchId, split);
            }
            finish(searchId, Search.Status.DONE, null);
        } catch (ApiException | PlacesClient.PlacesException e) {
            String pending = queue.isEmpty() ? "" : " " + queue.size() + " célula(s) ficaram sem busca.";
            if (anyPage) {
                finish(searchId, Search.Status.DONE, "Parou antes de cobrir tudo: " + e.getMessage() + pending);
            } else {
                finish(searchId, Search.Status.FAILED, e.getMessage());
            }
        } catch (RuntimeException e) {
            log.warn("Busca {} em grade: erro inesperado ({})", searchId, e.toString());
            finish(searchId, anyPage ? Search.Status.DONE : Search.Status.FAILED, "Erro inesperado na busca.");
        }
    }

    /** A lista só aparece como concluída com os sites fora do ar já marcados. */
    private void finish(UUID searchId, Search.Status status, String message) {
        if (status == Search.Status.DONE) {
            deadSites.checkSearch(searchId);
        }
        writer.finish(searchId, status, message);
    }

    private void fail(UUID searchId, int pages, String message) {
        if (pages == 0) {
            finish(searchId, Search.Status.FAILED, message);
        } else {
            finish(searchId, Search.Status.DONE,
                    "Parou na página " + (pages + 1) + " de " + MAX_PAGES + ": " + message);
        }
    }
}
