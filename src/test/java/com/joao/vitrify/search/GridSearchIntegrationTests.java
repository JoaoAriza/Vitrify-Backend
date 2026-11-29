package com.joao.vitrify.search;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.PlacesMockConfiguration;
import com.joao.vitrify.search.grid.GridPlanner;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Fase 8 (HANDOFF §10): "Cobre a cidade inteira sem duplicatas; estimativa mostrada antes" —
 * contra o Google simulado: Geocoding dá o retângulo da cidade, o Text Search responde por
 * célula (locationRestriction.rectangle).
 */
class GridSearchIntegrationTests extends LoggedInIntegrationTest {

    /** ~15 × 15 km: grade inicial de 2 × 2. */
    static final GridPlanner.Bounds CITY = new GridPlanner.Bounds(-23.50, -52.00, -23.36, -51.85);
    static final String SEARCH_TEXT = "/v1/places:searchText";
    static final String GEOCODE = "/maps/api/geocode/json";

    static final String PADARIA_MARINGA_GRADE = """
            {"countryCode":"BR","region":"PR","city":"Maringá","categoryLabel":"padaria","placesType":"bakery",
             "mode":"GRADE"%s}""";

    @Autowired
    private WireMockServer google;

    @Autowired
    private SearchRetention retention;

    @BeforeEach
    void reset() {
        google.resetAll();
        jdbc.update("delete from geocode_cache");
        jdbc.update("delete from client");
        geocodeReturns(CITY);
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private void geocodeReturns(GridPlanner.Bounds b) {
        google.stubFor(get(urlPathEqualTo(GEOCODE)).willReturn(okJson("""
                {"status":"OK","results":[{"formatted_address":"Maringá - PR, Brasil",
                  "geometry":{"location":{"lat":-23.42,"lng":-51.93},
                    "bounds":{"southwest":{"lat":%s,"lng":%s},"northeast":{"lat":%s,"lng":%s}},
                    "viewport":{"southwest":{"lat":-23.6,"lng":-52.1},"northeast":{"lat":-23.3,"lng":-51.7}}}}]}"""
                .formatted(num(b.south()), num(b.west()), num(b.north()), num(b.east())))));
    }

    private static String num(double value) {
        return Double.toString(value);
    }

    private static String rectangle(GridPlanner.Cell cell) {
        GridPlanner.Bounds b = cell.bounds();
        return """
                {"low":{"latitude":%s,"longitude":%s},"high":{"latitude":%s,"longitude":%s}}"""
                .formatted(num(b.south()), num(b.west()), num(b.north()), num(b.east()));
    }

    /** Uma página do Text Search com estes ids (lugares mínimos, todos em funcionamento). */
    private static String page(List<String> ids, String nextToken) {
        List<String> places = new ArrayList<>();
        for (String id : ids) {
            places.add("""
                    {"id":"%s","displayName":{"text":"Padaria %s"},"businessStatus":"OPERATIONAL",
                     "internationalPhoneNumber":"+55 44 99999-%04d"}""".formatted(id, id, Math.abs(id.hashCode()) % 10000));
        }
        return "{\"places\":[" + String.join(",", places) + "]"
                + (nextToken == null ? "" : ",\"nextPageToken\":\"" + nextToken + "\"") + "}";
    }

    private static List<String> ids(String prefix, int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(i -> prefix + "-" + i).toList();
    }

    /** A célula responde estas páginas (a 1ª sem token, as seguintes pelo token). */
    private void cellReturns(GridPlanner.Cell cell, List<List<String>> pages) {
        String rect = rectangle(cell);
        for (int i = 0; i < pages.size(); i++) {
            String next = i < pages.size() - 1 ? "tk-" + rect.hashCode() + "-" + (i + 2) : null;
            var stub = post(urlEqualTo(SEARCH_TEXT))
                    .withRequestBody(matchingJsonPath("$.locationRestriction.rectangle", equalToJson(rect)));
            stub = i == 0 ? stub.atPriority(5)
                    : stub.atPriority(1).withRequestBody(matchingJsonPath("$.pageToken",
                            equalTo("tk-" + rect.hashCode() + "-" + (i + 1))));
            google.stubFor(stub.willReturn(okJson(page(pages.get(i), next))));
        }
    }

    /**
     * Cidade 2 × 2: a célula SO volta cheia (60) e é dividida; as 4 filhas repetem um lugar da
     * mãe; outra célula repete um lugar de SO. Sem repetição: 60 + 4 + 3 = 67 lugares.
     */
    private void cityWithOneFullCell() {
        List<GridPlanner.Cell> cells = GridPlanner.initialGrid(CITY);
        GridPlanner.Cell full = cells.get(0);
        cellReturns(full, List.of(ids("SO", 1, 20), ids("SO", 21, 40), ids("SO", 41, 60)));
        List<GridPlanner.Cell> children = GridPlanner.split(full);
        for (int i = 0; i < children.size(); i++) {
            cellReturns(children.get(i), List.of(List.of("SO-1", "SO-filha-" + i)));
        }
        cellReturns(cells.get(1), List.of(List.of("SE-1", "SO-2")));
        cellReturns(cells.get(2), List.of(List.of("NO-1")));
        cellReturns(cells.get(3), List.of(List.of("NE-1")));
    }

    private String run(String body) {
        HttpResponse<String> created = api.post("/api/searches", body);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            if (!"RUNNING".equals(JsonPath.read(api.get("/api/searches/" + id).body(), "$.status"))) {
                return id;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        throw new AssertionError("a busca não terminou em 20 s");
    }

    // ── Estimativa ────────────────────────────────────────────────────────────

    @Test
    void estimativaMostraAGradeEOTetoAntesDeExecutarSemChamarOTextSearch() {
        HttpResponse<String> response = api.post("/api/searches/estimate", PADARIA_MARINGA_GRADE.formatted(""));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        String estimate = response.body();
        assertThat((String) JsonPath.read(estimate, "$.formattedAddress")).isEqualTo("Maringá - PR, Brasil");
        assertThat((Integer) JsonPath.read(estimate, "$.initialCells")).isEqualTo(4);
        assertThat((Integer) JsonPath.read(estimate, "$.minRequests")).isEqualTo(4);
        assertThat((Integer) JsonPath.read(estimate, "$.maxWithoutSplit")).isEqualTo(12);
        assertThat((Integer) JsonPath.read(estimate, "$.suggestedBudget")).isEqualTo(24);
        assertThat((Integer) JsonPath.read(estimate, "$.remainingThisMonth")).isEqualTo(900);
        assertThat((Boolean) JsonPath.read(estimate, "$.geocodingCached")).isFalse();
        assertThat((Double) JsonPath.read(estimate, "$.cellKm")).isEqualTo(7.8);
        google.verify(0, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
        google.verify(1, getRequestedFor(urlPathEqualTo(GEOCODE))
                .withQueryParam("address", equalTo("Maringá, PR"))
                .withQueryParam("components", equalTo("country:BR"))
                .withQueryParam("language", equalTo("pt-BR"))
                .withQueryParam("key", equalTo(PlacesMockConfiguration.TEST_API_KEY)));
        assertThat(jdbc.queryForObject("select count(*) from api_usage_log where sku = 'GEOCODING_ESSENTIALS'",
                Integer.class)).isEqualTo(1);

        // Estimar de novo usa o cache: não gasta outra consulta de Geocoding.
        String again = api.post("/api/searches/estimate", PADARIA_MARINGA_GRADE.formatted("")).body();
        assertThat((Boolean) JsonPath.read(again, "$.geocodingCached")).isTrue();
        google.verify(1, getRequestedFor(urlPathEqualTo(GEOCODE)));
        String usage = api.get("/api/usage/maps").body();
        assertThat((Integer) JsonPath.read(usage, "$.geocodingUsed")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(usage, "$.geocodingFreeTier")).isEqualTo(10000);
    }

    @Test
    void cacheDoGeocodingValeTrintaDias() {
        api.post("/api/searches/estimate", PADARIA_MARINGA_GRADE.formatted(""));
        clock.set(Instant.now().plus(Duration.ofDays(31)));

        String later = api.post("/api/searches/estimate", PADARIA_MARINGA_GRADE.formatted("")).body();

        assertThat((Boolean) JsonPath.read(later, "$.geocodingCached")).isFalse();
        google.verify(2, getRequestedFor(urlPathEqualTo(GEOCODE)));
    }

    @Test
    void cidadeQueOGoogleNaoAchaEChaveSemGeocoding() {
        google.resetAll();
        google.stubFor(get(urlPathEqualTo(GEOCODE)).willReturn(okJson("{\"status\":\"ZERO_RESULTS\",\"results\":[]}")));

        HttpResponse<String> notFound = api.post("/api/searches/estimate", PADARIA_MARINGA_GRADE.formatted(""));

        assertThat(notFound.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(notFound.body(), "$.detail")).contains("não encontrou esta cidade");

        google.resetAll();
        google.stubFor(get(urlPathEqualTo(GEOCODE)).willReturn(okJson(
                "{\"status\":\"REQUEST_DENIED\",\"error_message\":\"This API is not activated.\",\"results\":[]}")));
        HttpResponse<String> denied = api.post("/api/searches/estimate", PADARIA_MARINGA_GRADE.formatted(""));
        assertThat((String) JsonPath.read(denied.body(), "$.detail"))
                .contains("habilite a Geocoding API").contains("not activated");
    }

    @Test
    void gradeValidaTetoEBairro() {
        HttpResponse<String> noBudget = api.post("/api/searches", PADARIA_MARINGA_GRADE.formatted(""));
        HttpResponse<String> tooLow = api.post("/api/searches", PADARIA_MARINGA_GRADE.formatted(",\"requestBudget\":3"));
        HttpResponse<String> tooHigh = api.post("/api/searches", PADARIA_MARINGA_GRADE.formatted(",\"requestBudget\":901"));
        HttpResponse<String> district = api.post("/api/searches",
                PADARIA_MARINGA_GRADE.formatted(",\"district\":\"Zona 7\",\"requestBudget\":10"));

        assertThat((String) JsonPath.read(noBudget.body(), "$.errors.requestBudget")).contains("No mínimo 4");
        assertThat((String) JsonPath.read(tooLow.body(), "$.errors.requestBudget")).contains("No mínimo 4");
        assertThat((String) JsonPath.read(tooHigh.body(), "$.errors.requestBudget")).contains("Sobram 900");
        assertThat((String) JsonPath.read(district.body(), "$.errors.district")).contains("cidade inteira");
        google.verify(0, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    // ── Execução ──────────────────────────────────────────────────────────────

    @Test
    void cobreACidadeInteiraDividindoACelulaCheiaESemRepetir() {
        cityWithOneFullCell();

        String id = run(PADARIA_MARINGA_GRADE.formatted(",\"requestBudget\":24"));

        String search = api.get("/api/searches/" + id).body();
        assertThat((String) JsonPath.read(search, "$.status")).isEqualTo("DONE");
        assertThat((Object) JsonPath.read(search, "$.error")).isNull();
        assertThat((String) JsonPath.read(search, "$.mode")).isEqualTo("GRADE");
        assertThat((Integer) JsonPath.read(search, "$.cellsPlanned")).isEqualTo(8);
        assertThat((Integer) JsonPath.read(search, "$.cellsDone")).isEqualTo(8);
        assertThat((Integer) JsonPath.read(search, "$.cellsSplit")).isEqualTo(1);
        // SO: 3 páginas; 4 filhas + 3 outras células: 1 página cada.
        assertThat((Integer) JsonPath.read(search, "$.requestsUsed")).isEqualTo(10);
        assertThat((Integer) JsonPath.read(search, "$.resultsCount")).isEqualTo(67);
        assertThat((String) JsonPath.read(search, "$.textQuery")).isEqualTo("padaria em Maringá, PR, Brasil (cidade inteira)");
        assertThat(jdbc.queryForObject("select count(distinct place_id) = count(*) from search_result where search_id = ?::uuid",
                Boolean.class, id)).isTrue();
        // A célula vai com o retângulo, o tipo e só a categoria no texto.
        google.verify(postRequestedFor(urlEqualTo(SEARCH_TEXT))
                .withRequestBody(matchingJsonPath("$.textQuery", equalTo("padaria")))
                .withRequestBody(matchingJsonPath("$.includedType", equalTo("bakery")))
                .withRequestBody(matchingJsonPath("$.locationRestriction.rectangle",
                        equalToJson(rectangle(GridPlanner.initialGrid(CITY).get(3))))));
        // O Geocoding da estimativa/criação ficou em cache: a execução não consultou de novo.
        google.verify(1, getRequestedFor(urlPathEqualTo(GEOCODE)));
    }

    @Test
    void paraNoTetoConfirmadoEDizQuantasCelulasFicaramDeFora() {
        cityWithOneFullCell();

        String id = run(PADARIA_MARINGA_GRADE.formatted(",\"requestBudget\":5"));

        String search = api.get("/api/searches/" + id).body();
        assertThat((String) JsonPath.read(search, "$.status")).isEqualTo("DONE");
        assertThat((Integer) JsonPath.read(search, "$.requestsUsed")).isEqualTo(5);
        assertThat((String) JsonPath.read(search, "$.error")).contains("Teto desta busca atingido")
                .contains("5 célula(s) ficaram sem busca");
        google.verify(5, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    @Test
    void geocodingTemSuaPropriaTravaDeCota() {
        api.put("/api/settings/maps", "{\"mapsMonthlyLimitEnterprise\":900,\"mapsMonthlyLimitEssentials\":0}");

        HttpResponse<String> response = api.post("/api/searches/estimate", PADARIA_MARINGA_GRADE.formatted(""));

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(response.body(), "$.detail"))
                .contains("consultas de Geocoding").contains("MAPS_MONTHLY_LIMIT_ESSENTIALS");
        google.verify(0, getRequestedFor(urlPathEqualTo(GEOCODE)));
    }

    @Test
    void retencaoApagaAsCoordenadasVencidasDoCache() {
        api.post("/api/searches/estimate", PADARIA_MARINGA_GRADE.formatted(""));
        jdbc.update("update geocode_cache set expires_at = now() - interval '1 day'");

        retention.purge();

        assertThat(jdbc.queryForObject("select count(*) from geocode_cache", Integer.class)).isZero();
    }
}
