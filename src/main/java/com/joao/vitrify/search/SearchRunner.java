package com.joao.vitrify.search;

import com.joao.vitrify.search.grid.GeocodingClient;
import com.joao.vitrify.search.grid.GridPlanner;
import com.joao.vitrify.search.places.PlacesClient;
import com.joao.vitrify.search.places.PlacesResponse;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
import java.util.ArrayDeque;
import java.util.Deque;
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
 * motivo; uma página do meio falhou → DONE com o que veio e o aviso.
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

    SearchRunner(SearchRepository searches, SearchWriter writer, PlacesClient places, CountryCatalog countries,
                 GeocodingClient geocoding) {
        this.searches = searches;
        this.writer = writer;
        this.places = places;
        this.countries = countries;
        this.geocoding = geocoding;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCreated(SearchCreated event) {
        run(event.searchId());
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
        PlacesClient.TextSearch request = new PlacesClient.TextSearch(search.getTextQuery(), search.getPlacesType(),
                countries.defaultLocale(search.getCountryCode()), search.getCountryCode(), null);
        int pages = 0;
        try {
            String token = null;
            do {
                PlacesResponse response = places.searchText(request.withPageToken(token), searchId);
                writer.savePage(searchId, response.places());
                pages++;
                token = response.nextPageToken() == null || response.nextPageToken().isBlank()
                        ? null : response.nextPageToken();
            } while (token != null && pages < MAX_PAGES);
            writer.finish(searchId, Search.Status.DONE, null);
        } catch (ApiException | PlacesClient.PlacesException e) {
            fail(searchId, pages, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("Busca {}: erro inesperado ({})", searchId, e.toString());
            fail(searchId, pages, "Erro inesperado na busca.");
        }
    }

    /**
     * Cobertura total (fase 8): a cidade em células; até 3 páginas por célula; a que voltar
     * cheia (60) vira 4 células menores (até 4 níveis). Tudo debaixo do teto confirmado na
     * estimativa — quando ele acaba, a busca para e diz quantas células ficaram de fora.
     */
    private void runGrid(Search search) {
        UUID searchId = search.getId();
        String language = countries.defaultLocale(search.getCountryCode());
        PlacesClient.TextSearch base = new PlacesClient.TextSearch(search.getCategoryLabel(), search.getPlacesType(),
                language, search.getCountryCode(), null);
        Deque<GridPlanner.Cell> queue = new ArrayDeque<>();
        boolean anyPage = false;
        try {
            GeocodingClient.City city = geocoding.city(search.getCountryCode(), search.getRegion(), search.getCity(),
                    language, searchId);
            queue.addAll(GridPlanner.initialGrid(city.bounds()));
            while (!queue.isEmpty()) {
                GridPlanner.Cell cell = queue.peek();
                int found = 0;
                int pages = 0;
                String token = null;
                do {
                    PlacesResponse response = places.searchText(base.within(cell.bounds()).withPageToken(token),
                            searchId, search.getRequestBudget());
                    writer.savePage(searchId, response.places());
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
            writer.finish(searchId, Search.Status.DONE, null);
        } catch (ApiException | PlacesClient.PlacesException e) {
            String pending = queue.isEmpty() ? "" : " " + queue.size() + " célula(s) ficaram sem busca.";
            if (anyPage) {
                writer.finish(searchId, Search.Status.DONE, "Parou antes de cobrir tudo: " + e.getMessage() + pending);
            } else {
                writer.finish(searchId, Search.Status.FAILED, e.getMessage());
            }
        } catch (RuntimeException e) {
            log.warn("Busca {} em grade: erro inesperado ({})", searchId, e.toString());
            writer.finish(searchId, anyPage ? Search.Status.DONE : Search.Status.FAILED, "Erro inesperado na busca.");
        }
    }

    private void fail(UUID searchId, int pages, String message) {
        if (pages == 0) {
            writer.finish(searchId, Search.Status.FAILED, message);
        } else {
            writer.finish(searchId, Search.Status.DONE,
                    "Parou na página " + (pages + 1) + " de " + MAX_PAGES + ": " + message);
        }
    }
}
