package com.joao.vitrify.search;

import com.joao.vitrify.search.places.PlacesClient;
import com.joao.vitrify.search.places.PlacesResponse;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.i18n.CountryCatalog;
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

    SearchRunner(SearchRepository searches, SearchWriter writer, PlacesClient places, CountryCatalog countries) {
        this.searches = searches;
        this.writer = writer;
        this.places = places;
        this.countries = countries;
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

    private void fail(UUID searchId, int pages, String message) {
        if (pages == 0) {
            writer.finish(searchId, Search.Status.FAILED, message);
        } else {
            writer.finish(searchId, Search.Status.DONE,
                    "Parou na página " + (pages + 1) + " de " + MAX_PAGES + ": " + message);
        }
    }
}
