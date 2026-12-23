package com.joao.vitrify.search;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Ficha do Google sem horário: na lista da busca e ao importar. O Google é o WireMock. */
class MissingHoursIntegrationTests extends LoggedInIntegrationTest {

    private static final String HOURS = "\"regularOpeningHours\":{\"periods\":[{\"open\":{\"day\":1,\"hour\":9,\"minute\":0},"
            + "\"close\":{\"day\":1,\"hour\":18,\"minute\":0}}]}";

    /** 24 horas de segunda a sábado, fechado no domingo: um período só, de segunda 00:00 a domingo 00:00. */
    private static final String ALL_DAY_BUT_SUNDAY = "\"regularOpeningHours\":{\"periods\":[{\"open\":{\"day\":1,\"hour\":0,"
            + "\"minute\":0},\"close\":{\"day\":0,\"hour\":0,\"minute\":0}}]}";

    @Autowired
    private WireMockServer google;

    @BeforeEach
    void reset() {
        google.resetAll();
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        google.stubFor(post(urlEqualTo("/v1/places:searchText")).willReturn(okJson("{\"places\":["
                + String.join(",", place("rita", "Moda Rita", 1, null), place("murphy", "Murphy Tailor", 2, HOURS),
                        place("nolan", "Nolan Tailor", 3, "\"websiteUri\":\"https://nolan.ie\"")) + "]}")));
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private static String place(String id, String name, int n, String extra) {
        return """
                {"id":"%s","displayName":{"text":"%s"},"businessStatus":"OPERATIONAL","userRatingCount":50,"rating":4.8,
                 "googleMapsUri":"https://maps.google.com/?cid=%s","internationalPhoneNumber":"+353 87 123 456%d",
                 "addressComponents":[{"longText":"Dublin","shortText":"Dublin","types":["locality"]}]%s}"""
                .formatted(id, name, id, n, extra == null ? "" : "," + extra);
    }

    /** A ficha como o Google a mostra na hora de importar. */
    private void googleShowsNow(String extra) {
        google.stubFor(get(urlPathEqualTo("/v1/places/rita")).willReturn(okJson("{\"id\":\"rita\",\"rating\":4.9"
                + (extra == null ? "" : "," + extra) + "}")));
    }

    private String runSearch() {
        HttpResponse<String> created = api.post("/api/searches",
                "{\"countryCode\":\"IE\",\"city\":\"Dublin\",\"categoryLabel\":\"Alfaiate\"}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            String search = search(id);
            if (!"RUNNING".equals(JsonPath.read(search, "$.status"))
                    && !(Boolean) JsonPath.read(search, "$.webCheck.running")) {
                return id;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        throw new AssertionError("a busca não terminou em 15 s");
    }

    private String search(String id) {
        return api.get("/api/searches/" + id).body();
    }

    private List<String> names(String id, String filters) {
        return JsonPath.read(api.get("/api/searches/" + id + "/results?" + filters).body(), "$[*].displayName");
    }

    private String rita(String id) {
        return ((List<String>) JsonPath.read(api.get("/api/searches/" + id + "/results").body(),
                "$[?(@.placeId == 'rita')].id")).getFirst();
    }

    private String importedRita() {
        String id = runSearch();
        HttpResponse<String> imported = api.post("/api/searches/" + id + "/results/" + rita(id) + "/import", "");
        assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
        return api.get("/api/clients/" + JsonPath.read(imported.body(), "$.clientId")).body();
    }

    // ── Na busca ──────────────────────────────────────────────────────────────

    @Test
    void aListaMostraQuemEstaSemHorarioEOFiltroSoFicaComEles() {
        String id = runSearch();

        assertThat((List<String>) JsonPath.read(api.get("/api/searches/" + id + "/results").body(),
                "$[?(@.withoutHours == true)].displayName")).containsExactlyInAnyOrder("Moda Rita", "Nolan Tailor");
        assertThat(names(id, "semHorario=true")).containsExactlyInAnyOrder("Moda Rita", "Nolan Tailor");
        assertThat(names(id, "semHorario=true&semSite=true")).containsExactly("Moda Rita");
        assertThat(names(id, "semHorario=false")).hasSize(3);
    }

    /** Quem já tem site recebe a mensagem normal: não entra na conta dos que têm o que avisar. */
    @Test
    void aContaESoDosSemSiteEmAberto() {
        String id = runSearch();

        assertThat((Integer) JsonPath.read(search(id), "$.withoutHours")).isEqualTo(1);
        assertThat((List<Integer>) JsonPath.read(api.get("/api/searches").body(), "$[*].withoutHours")).containsExactly(1);

        api.post("/api/search-results/" + rita(id) + "/discard", "{\"discarded\":true}");
        assertThat((Integer) JsonPath.read(search(id), "$.withoutHours")).isZero();
    }

    @Test
    void quemAbre24HorasEFechaUmDiaTemHorario() {
        google.stubFor(post(urlEqualTo("/v1/places:searchText")).willReturn(okJson("{\"places\":["
                + place("rita", "Moda Rita", 1, ALL_DAY_BUT_SUNDAY) + "]}")));
        String id = runSearch();

        assertThat(names(id, "semHorario=false")).containsExactly("Moda Rita");
        assertThat(names(id, "semHorario=true")).isEmpty();
        assertThat((Integer) JsonPath.read(search(id), "$.withoutHours")).isZero();
    }

    // ── Na importação ─────────────────────────────────────────────────────────

    @Test
    void continuandoSemHorarioOCadastroVemMarcado() {
        googleShowsNow(null);

        String client = importedRita();

        assertThat((Boolean) JsonPath.read(client, "$.googleHoursMissing")).isTrue();
        assertThat((Object) JsonPath.read(client, "$.openingHours")).isNull();
    }

    @Test
    void seJaColocaramOHorarioEleVemProCadastroSemAMarca() {
        googleShowsNow(HOURS);

        String client = importedRita();

        assertThat((Boolean) JsonPath.read(client, "$.googleHoursMissing")).isFalse();
        assertThat((String) JsonPath.read(client, "$.openingHours.MON[0].open")).isEqualTo("09:00");
    }

    @Test
    void quemAbre24HorasEFechaUmDiaVemComOHorario() {
        googleShowsNow(ALL_DAY_BUT_SUNDAY);

        String client = importedRita();

        assertThat((Boolean) JsonPath.read(client, "$.googleHoursMissing")).isFalse();
        assertThat((String) JsonPath.read(client, "$.openingHours.SAT[0].close")).isEqualTo("23:59");
        assertThat((Map<String, Object>) JsonPath.read(client, "$.openingHours")).hasSize(6).doesNotContainKey("SUN");
    }

    @Test
    void semOsDetalhesDoGoogleValeOQueABuscaViu() {
        String client = importedRita(); // o WireMock responde 404 à ficha

        assertThat((Boolean) JsonPath.read(client, "$.googleHoursMissing")).isTrue();
    }
}
