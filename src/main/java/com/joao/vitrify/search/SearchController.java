package com.joao.vitrify.search;

import com.joao.vitrify.search.places.PlacesClient;
import com.joao.vitrify.search.quota.MapsQuota;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Busca (HANDOFF §6):
 * POST /api/searches | POST /api/searches/estimate | GET /api/searches | GET /api/searches/{id}
 * GET  /api/searches/{id}/results?semSite=&comTelefone=&notaMin=&minAvaliacoes=&descartados=
 * POST /api/searches/{id}/results/{resultId}/import | POST /api/searches/{id}/results/import
 * POST /api/search-results/{id}/discard
 * GET  /api/place-types · GET /api/usage/maps
 */
@RestController
class SearchController {

    private final SearchService searches;
    private final MapsQuota quota;
    private final PlacesClient places;
    private final WebChecker webChecker;

    SearchController(SearchService searches, MapsQuota quota, PlacesClient places, WebChecker webChecker) {
        this.searches = searches;
        this.quota = quota;
        this.places = places;
        this.webChecker = webChecker;
    }

    @PostMapping("/api/searches")
    @ResponseStatus(HttpStatus.CREATED)
    SearchDtos.SearchView create(@RequestBody SearchDtos.CreateRequest request) {
        return searches.create(request);
    }

    /** A grade e quanto ela pode custar, antes de executar (cobertura total, fase 8). */
    @PostMapping("/api/searches/estimate")
    SearchDtos.Estimate estimate(@RequestBody SearchDtos.CreateRequest request) {
        return searches.estimate(request);
    }

    @GetMapping("/api/searches")
    List<SearchDtos.SearchView> list() {
        return searches.list();
    }

    @GetMapping("/api/searches/{id}")
    SearchDtos.SearchView get(@PathVariable UUID id) {
        return searches.get(id);
    }

    @GetMapping("/api/searches/{id}/results")
    List<SearchDtos.ResultView> results(@PathVariable UUID id,
                                        @RequestParam(required = false) Boolean semSite,
                                        @RequestParam(required = false) Boolean comTelefone,
                                        @RequestParam(required = false) Double notaMin,
                                        @RequestParam(required = false) Integer minAvaliacoes,
                                        @RequestParam(required = false) Boolean semHorario,
                                        @RequestParam(required = false) Boolean descartados) {
        return searches.results(id, new SearchDtos.ResultFilters(semSite, comTelefone, notaMin, minAvaliacoes,
                semHorario, descartados));
    }

    @PostMapping("/api/searches/{id}/results/{resultId}/import")
    SearchDtos.ImportResponse importOne(@PathVariable UUID id, @PathVariable UUID resultId) {
        SearchImporter.Outcome outcome = searches.importOne(id, resultId);
        return new SearchDtos.ImportResponse(outcome.clientId(), outcome.alreadyImported());
    }

    @PostMapping("/api/searches/{id}/results/import")
    SearchDtos.BatchImportResponse importMany(@PathVariable UUID id, @RequestBody SearchDtos.ImportRequest request) {
        List<SearchImporter.Outcome> outcomes = searches.importMany(id, request.resultIds());
        return new SearchDtos.BatchImportResponse(
                outcomes.stream().filter(o -> o.clientId() != null).toList(),
                outcomes.stream().filter(o -> o.clientId() == null).toList());
    }

    @PostMapping("/api/search-results/{id}/discard")
    SearchDtos.ResultView discard(@PathVariable UUID id,
                                  @RequestBody(required = false) SearchDtos.DiscardRequest request) {
        return searches.discard(id, request == null || request.discarded() == null || request.discarded());
    }

    @GetMapping("/api/place-types")
    List<PlaceTypes.PlaceType> placeTypes() {
        return PlaceTypes.CURATED;
    }

    @GetMapping("/api/usage/maps")
    SearchDtos.UsageView usage() {
        MapsQuota.Usage usage = quota.usage();
        MapsQuota.Usage geocoding = quota.usage(MapsQuota.Sku.GEOCODING_ESSENTIALS);
        MapsQuota.Usage details = quota.usage(MapsQuota.Sku.PLACE_DETAILS_ATMOSPHERE);
        MapsQuota.Usage web = quota.usage(MapsQuota.Sku.WEB_SEARCH);
        MapsQuota.Usage exa = quota.usage(MapsQuota.Sku.WEB_SEARCH_EXA);
        return new SearchDtos.UsageView(usage.month().toString(), usage.used(), MapsQuota.FREE_TIER, usage.limit(),
                usage.hardLimit(), usage.remaining(), usage.estimatedCostUsd() + geocoding.estimatedCostUsd() + details.estimatedCostUsd(),
                usage.blocked(), usage.resetsAt(), places.isConfigured(), geocoding.used(),
                MapsQuota.Sku.GEOCODING_ESSENTIALS.freeTier(), geocoding.limit(), details.used(),
                MapsQuota.Sku.PLACE_DETAILS_ATMOSPHERE.freeTier(), details.limit(), web.used(),
                MapsQuota.Sku.WEB_SEARCH.freeTier(), web.limit(), webChecker.state(), exa.used(),
                MapsQuota.Sku.WEB_SEARCH_EXA.freeTier(), exa.limit(), webChecker.exaConfigured(), webChecker.via());
    }
}
