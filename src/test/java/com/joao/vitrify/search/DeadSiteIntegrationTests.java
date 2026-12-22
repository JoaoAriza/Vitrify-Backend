package com.joao.vitrify.search;

import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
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
import com.joao.vitrify.shared.web.SiteDns.Answer;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Site fora do ar: o link do Google leva a um domínio que não existe mais. O DNS é o FakeDns; o Google e a
 * Tavily, o WireMock.
 */
class DeadSiteIntegrationTests extends LoggedInIntegrationTest {

    private static final String LINK = "https://www.moda-rita.ie/contact?utm=google";

    @Autowired
    private WireMockServer google;

    @Autowired
    private PlacesMockConfiguration.FakeSites sites;

    @Autowired
    private DeadSites deadSites;

    @BeforeEach
    void reset() {
        google.resetAll();
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        sites.pages.clear();
        sites.opened.clear();
        sites.guessed.clear();
        googleFinds(place("rita", "Moda Rita", "+353 87 123 4567", LINK),
                place("murphy", "Murphy Tailor", "+353 87 999 8888", "https://murphy.ie"),
                place("nolan", "Nolan Tailor", "+353 87 777 6666", null));
        dns.answers.put("moda-rita.ie", Answer.GONE);
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private static String place(String id, String name, String phone, String website) {
        return """
                {"id":"%s","displayName":{"text":"%s"},"businessStatus":"OPERATIONAL","userRatingCount":50,"rating":4.8,
                 "googleMapsUri":"https://maps.google.com/?cid=%s","internationalPhoneNumber":"%s",
                 "addressComponents":[{"longText":"Dublin","shortText":"Dublin","types":["locality"]}]%s}"""
                .formatted(id, name, id, phone, website == null ? "" : ",\"websiteUri\":\"" + website + "\"");
    }

    private void googleFinds(String... places) {
        google.stubFor(post(urlEqualTo("/v1/places:searchText"))
                .willReturn(okJson("{\"places\":[" + String.join(",", places) + "]}")));
    }

    /** A ficha como o Google a mostra na hora de importar. */
    private void googleShowsNow(String website) {
        google.stubFor(get(urlPathEqualTo("/v1/places/rita")).willReturn(okJson("{\"id\":\"rita\",\"rating\":4.9"
                + (website == null ? "" : ",\"websiteUri\":\"" + website + "\"") + "}")));
    }

    private void webFinds(String own) {
        jdbc.update("update app_settings set web_search_monthly_limit = 900");
        google.stubFor(post(urlEqualTo("/search")).atPriority(9).willReturn(okJson(webResults(""))));
        google.stubFor(post(urlEqualTo("/search")).atPriority(1)
                .withRequestBody(matchingJsonPath("$.query", containing("Moda Rita"))).willReturn(okJson(webResults(own))));
    }

    private static String webResults(String own) {
        return "{\"query\":\"x\",\"results\":[" + own + IntStream.rangeClosed(1, 5).mapToObj(i -> """
                {"title":"Tailor guide %1$d","url":"https://guide%1$d.example/dublin","content":"Dublin"}"""
                .formatted(i)).collect(Collectors.joining(",")) + "]}";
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

    private int deadIn(String id) {
        return JsonPath.read(search(id), "$.deadSites");
    }

    private List<String> withoutSite(String id) {
        return JsonPath.read(api.get("/api/searches/" + id + "/results?semSite=true").body(), "$[*].displayName");
    }

    private Map<String, Object> rita(String id) {
        List<Map<String, Object>> found = JsonPath.read(api.get("/api/searches/" + id + "/results").body(),
                "$[?(@.placeId == 'rita')]");
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    private HttpResponse<String> importRita(String id) {
        return api.post("/api/searches/" + id + "/results/" + rita(id).get("id") + "/import", "");
    }

    private String client(HttpResponse<String> imported) {
        assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
        return api.get("/api/clients/" + JsonPath.read(imported.body(), "$.clientId")).body();
    }

    // ── Na busca ──────────────────────────────────────────────────────────────

    @Test
    void aBuscaJaTerminaComOSiteForaDoArMarcadoENoTopoDoSoSemSite() {
        String id = runSearch();

        assertThat(rita(id)).containsEntry("websiteKind", "DEAD").containsEntry("score", 80) // 50 + celular + avaliações
                .containsEntry("websiteUri", LINK);
        assertThat(withoutSite(id)).containsExactly("Moda Rita", "Nolan Tailor");
        assertThat(deadIn(id)).isEqualTo(1);
        assertThat((List<Integer>) JsonPath.read(api.get("/api/searches").body(), "$[*].deadSites")).containsExactly(1);

        // Descartado ou importado, sai da conta: ela é para eu achar o que falta ver.
        api.post("/api/search-results/" + rita(id).get("id") + "/discard", "{\"discarded\":true}");
        assertThat(deadIn(id)).isZero();
    }

    @Test
    void semRespostaDoDnsContinuaComoTemSite() {
        dns.answers.put("moda-rita.ie", Answer.UNKNOWN);

        String id = runSearch();

        assertThat(rita(id)).containsEntry("websiteKind", "SITE").containsEntry("score", 30);
        assertThat(deadIn(id)).isZero();
    }

    /** A busca na web lembra por meses de um site que já não existe: achar o mesmo endereço não é achar um site. */
    @Test
    void averificacaoNaWebNaoRessuscitaOMesmoEndereco() {
        webFinds("""
                {"title":"Moda Rita","url":"https://moda-rita.ie/","content":"Moda Rita, Dublin, 087 123 4567"},""");

        String id = runSearch();

        google.verify(2, postRequestedFor(urlEqualTo("/search"))); // Rita e Nolan; quem tem site não gasta
        assertThat(rita(id)).containsEntry("websiteKind", "DEAD");
        assertThat((Map<String, Object>) rita(id).get("web")).containsEntry("website", null);
    }

    @Test
    void quemSoTrocouDeEnderecoVoltaATerSite() {
        webFinds("""
                {"title":"Moda Rita","url":"https://ritatailor.ie/","content":"Moda Rita, Dublin, 087 123 4567"},""");

        String id = runSearch();

        assertThat(rita(id)).containsEntry("websiteKind", "SITE").containsEntry("score", 30);
        assertThat(withoutSite(id)).containsExactly("Nolan Tailor");
        // Desmentido por mim, volta a ser quem tem o site fora do ar, e não "tem site".
        api.post("/api/search-results/" + rita(id).get("id") + "/web-link", "{\"kind\":\"WEBSITE\",\"mine\":false}");
        assertThat(rita(id)).containsEntry("websiteKind", "DEAD");
    }

    // ── Os guardados ──────────────────────────────────────────────────────────

    @Test
    void osGuardadosSaoConferidosDeNovoQuandoPassaOPrazo() {
        dns.answers.clear();
        String id = runSearch();
        assertThat(rita(id)).containsEntry("websiteKind", "SITE");

        dns.answers.put("moda-rita.ie", Answer.GONE);
        assertThat(deadSites.sweep()).isZero(); // conferido agora há pouco
        jdbc.update("update search_result set site_checked_at = null"); // os de antes desta versão
        assertThat(deadSites.sweep()).isEqualTo(1);
        assertThat(rita(id)).containsEntry("websiteKind", "DEAD").containsEntry("score", 80);

        dns.answers.clear(); // renovaram o domínio
        jdbc.update("update search_result set site_checked_at = now() - interval '4 days'");
        assertThat(deadSites.sweep()).isZero();
        assertThat(rita(id)).containsEntry("websiteKind", "SITE").containsEntry("score", 30);
    }

    // ── Na importação ─────────────────────────────────────────────────────────

    @Test
    void oLinkMortoVaiParaAMensagemENaoParaAVitrine() {
        googleShowsNow(LINK);

        String client = client(importRita(runSearch()));

        assertThat((String) JsonPath.read(client, "$.website")).isNull();
        assertThat((String) JsonPath.read(client, "$.deadWebsite")).isEqualTo(LINK);
    }

    @Test
    void semOsDetalhesDoGoogleValeOLinkDaBusca() {
        String client = client(importRita(runSearch())); // o WireMock responde 404 à ficha

        assertThat((String) JsonPath.read(client, "$.deadWebsite")).isEqualTo(LINK);
    }

    @Test
    void seTiraramOLinkDoGoogleImportaComoSemSite() {
        googleShowsNow(null);
        String id = runSearch();

        String client = client(importRita(id));

        assertThat((String) JsonPath.read(client, "$.website")).isNull();
        assertThat((String) JsonPath.read(client, "$.deadWebsite")).isNull();
        assertThat(rita(id)).containsEntry("websiteKind", "NONE");
    }

    /** Caso real (Skotii): entre a busca e hoje, trocaram o link por um site que funciona. */
    @Test
    void seOGoogleMostraOutroSiteNaoImportaEDizPorQue() {
        googleShowsNow("https://ritatailor.ie/");
        String id = runSearch();

        HttpResponse<String> refused = importRita(id);

        assertThat(refused.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(refused.body(), "$.detail")).contains("outro site (ritatailor.ie)");
        assertThat(jdbc.queryForObject("select count(*) from client", Integer.class)).isZero();
        assertThat(rita(id)).containsEntry("websiteKind", "SITE").containsEntry("websiteUri", "https://ritatailor.ie/");
        // Se ainda assim eu quiser, importa como qualquer um que tem site.
        assertThat((String) JsonPath.read(client(importRita(id)), "$.website")).isEqualTo("https://ritatailor.ie/");
    }

    @Test
    void seODominioVoltouNaoImportaEDizPorQue() {
        googleShowsNow(LINK);
        String id = runSearch();
        dns.answers.clear();

        HttpResponse<String> refused = importRita(id);

        assertThat(refused.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(refused.body(), "$.detail")).contains("moda-rita.ie").contains("voltou a existir");
        assertThat(rita(id)).containsEntry("websiteKind", "SITE");
    }

    @Test
    void seODnsNaoRespondeNaHoraDeImportarValeOQueABuscaViu() {
        googleShowsNow(LINK);
        String id = runSearch();
        dns.answers.put("moda-rita.ie", Answer.UNKNOWN);

        assertThat((String) JsonPath.read(client(importRita(id)), "$.deadWebsite")).isEqualTo(LINK);
    }
}
