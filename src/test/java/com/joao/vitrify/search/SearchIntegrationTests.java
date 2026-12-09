package com.joao.vitrify.search;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.PlacesMockConfiguration;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Fase 5 (HANDOFF §10): busca no Google Places (até 60 resultados), trava de cota, importar e
 * known_place — contra o Google simulado (WireMock); os testes nunca chamam a API real.
 */
class SearchIntegrationTests extends LoggedInIntegrationTest {

    /** O field mask exatamente como o HANDOFF §4.2 especifica (SKU Text Search Enterprise). */
    static final String HANDOFF_FIELD_MASK = "places.id,places.displayName,places.formattedAddress,"
            + "places.addressComponents,places.primaryType,places.businessStatus,"
            + "places.internationalPhoneNumber,places.websiteUri,places.rating,places.userRatingCount,"
            + "places.regularOpeningHours,places.googleMapsUri,places.location,nextPageToken";

    static final String SEARCH_TEXT = "/v1/places:searchText";

    @Autowired
    private WireMockServer google;

    @Autowired
    private SearchRetention retention;

    @BeforeEach
    void reset() {
        google.resetAll();
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private static MappingBuilder searchText() {
        return post(urlEqualTo(SEARCH_TEXT));
    }

    /** As 3 páginas gravadas: sem token → página 1; token-pagina-2 → 2; token-pagina-3 → 3. */
    private void threePages() {
        google.stubFor(searchText().atPriority(5).willReturn(okJson(file("page1.json"))));
        google.stubFor(searchText().atPriority(1)
                .withRequestBody(matchingJsonPath("$.pageToken", equalTo("token-pagina-2")))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBodyFile("places/page2.json")));
        google.stubFor(searchText().atPriority(1)
                .withRequestBody(matchingJsonPath("$.pageToken", equalTo("token-pagina-3")))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBodyFile("places/page3.json")));
    }

    private static String file(String name) {
        try (var in = SearchIntegrationTests.class.getResourceAsStream("/wiremock/__files/places/" + name)) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private HttpResponse<String> create(String body) {
        return api.post("/api/searches", body);
    }

    private static final String PADARIA_MARINGA = """
            {"countryCode":"BR","region":"PR","city":"Maringá","district":"Zona 7",
             "categoryLabel":"padaria","placesType":"bakery",
             "filters":{"semSite":false,"comTelefone":false,"notaMin":null,"minAvaliacoes":null}}""";

    /** Cria e espera terminar (a execução é assíncrona, como na tela). */
    private String runSearch(String body) {
        HttpResponse<String> created = create(body);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        assertThat((String) JsonPath.read(created.body(), "$.status")).isEqualTo("RUNNING");
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            String status = JsonPath.read(api.get("/api/searches/" + id).body(), "$.status");
            if (!"RUNNING".equals(status)) {
                return id;
            }
            sleep(50);
        }
        throw new AssertionError("a busca não terminou em 15 s");
    }

    private String search(String id) {
        return api.get("/api/searches/" + id).body();
    }

    private String results(String id, String query) {
        HttpResponse<String> response = api.get("/api/searches/" + id + "/results" + query);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private static Map<String, Object> result(String results, String name) {
        List<Map<String, Object>> found = JsonPath.read(results, "$[?(@.displayName == '" + name + "')]");
        assertThat(found).as(name).hasSize(1);
        return found.getFirst();
    }

    private void usedThisMonth(int requests) {
        jdbc.update("""
                insert into api_usage_log (called_at, api, sku, http_status, results_count)
                select now(), 'places.searchText', 'TEXT_SEARCH_ENTERPRISE', 200, 20 from generate_series(1, ?)""",
                requests);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ── Busca ─────────────────────────────────────────────────────────────────

    @Test
    void tresPaginasComNextPageTokenViramAte60ResultadosSoOperacionaisESemRepetir() {
        threePages();

        String id = runSearch(PADARIA_MARINGA);

        String search = search(id);
        assertThat((String) JsonPath.read(search, "$.status")).isEqualTo("DONE");
        assertThat((Integer) JsonPath.read(search, "$.requestsUsed")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(search, "$.resultsCount")).isEqualTo(5);
        assertThat((String) JsonPath.read(search, "$.textQuery")).isEqualTo("padaria Zona 7, Maringá, PR, Brasil");
        // Ordem: score desc (sem site + celular + avaliações primeiro), depois nome.
        assertThat((List<String>) JsonPath.read(results(id, ""), "$[*].displayName")).containsExactly(
                "Padaria Pão Quente", "Padaria Vila Nova", "Padaria Bom Dia", "Padaria Central", "Panificadora Estrela");
        assertThat(jdbc.queryForObject("select count(*) from api_usage_log where search_id = ?::uuid and http_status = 200",
                Integer.class, id)).isEqualTo(3);
    }

    /** Um lugar do Text Search, com cidade e UF nos componentes do endereço (ou sem eles). */
    private static String place(String id, String name, String street, String city, String region) {
        String components = city == null ? "" : """
                "addressComponents":[
                  {"longText":"%s","shortText":"%s","types":["administrative_area_level_2","political"]},
                  {"longText":"x","shortText":"%s","types":["administrative_area_level_1","political"]}],"""
                .formatted(city, city, region);
        return """
                {"id":"%s","displayName":{"text":"%s"},"formattedAddress":"%s",%s
                 "businessStatus":"OPERATIONAL","internationalPhoneNumber":"+55 44 99999-%s"}"""
                .formatted(id, name, street, components, id.substring(id.length() - 4));
    }

    @Test
    void resultadoDeOutraCidadeFicaDeForaEABuscaContaQuantos() {
        // O caso real (Chapecó → Mandaguaçu): o Text Search casa "Maringá" com o nome e a rua.
        google.stubFor(searchText().willReturn(okJson("{\"places\":[%s,%s,%s]}".formatted(
                place("lugar-0001", "Padaria Centro", "Av. Brasil, 100 - Maringá - PR", "Maringá", "PR"),
                place("lugar-0002", "Padaria mercearia Maringá", "R. Maringá, 50 - Sarandi - PR", "Sarandi", "PR"),
                place("lugar-0003", "Padaria Sem Endereço", "Maringá", null, null)))));

        String id = runSearch(PADARIA_MARINGA.replace("\"Maringá\"", "\"maringa\""));

        String search = search(id);
        assertThat((String) JsonPath.read(search, "$.status")).isEqualTo("DONE");
        assertThat((Integer) JsonPath.read(search, "$.resultsCount")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(search, "$.outsideCity")).isEqualTo(1);
        assertThat((List<String>) JsonPath.read(results(id, ""), "$[*].displayName"))
                .containsExactlyInAnyOrder("Padaria Centro", "Padaria Sem Endereço");
        // De outra cidade: nem marcado como visto (não é lead desta busca).
        assertThat(jdbc.queryForObject("select count(*) from known_place where place_id = 'lugar-0002'", Integer.class))
                .isZero();
    }

    // ── A cidade com o nome e o endereço de cada país ─────────────────────────

    /** Um lugar com estes componentes de endereço: "postal_town=Birmingham". */
    private static String placeIn(String id, String... components) {
        List<String> parts = java.util.Arrays.stream(components).map(c -> c.split("="))
                .map(c -> "{\"longText\":\"%s\",\"shortText\":\"%s\",\"types\":[\"%s\"]}".formatted(c[1], c[1], c[0]))
                .toList();
        return """
                {"id":"%s","displayName":{"text":"%s"},"addressComponents":[%s],"businessStatus":"OPERATIONAL",
                 "internationalPhoneNumber":"+44 7400 123456"}""".formatted(id, id, String.join(",", parts));
    }

    private void googleFinds(String... places) {
        google.stubFor(searchText().willReturn(okJson("{\"places\":[" + String.join(",", places) + "]}")));
    }

    private void geocodingAnswers(String body) {
        jdbc.update("delete from geocode_cache");
        google.stubFor(get(urlPathEqualTo("/maps/api/geocode/json")).willReturn(okJson(body)));
    }

    private static final String TURIN = """
            {"status":"OK","results":[{"formatted_address":"Torino TO, Italia",
              "address_components":[
                {"long_name":"Torino","short_name":"Torino","types":["locality","political"]},
                {"long_name":"Città Metropolitana di Torino","short_name":"TO","types":["administrative_area_level_2"]}],
              "geometry":{"viewport":{"southwest":{"lat":45.0,"lng":7.5},"northeast":{"lat":45.1,"lng":7.7}}}}]}""";

    private static final String PADARIA_TURIM = """
            {"countryCode":"IT","region":"piemonte","city":"Turim","categoryLabel":"padaria","placesType":"bakery"}""";

    @Test
    void noReinoUnidoACidadeVemNoPostalTownEABuscaVaiEmIngles() {
        // O caso real: "eletricista, birmingham, Reino Unido" descartou tudo como "de outra cidade".
        googleFinds(placeIn("bham-1", "postal_town=Birmingham", "administrative_area_level_2=West Midlands",
                        "administrative_area_level_1=England"),
                placeIn("solihull-1", "postal_town=Solihull", "administrative_area_level_2=West Midlands",
                        "administrative_area_level_1=England"));

        String id = runSearch("""
                {"countryCode":"GB","region":"birmingham","city":"birmingham","categoryLabel":"eletricista",
                 "placesType":"electrician"}""");

        String search = search(id);
        assertThat((Integer) JsonPath.read(search, "$.resultsCount")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(search, "$.outsideCity")).isEqualTo(1);
        assertThat((List<Map<String, Object>>) JsonPath.read(search, "$.outsideCities"))
                .containsExactly(Map.of("name", "Solihull", "count", 1));
        // Tipo e país em inglês; o estado igual à cidade não se repete.
        google.verify(postRequestedFor(urlEqualTo(SEARCH_TEXT)).withRequestBody(equalToJson("""
                {"textQuery":"Electrician, birmingham, United Kingdom","includedType":"electrician",
                 "strictTypeFiltering":true,"languageCode":"en","regionCode":"GB","pageSize":20}""")));
        // O nome bateu: nenhuma consulta ao Geocoding.
        google.verify(0, getRequestedFor(urlPathEqualTo("/maps/api/geocode/json")));

        String imported = api.post("/api/searches/" + id + "/results/" + result(results(id, ""), "bham-1").get("id")
                + "/import", "").body();
        String client = api.get("/api/clients/" + JsonPath.read(imported, "$.clientId")).body();
        assertThat((String) JsonPath.read(client, "$.city")).isEqualTo("Birmingham");
        assertThat((String) JsonPath.read(client, "$.region")).isEqualTo("England");
        assertThat((String) JsonPath.read(client, "$.category")).isEqualTo("Eletricista");
    }

    @Test
    void cidadeEmPortuguesEReconhecidaPeloNomeQueOGoogleDa() {
        geocodingAnswers(TURIN);
        googleFinds(placeIn("torino-1", "locality=Torino", "administrative_area_level_1=Piemonte"),
                placeIn("moncalieri-1", "locality=Moncalieri", "administrative_area_level_1=Piemonte"));

        String id = runSearch(PADARIA_TURIM);

        assertThat((List<String>) JsonPath.read(results(id, ""), "$[*].displayName")).containsExactly("torino-1");
        assertThat((List<String>) JsonPath.read(search(id), "$.outsideCities[*].name")).containsExactly("Moncalieri");
        google.verify(postRequestedFor(urlEqualTo(SEARCH_TEXT))
                .withRequestBody(matchingJsonPath("$.textQuery", equalTo("Panetteria, Turim, piemonte, Italia"))));

        // De novo: os nomes da cidade vêm do cache, sem outra consulta.
        String again = runSearch(PADARIA_TURIM);
        assertThat((Integer) JsonPath.read(search(again), "$.resultsCount")).isEqualTo(1);
        google.verify(1, getRequestedFor(urlPathEqualTo("/maps/api/geocode/json")));
    }

    @Test
    void semGeocodingABuscaTerminaEDizDeQuaisCidadesEram() {
        geocodingAnswers("{\"status\":\"REQUEST_DENIED\",\"error_message\":\"This API is not activated.\",\"results\":[]}");
        googleFinds(placeIn("torino-1", "locality=Torino"), placeIn("torino-2", "locality=Torino"),
                placeIn("moncalieri-1", "locality=Moncalieri"));

        String search = search(runSearch(PADARIA_TURIM));

        assertThat((String) JsonPath.read(search, "$.status")).isEqualTo("DONE");
        assertThat((Integer) JsonPath.read(search, "$.resultsCount")).isZero();
        assertThat((List<Map<String, Object>>) JsonPath.read(search, "$.outsideCities")).containsExactly(
                Map.of("name", "Torino", "count", 2), Map.of("name", "Moncalieri", "count", 1));
        // O motivo aparece na tela: sem ele, só o log dizia que falta ativar a Geocoding API.
        assertThat((String) JsonPath.read(search, "$.error")).contains("habilite a Geocoding API")
                .doesNotContain("parou");
    }

    @Test
    void seNadaDaPrimeiraPaginaEDaCidadeNaoGastaAsOutras() {
        geocodingAnswers("{\"status\":\"ZERO_RESULTS\",\"results\":[]}");
        google.stubFor(searchText().willReturn(okJson("{\"places\":[%s],\"nextPageToken\":\"token-pagina-2\"}"
                .formatted(placeIn("torino-1", "locality=Torino")))));

        String search = search(runSearch(PADARIA_TURIM));

        assertThat((String) JsonPath.read(search, "$.status")).isEqualTo("DONE");
        assertThat((Integer) JsonPath.read(search, "$.requestsUsed")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(search, "$.outsideCity")).isEqualTo(1);
        assertThat((String) JsonPath.read(search, "$.error")).contains("a busca parou nela", "Turim");
        google.verify(1, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    /** O mesmo lugar, com a localização que o Google manda. */
    private static String at(double latitude, double longitude, String place) {
        return place.substring(0, place.lastIndexOf('}'))
                + ",\"location\":{\"latitude\":%s,\"longitude\":%s}}".formatted(latitude, longitude);
    }

    @Test
    void naAustraliaOsBairrosDaCidadeEntramEViramACidadeNoCadastro() {
        googleFinds(at(-27.4698, 153.0251, placeIn("centro-1", "locality=Brisbane City", "administrative_area_level_1=QLD")),
                at(-27.4818, 153.0120, placeIn("westend-1", "locality=West End", "administrative_area_level_1=QLD")),
                at(-28.0023, 153.4145, placeIn("goldcoast-1", "locality=Surfers Paradise", "administrative_area_level_1=QLD")));

        String id = runSearch("""
                {"countryCode":"AU","city":"Brisbane","categoryLabel":"barbearia","placesType":"barber_shop"}""");

        String results = results(id, "");
        assertThat((List<String>) JsonPath.read(results, "$[*].displayName"))
                .containsExactlyInAnyOrder("centro-1", "westend-1");
        assertThat((List<Map<String, Object>>) JsonPath.read(search(id), "$.outsideCities"))
                .containsExactly(Map.of("name", "Surfers Paradise", "count", 1));
        // A localização basta: nenhuma consulta ao Geocoding.
        google.verify(0, getRequestedFor(urlPathEqualTo("/maps/api/geocode/json")));

        String imported = api.post("/api/searches/" + id + "/results/" + result(results, "westend-1").get("id")
                + "/import", "").body();
        String client = api.get("/api/clients/" + JsonPath.read(imported, "$.clientId")).body();
        assertThat((String) JsonPath.read(client, "$.city")).isEqualTo("Brisbane");
    }

    @Test
    void requisicaoVaiComFieldMaskExatoChaveETiposDoHandoff() {
        threePages();

        runSearch(PADARIA_MARINGA);

        google.verify(3, postRequestedFor(urlEqualTo(SEARCH_TEXT))
                .withHeader("X-Goog-FieldMask", equalTo(HANDOFF_FIELD_MASK))
                .withHeader("X-Goog-Api-Key", equalTo(PlacesMockConfiguration.TEST_API_KEY)));
        google.verify(1, postRequestedFor(urlEqualTo(SEARCH_TEXT)).withRequestBody(equalToJson("""
                {"textQuery":"padaria Zona 7, Maringá, PR, Brasil","includedType":"bakery",
                 "strictTypeFiltering":true,"languageCode":"pt-BR","regionCode":"BR","pageSize":20}""")));
        google.verify(1, postRequestedFor(urlEqualTo(SEARCH_TEXT))
                .withRequestBody(matchingJsonPath("$.pageToken", equalTo("token-pagina-3"))));
        assertThat(HANDOFF_FIELD_MASK).doesNotContain("reviews").doesNotContain("photos");
    }

    @Test
    void textoLivreVaiSemIncludedTypeNoIdiomaDoPais() {
        google.stubFor(searchText().willReturn(okJson("{\"places\":[]}")));

        String id = runSearch("""
                {"countryCode":"MX","city":"Ciudad de México","categoryLabel":"panadería artesanal"}""");

        assertThat((String) JsonPath.read(search(id), "$.status")).isEqualTo("DONE");
        google.verify(postRequestedFor(urlEqualTo(SEARCH_TEXT)).withRequestBody(equalToJson("""
                {"textQuery":"panadería artesanal, Ciudad de México, México","languageCode":"es",
                 "regionCode":"MX","pageSize":20}""")));
    }

    @Test
    void validaOFormularioEComTipoForaDaLista() {
        HttpResponse<String> response = create("""
                {"countryCode":"ZZ","city":" ","categoryLabel":"","placesType":"spaceship_dealer",
                 "filters":{"notaMin":7}}""");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((Map<String, String>) JsonPath.read(response.body(), "$.errors")).containsOnlyKeys(
                "countryCode", "city", "categoryLabel", "placesType", "filters.notaMin");
        google.verify(0, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    // ── Trava de cota ─────────────────────────────────────────────────────────

    @Test
    void travaDeCotaBloqueiaNaRequisicao901SemChamarOGoogle() {
        threePages();
        usedThisMonth(899); // a próxima é a 900ª (vale); a 901ª não sai

        String id = runSearch(PADARIA_MARINGA);

        String search = search(id);
        assertThat((String) JsonPath.read(search, "$.status")).isEqualTo("DONE");
        assertThat((String) JsonPath.read(search, "$.error")).contains("Parou na página 2").contains("Limite local de 900");
        assertThat((Integer) JsonPath.read(search, "$.resultsCount")).isEqualTo(3);
        google.verify(1, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
        assertThat(jdbc.queryForObject("select count(*) from api_usage_log", Integer.class)).isEqualTo(900);

        HttpResponse<String> blocked = create(PADARIA_MARINGA);
        assertThat(blocked.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(blocked.body(), "$.detail")).contains("Limite local de 900");
        google.verify(1, postRequestedFor(urlEqualTo(SEARCH_TEXT)));

        String usage = api.get("/api/usage/maps").body();
        assertThat((Integer) JsonPath.read(usage, "$.used")).isEqualTo(900);
        assertThat((Boolean) JsonPath.read(usage, "$.blocked")).isTrue();
        assertThat((Integer) JsonPath.read(usage, "$.freeTier")).isEqualTo(1000);
        assertThat((Double) JsonPath.read(usage, "$.estimatedCostUsd")).isZero();
    }

    @Test
    void limiteDasConfiguracoesBaixaATravaMasNaoPassaDoTetoDoEnv() {
        HttpResponse<String> tooHigh = api.put("/api/settings/maps", "{\"mapsMonthlyLimitEnterprise\":901}");
        HttpResponse<String> lowered = api.put("/api/settings/maps", "{\"mapsMonthlyLimitEnterprise\":2}");
        usedThisMonth(2);

        HttpResponse<String> blocked = create(PADARIA_MARINGA);

        assertThat(tooHigh.statusCode()).isEqualTo(400);
        assertThat(lowered.statusCode()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(lowered.body(), "$.mapsMonthlyLimitEnterprise")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(lowered.body(), "$.mapsHardLimit")).isEqualTo(900);
        assertThat(blocked.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(blocked.body(), "$.detail")).contains("Limite local de 2");
    }

    @Test
    void limiteDeDetalhesTemCampoProprioENuncaPassaDoTetoDoEnv() {
        HttpResponse<String> before = api.get("/api/settings");
        HttpResponse<String> tooHigh = api.put("/api/settings/maps",
                "{\"mapsMonthlyLimitEnterprise\":900,\"mapsMonthlyLimitDetails\":901}");
        HttpResponse<String> lowered = api.put("/api/settings/maps",
                "{\"mapsMonthlyLimitEnterprise\":900,\"mapsMonthlyLimitDetails\":50}");
        // Quem não manda o campo (tela antiga aberta) não mexe nele.
        HttpResponse<String> untouched = api.put("/api/settings/maps", "{\"mapsMonthlyLimitEnterprise\":800}");

        assertThat((Integer) JsonPath.read(before.body(), "$.mapsMonthlyLimitDetails")).isEqualTo(900);
        assertThat((Integer) JsonPath.read(before.body(), "$.detailsHardLimit")).isEqualTo(900);
        assertThat(tooHigh.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(tooHigh.body(), "$.errors.mapsMonthlyLimitDetails"))
                .contains("Entre 0 e 900").contains("MAPS_MONTHLY_LIMIT_DETAILS");
        assertThat((Integer) JsonPath.read(lowered.body(), "$.mapsMonthlyLimitDetails")).isEqualTo(50);
        assertThat((Integer) JsonPath.read(untouched.body(), "$.mapsMonthlyLimitDetails")).isEqualTo(50);
        assertThat((Integer) JsonPath.read(api.get("/api/usage/maps").body(), "$.detailsLimit")).isEqualTo(50);
    }

    @Test
    void noLimiteDeDetalhesImportaDoMesmoJeitoSemConsultarOGoogle() {
        threePages();
        assertThat(api.put("/api/settings/maps",
                "{\"mapsMonthlyLimitEnterprise\":900,\"mapsMonthlyLimitDetails\":0}").statusCode()).isEqualTo(200);
        String id = runSearch(PADARIA_MARINGA);
        String resultId = (String) result(results(id, ""), "Padaria Pão Quente").get("id");

        HttpResponse<String> imported = api.post("/api/searches/" + id + "/results/" + resultId + "/import", "");

        assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
        String client = api.get("/api/clients/" + JsonPath.read(imported.body(), "$.clientId")).body();
        assertThat((List<String>) JsonPath.read(client, "$.amenities")).isEmpty();
        google.verify(0, getRequestedFor(urlPathEqualTo("/v1/places/ChIJ-teste-pao-quente")));
    }

    // ── Retry ─────────────────────────────────────────────────────────────────

    @Test
    void retryEm429EContaCadaTentativaNaCota() {
        google.stubFor(searchText().inScenario("429").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429).withBody("{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}"))
                .willSetStateTo("depois"));
        google.stubFor(searchText().inScenario("429").whenScenarioStateIs("depois")
                .willReturn(okJson(file("page3.json"))));

        String id = runSearch(PADARIA_MARINGA);

        assertThat((String) JsonPath.read(search(id), "$.status")).isEqualTo("DONE");
        assertThat((Integer) JsonPath.read(search(id), "$.requestsUsed")).isEqualTo(2);
        google.verify(2, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    @Test
    void erro500PersistenteDesisteDepoisDe3RepeticoesEExplica() {
        google.stubFor(searchText().willReturn(aResponse().withStatus(503)
                .withBody("{\"error\":{\"message\":\"Backend Error\",\"status\":\"UNAVAILABLE\"}}")));

        String id = runSearch(PADARIA_MARINGA);

        String search = search(id);
        assertThat((String) JsonPath.read(search, "$.status")).isEqualTo("FAILED");
        assertThat((String) JsonPath.read(search, "$.error")).contains("HTTP 503").contains("Backend Error");
        google.verify(4, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    @Test
    void chaveRecusadaFalhaNaHoraSemRetryESemVazarAChave() {
        google.stubFor(searchText().willReturn(aResponse().withStatus(403)
                .withBody("{\"error\":{\"message\":\"API key not valid.\",\"status\":\"PERMISSION_DENIED\"}}")));

        String id = runSearch(PADARIA_MARINGA);

        String error = JsonPath.read(search(id), "$.error");
        assertThat(error).contains("recusou a chave").contains("HTTP 403");
        assertThat(error).doesNotContain(PlacesMockConfiguration.TEST_API_KEY);
        google.verify(1, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    @Test
    void pageTokenRecusadoEsperaETentaUmaVez() {
        google.stubFor(searchText().atPriority(5).willReturn(okJson(file("page1.json"))));
        google.stubFor(searchText().atPriority(1).inScenario("token")
                .whenScenarioStateIs(Scenario.STARTED)
                .withRequestBody(matchingJsonPath("$.pageToken", equalTo("token-pagina-2")))
                .willReturn(aResponse().withStatus(400)
                        .withBody("{\"error\":{\"message\":\"Invalid page token.\",\"status\":\"INVALID_ARGUMENT\"}}"))
                .willSetStateTo("valeu"));
        google.stubFor(searchText().atPriority(1).inScenario("token").whenScenarioStateIs("valeu")
                .withRequestBody(matchingJsonPath("$.pageToken", equalTo("token-pagina-2")))
                .willReturn(okJson(file("page3.json"))));

        String id = runSearch(PADARIA_MARINGA);

        assertThat((String) JsonPath.read(search(id), "$.status")).isEqualTo("DONE");
        assertThat((Integer) JsonPath.read(search(id), "$.resultsCount")).isEqualTo(4);
        google.verify(3, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    // ── Resultados ────────────────────────────────────────────────────────────

    @Test
    void resultadoTrazBadgeDoSiteTipoDoTelefoneEScore() {
        threePages();
        String id = runSearch(PADARIA_MARINGA);

        String results = results(id, "");

        Map<String, Object> paoQuente = result(results, "Padaria Pão Quente");
        assertThat(paoQuente).containsEntry("websiteKind", "NONE").containsEntry("phoneType", "MOBILE")
                .containsEntry("whatsappLikely", true).containsEntry("score", 70)
                .containsEntry("googleMapsUri", "https://maps.google.com/?cid=1001");
        Map<String, Object> estrela = result(results, "Panificadora Estrela");
        assertThat(estrela).containsEntry("websiteKind", "SOCIAL").containsEntry("phoneType", "FIXED_LINE")
                .containsEntry("score", 30);
        assertThat(result(results, "Padaria Central")).containsEntry("websiteKind", "SITE").containsEntry("score", 30);
        assertThat(result(results, "Padaria Bom Dia")).containsEntry("phone", null).containsEntry("score", 40);
    }

    @Test
    void filtrosDaTelaNaoGastamRequisicao() {
        threePages();
        String id = runSearch(PADARIA_MARINGA);

        assertThat((List<String>) JsonPath.read(results(id, "?semSite=true"), "$[*].displayName"))
                .doesNotContain("Padaria Central").contains("Panificadora Estrela");
        assertThat((List<String>) JsonPath.read(results(id, "?comTelefone=true"), "$[*].displayName"))
                .doesNotContain("Padaria Bom Dia");
        assertThat((List<String>) JsonPath.read(results(id, "?notaMin=4.5&minAvaliacoes=100"), "$[*].displayName"))
                .containsExactly("Padaria Pão Quente", "Padaria Central");
        google.verify(3, postRequestedFor(urlEqualTo(SEARCH_TEXT)));
    }

    // ── Importar, descartar, known_place ──────────────────────────────────────

    @Test
    void importarCriaClienteMapsPrePreenchidoComHorarioERedes() {
        threePages();
        String id = runSearch(PADARIA_MARINGA);
        String results = results(id, "");

        HttpResponse<String> imported = api.post("/api/searches/" + id + "/results/"
                + result(results, "Padaria Pão Quente").get("id") + "/import", "");
        HttpResponse<String> social = api.post("/api/searches/" + id + "/results/"
                + result(results, "Panificadora Estrela").get("id") + "/import", "");

        assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
        String clientId = JsonPath.read(imported.body(), "$.clientId");
        String client = api.get("/api/clients/" + clientId).body();
        assertThat((String) JsonPath.read(client, "$.source")).isEqualTo("MAPS");
        assertThat((String) JsonPath.read(client, "$.placeId")).isEqualTo("ChIJ-teste-pao-quente");
        assertThat((String) JsonPath.read(client, "$.businessName")).isEqualTo("Padaria Pão Quente");
        assertThat((String) JsonPath.read(client, "$.category")).isEqualTo("Padaria");
        assertThat((String) JsonPath.read(client, "$.city")).isEqualTo("Maringá");
        assertThat((String) JsonPath.read(client, "$.region")).isEqualTo("PR");
        assertThat((String) JsonPath.read(client, "$.phoneE164")).isEqualTo("+5544999991111");
        assertThat((Boolean) JsonPath.read(client, "$.whatsappEnabled")).isTrue();
        assertThat((String) JsonPath.read(client, "$.openingHours.MON[0].open")).isEqualTo("07:00");
        assertThat((String) JsonPath.read(client, "$.openingHours.SUN[0].close")).isEqualTo("12:30");
        assertThat((String) JsonPath.read(client, "$.status")).isEqualTo("NOVO");
        String estrela = api.get("/api/clients/" + JsonPath.read(social.body(), "$.clientId")).body();
        assertThat((String) JsonPath.read(estrela, "$.instagram")).contains("instagram.com/panificadora.estrela");
        assertThat((Object) JsonPath.read(estrela, "$.website")).isNull();

        Map<String, Object> after = result(results(id, ""), "Padaria Pão Quente");
        assertThat(after).containsEntry("importedClientId", clientId);
        assertThat(jdbc.queryForObject("select last_status from known_place where place_id = 'ChIJ-teste-pao-quente'",
                String.class)).isEqualTo("IMPORTADO");

        // Importar de novo não duplica.
        HttpResponse<String> again = api.post("/api/searches/" + id + "/results/" + after.get("id") + "/import", "");
        assertThat((Boolean) JsonPath.read(again.body(), "$.alreadyImported")).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from client", Integer.class)).isEqualTo(2);
    }

    @Test
    void importarTrazOsDetalhesDoLugarComodidadesENotaNumaConsultaSo() {
        threePages();
        google.stubFor(get(urlPathEqualTo("/v1/places/ChIJ-teste-pao-quente")).willReturn(okJson("""
                {"id":"ChIJ-teste-pao-quente","rating":4.7,"userRatingCount":443,
                 "googleMapsUri":"https://maps.google.com/?cid=1001",
                 "takeout":true,"delivery":true,"dineIn":false,"servesCoffee":true,
                 "accessibilityOptions":{"wheelchairAccessibleEntrance":true,"wheelchairAccessibleRestroom":false},
                 "paymentOptions":{"acceptsNfc":true,"acceptsCreditCards":true},
                 "parkingOptions":{"freeStreetParking":true}}""")));
        String id = runSearch(PADARIA_MARINGA);
        String resultId = (String) result(results(id, ""), "Padaria Pão Quente").get("id");

        HttpResponse<String> imported = api.post("/api/searches/" + id + "/results/" + resultId + "/import", "");
        HttpResponse<String> again = api.post("/api/searches/" + id + "/results/" + resultId + "/import", "");

        assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
        assertThat(again.statusCode()).isEqualTo(200);
        String client = api.get("/api/clients/" + JsonPath.read(imported.body(), "$.clientId")).body();
        assertThat((List<String>) JsonPath.read(client, "$.amenities")).containsExactly(
                "TAKEOUT", "DELIVERY", "COFFEE", "WHEELCHAIR_ENTRANCE", "CREDIT_CARD", "NFC", "STREET_PARKING");
        assertThat((Double) JsonPath.read(client, "$.googleRating")).isEqualTo(4.7);
        assertThat((Integer) JsonPath.read(client, "$.googleRatingCount")).isEqualTo(443);
        assertThat((String) JsonPath.read(client, "$.googleMapsUri")).isEqualTo("https://maps.google.com/?cid=1001");
        assertThat((Boolean) JsonPath.read(client, "$.showGoogleRating")).isTrue(); // nota ≥ 4,0
        assertThat((Boolean) JsonPath.read(client, "$.servesAtCustomer")).isFalse(); // padaria recebe o cliente
        // Uma consulta só (importar de novo não consulta), com o field mask e a chave no header.
        google.verify(1, getRequestedFor(urlPathEqualTo("/v1/places/ChIJ-teste-pao-quente"))
                .withHeader("X-Goog-FieldMask", equalTo(com.joao.vitrify.search.places.PlaceDetails.FIELD_MASK))
                .withHeader("X-Goog-Api-Key", equalTo(PlacesMockConfiguration.TEST_API_KEY)));
        assertThat(jdbc.queryForObject("select count(*) from api_usage_log where sku = 'PLACE_DETAILS_ATMOSPHERE'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void semOsDetalhesDoGoogleImportaDoMesmoJeitoSemComodidades() {
        threePages();
        google.stubFor(get(urlPathEqualTo("/v1/places/ChIJ-teste-pao-quente"))
                .willReturn(aResponse().withStatus(503)));
        String id = runSearch(PADARIA_MARINGA);
        String resultId = (String) result(results(id, ""), "Padaria Pão Quente").get("id");

        HttpResponse<String> imported = api.post("/api/searches/" + id + "/results/" + resultId + "/import", "");

        assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
        String client = api.get("/api/clients/" + JsonPath.read(imported.body(), "$.clientId")).body();
        assertThat((List<String>) JsonPath.read(client, "$.amenities")).isEmpty();
        // A nota vem do resultado da busca (o fixture tem 4.6 e 120 avaliações).
        assertThat((Double) JsonPath.read(client, "$.googleRating")).isEqualTo(4.6);
        google.verify(2, getRequestedFor(urlPathEqualTo("/v1/places/ChIJ-teste-pao-quente"))); // 1 nova tentativa
    }

    @Test
    void buscarNoGoogleDoCadastroTrazComodidadesParaConferirEGravaANota() {
        threePages();
        String path = "/v1/places/ChIJ-teste-pao-quente";
        google.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(503)));
        String id = runSearch(PADARIA_MARINGA);
        String clientId = JsonPath.read(api.post("/api/searches/" + id + "/results/"
                + result(results(id, ""), "Padaria Pão Quente").get("id") + "/import", "").body(), "$.clientId");
        google.resetRequests();
        google.stubFor(get(urlPathEqualTo(path)).willReturn(okJson("""
                {"id":"ChIJ-teste-pao-quente","rating":4.8,"userRatingCount":500,"takeout":true,"servesCoffee":true,
                 "paymentOptions":{"acceptsNfc":true}}""")));

        HttpResponse<String> refreshed = api.post("/api/clients/" + clientId + "/google-details", "");

        assertThat(refreshed.statusCode()).as(refreshed.body()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(refreshed.body(), "$.amenities")).containsExactly("TAKEOUT", "COFFEE", "NFC");
        assertThat((Double) JsonPath.read(refreshed.body(), "$.client.googleRating")).isEqualTo(4.8);
        String client = api.get("/api/clients/" + clientId).body();
        assertThat((Integer) JsonPath.read(client, "$.googleRatingCount")).isEqualTo(500);
        // O link que o Google não mandou desta vez continua o da importação.
        assertThat((String) JsonPath.read(client, "$.googleMapsUri")).isNotBlank();
        // As comodidades só entram no cadastro quando eu salvar.
        assertThat((List<String>) JsonPath.read(client, "$.amenities")).isEmpty();
        google.verify(1, getRequestedFor(urlPathEqualTo(path)));
    }

    @Test
    void buscarNoGoogleDoCadastroRespeitaATravaEExplicaQuandoNaoDa() {
        threePages();
        String path = "/v1/places/ChIJ-teste-pao-quente";
        String id = runSearch(PADARIA_MARINGA);
        String clientId = JsonPath.read(api.post("/api/searches/" + id + "/results/"
                + result(results(id, ""), "Padaria Pão Quente").get("id") + "/import", "").body(), "$.clientId");
        String manual = JsonPath.read(api.post("/api/clients", """
                {"businessName":"Feito à mão","category":"Padaria","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-8888","theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}""")
                .body(), "$.id");

        google.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(404)));
        HttpResponse<String> gone = api.post("/api/clients/" + clientId + "/google-details", "");
        google.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(500)));
        HttpResponse<String> down = api.post("/api/clients/" + clientId + "/google-details", "");
        HttpResponse<String> byHand = api.post("/api/clients/" + manual + "/google-details", "");
        HttpResponse<String> unknown = api.post("/api/clients/00000000-0000-0000-0000-000000000001/google-details", "");
        api.put("/api/settings/maps", "{\"mapsMonthlyLimitEnterprise\":900,\"mapsMonthlyLimitDetails\":0}");
        google.resetRequests();
        HttpResponse<String> blocked = api.post("/api/clients/" + clientId + "/google-details", "");

        assertThat(gone.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(gone.body(), "$.detail")).contains("não acha mais");
        assertThat(down.statusCode()).isEqualTo(502);
        assertThat(byHand.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(byHand.body(), "$.detail")).contains("cadastrado à mão");
        assertThat(unknown.statusCode()).isEqualTo(404);
        assertThat(blocked.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(blocked.body(), "$.detail")).contains("Limite local de 0 consultas de detalhes");
        google.verify(0, getRequestedFor(urlPathEqualTo(path)));
    }

    @Test
    void importarEmLotePulaSemTelefoneENaoContatarComOMotivo() {
        threePages();
        String id = runSearch(PADARIA_MARINGA);
        api.post("/api/do-not-contact", "{\"phone\":\"44 99888-3333\",\"countryCode\":\"BR\",\"reason\":\"pediu\"}");
        String results = results(id, "");
        List<String> ids = JsonPath.read(results, "$[*].id");

        HttpResponse<String> batch = api.post("/api/searches/" + id + "/results/import",
                "{\"resultIds\":[\"" + String.join("\",\"", ids) + "\"]}");

        assertThat(batch.statusCode()).as(batch.body()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(batch.body(), "$.imported[*].businessName"))
                .containsExactlyInAnyOrder("Padaria Pão Quente", "Padaria Vila Nova", "Panificadora Estrela");
        assertThat((List<String>) JsonPath.read(batch.body(), "$.skipped[*].businessName"))
                .containsExactlyInAnyOrder("Padaria Bom Dia", "Padaria Central");
        assertThat((List<String>) JsonPath.read(batch.body(), "$.skipped[*].error"))
                .anyMatch(e -> e.contains("Sem telefone")).anyMatch(e -> e.contains("não contatar"));
        assertThat((Boolean) result(results, "Padaria Central").get("doNotContact")).isTrue();
    }

    @Test
    void outraBuscaMarcaVistoImportadoEContatadoEmBuscasAnteriores() {
        threePages();
        String first = runSearch(PADARIA_MARINGA);
        String firstResults = results(first, "");
        String imported = JsonPath.read(api.post("/api/searches/" + first + "/results/"
                + result(firstResults, "Padaria Vila Nova").get("id") + "/import", "").body(), "$.clientId");
        jdbc.update("""
                insert into contact_attempt (client_id, kind, first_contact_mode, phone_e164, locale, message_rendered, sent_at)
                values (?::uuid, 'AMOSTRA', 'IMAGEM', '+5544997774444', 'pt-BR', 'oi', now())""", imported);
        jdbc.update("update known_place set last_status = 'CONTATADO', client_id = ?::uuid "
                + "where place_id = 'ChIJ-teste-vila-nova'", imported);
        api.post("/api/search-results/" + result(firstResults, "Padaria Central").get("id") + "/discard", "");

        String second = runSearch(PADARIA_MARINGA);
        String results = results(second, "?descartados=true");

        assertThat((String) JsonPath.read(results, "$[?(@.displayName == 'Padaria Pão Quente')].known.status").toString())
                .contains("VISTO");
        assertThat(result(results, "Padaria Vila Nova").get("known")).asString().contains("CONTATADO").contains(imported);
        assertThat(result(results, "Padaria Central").get("known")).asString().contains("DESCARTADO");
        // Na primeira busca, o "visto" desta mesma busca não é novidade.
        assertThat(result(results(first, ""), "Padaria Pão Quente").get("known")).isNull();
    }

    @Test
    void descartarTiraDaListaEDaParaVoltar() {
        threePages();
        String id = runSearch(PADARIA_MARINGA);
        Object resultId = result(results(id, ""), "Padaria Central").get("id");

        api.post("/api/search-results/" + resultId + "/discard", "");
        List<String> hidden = JsonPath.read(results(id, ""), "$[*].displayName");
        api.post("/api/search-results/" + resultId + "/discard", "{\"discarded\":false}");
        List<String> back = JsonPath.read(results(id, ""), "$[*].displayName");

        assertThat(hidden).doesNotContain("Padaria Central").hasSize(4);
        assertThat(back).contains("Padaria Central");
        assertThat(jdbc.queryForObject("select last_status from known_place where place_id = 'ChIJ-teste-central'",
                String.class)).isEqualTo("DESCARTADO");
    }

    @Test
    void retencaoApagaNaoImportadosCom30DiasEMantemKnownPlace() {
        threePages();
        String id = runSearch(PADARIA_MARINGA);
        api.post("/api/searches/" + id + "/results/" + result(results(id, ""), "Padaria Pão Quente").get("id") + "/import", "");
        jdbc.update("update search_result set expires_at = ?", java.sql.Timestamp.from(Instant.now().minusSeconds(60)));

        retention.purge();

        assertThat((List<String>) JsonPath.read(results(id, ""), "$[*].displayName")).containsExactly("Padaria Pão Quente");
        assertThat(jdbc.queryForObject("select count(*) from known_place", Integer.class)).isEqualTo(5);
    }

    @Test
    void tiposCuradosParaOFormulario() {
        List<Map<String, String>> types = JsonPath.read(api.get("/api/place-types").body(), "$");

        assertThat(types).hasSize(23).contains(Map.of("label", "Padaria", "type", "bakery"),
                Map.of("label", "Clínica veterinária", "type", "veterinary_care"));
    }
}
