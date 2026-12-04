package com.joao.vitrify.search;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.PlacesMockConfiguration;
import com.joao.vitrify.search.web.WebPresence.Link;
import com.joao.vitrify.search.web.WebPresence.Page;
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
 * Verificação na web depois da busca: quem não ligou o site à ficha do Maps é pesquisado pelo nome.
 * O Google e a Tavily são o mesmo WireMock; a Tavily de verdade nunca é chamada.
 */
class WebCheckIntegrationTests extends LoggedInIntegrationTest {

    private static final String LAVA_DUBLIN = """
            {"countryCode":"IE","city":"Dublin","categoryLabel":"Lava-rápido","placesType":"car_wash"}""";

    /** Site com a cidade, Instagram com a cidade e um guia: o caso real do Save H2O. */
    private static final String SAVE_H2O = webResults("""
            {"title":"Save H2O - Locally Irish","url":"https://www.locallyirish.ie/business/save-h2o",
             "content":"Save H2O, Dublin, 087 123 4567","score":0.9,"raw_content":null},
            {"title":"Waterless Car Cleaning | Save H2O","url":"https://www.save-h2o.com/services",
             "content":"Mobile car cleaning in Dublin","score":0.8},
            {"title":"Save H2O (@saveh2o.ie) • Instagram photos","url":"https://www.instagram.com/saveh2o.ie/",
             "content":"Car cleaning in Dublin","score":0.7},""");

    /** Nome igual, sem telefone: pode ser de outro. */
    private static final String SMYTHS = webResults(
            "{\"title\":\"Smyths\",\"url\":\"https://smyths.ie/\",\"content\":\"Smyths. Dublin\"},");

    private static final String NOTHING = webResults("");

    @Autowired
    private WireMockServer google;

    @Autowired
    private SearchRetention retention;

    @Autowired
    private PlacesMockConfiguration.FakeSites sites;

    @BeforeEach
    void turnOn() {
        google.resetAll();
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        jdbc.update("update app_settings set web_search_monthly_limit = 900");
        webFinds("", NOTHING, 9);
        sites.pages.clear();
        sites.opened.clear();
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    /** Uma busca de verdade traz de 10 a 20, quase tudo de outros; com menos de 5, o app pergunta de novo. */
    private static String webResults(String own) {
        return "{\"query\":\"x\",\"results\":[" + own + IntStream.rangeClosed(1, 5).mapToObj(i -> """
                {"title":"Car wash guide %1$d","url":"https://guide%1$d.example/dublin","content":"Dublin"}"""
                .formatted(i)).collect(Collectors.joining(",")) + "]}";
    }

    private static String place(String id, String name, String phone, String website) {
        return """
                {"id":"%s","displayName":{"text":"%s"},"businessStatus":"OPERATIONAL","userRatingCount":50,"rating":4.8,
                 "addressComponents":[{"longText":"Dublin","shortText":"Dublin","types":["locality"]}]%s%s}"""
                .formatted(id, name, phone == null ? "" : ",\"internationalPhoneNumber\":\"" + phone + "\"",
                        website == null ? "" : ",\"websiteUri\":\"" + website + "\"");
    }

    private void googleFinds(String... places) {
        google.stubFor(post(urlEqualTo("/v1/places:searchText"))
                .willReturn(okJson("{\"places\":[" + String.join(",", places) + "]}")));
    }

    private void saveH2oAndSmyths() {
        googleFinds(place("save", "Save H2O Mobile Car Dry Cleaning", "+353 87 123 4567", null),
                place("smyths", "Smyths", "+353 87 999 8888", null));
        webFinds("Save H2O", SAVE_H2O, 1);
        webFinds("Smyths", SMYTHS, 1);
    }

    private void webFinds(String name, String body, int priority) {
        google.stubFor(post(urlEqualTo("/search")).atPriority(priority)
                .withRequestBody(matchingJsonPath("$.query", containing(name))).willReturn(okJson(body)));
    }

    private void webAnswers(int status) {
        google.stubFor(post(urlEqualTo("/search")).atPriority(1).willReturn(aResponse().withStatus(status)));
    }

    /** Cria, espera a busca e depois a verificação (a tela faz o mesmo). */
    private String runSearch() {
        HttpResponse<String> created = api.post("/api/searches", LAVA_DUBLIN);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        return waitFor(id);
    }

    private String waitFor(String id) {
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
        throw new AssertionError("a verificação não terminou em 15 s");
    }

    private String search(String id) {
        return api.get("/api/searches/" + id).body();
    }

    private Map<String, Object> progress(String id) {
        return JsonPath.read(search(id), "$.webCheck");
    }

    private List<String> names(String id, String query) {
        return JsonPath.read(api.get("/api/searches/" + id + "/results" + query).body(), "$[*].displayName");
    }

    private Map<String, Object> result(String id, String name) {
        List<Map<String, Object>> found = JsonPath.read(api.get("/api/searches/" + id + "/results").body(),
                "$[?(@.displayName =~ /" + name + ".*/)]");
        assertThat(found).as(name).hasSize(1);
        return found.getFirst();
    }

    private static Map<String, Object> link(String url, boolean sure) {
        return Map.of("url", url, "sure", sure);
    }

    private HttpResponse<String> decide(String id, String name, String kind, boolean mine) {
        return api.post("/api/search-results/" + result(id, name).get("id") + "/web-link",
                "{\"kind\":\"%s\",\"mine\":%s}".formatted(kind, mine));
    }

    private String importOne(String id, String name) {
        HttpResponse<String> imported = api.post("/api/searches/" + id + "/results/" + result(id, name).get("id")
                + "/import", "");
        assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
        return api.get("/api/clients/" + JsonPath.read(imported.body(), "$.clientId")).body();
    }

    private void verifyWebCalls(int count) {
        google.verify(count, postRequestedFor(urlEqualTo("/search")));
    }

    // ── Depois da busca ───────────────────────────────────────────────────────

    @Test
    void depoisDaBuscaAchaOSiteQueNaoEstaNoMapsEIgnoraOGuia() {
        saveH2oAndSmyths();

        String id = runSearch();

        Map<String, Object> save = result(id, "Save H2O");
        assertThat(save.get("websiteUri")).isNull(); // no Google continua sem
        assertThat(save).containsEntry("websiteKind", "SITE").containsEntry("score", 30);
        assertThat((Map<String, Object>) save.get("web"))
                .containsEntry("website", link("https://www.save-h2o.com", true))
                .containsEntry("instagram", link("https://www.instagram.com/saveh2o.ie", true))
                .containsEntry("facebook", null);
        // O duvidoso não muda nada: continua "sem site", com os pontos de antes, até eu conferir.
        Map<String, Object> smyths = result(id, "Smyths");
        assertThat(smyths).containsEntry("websiteKind", "NONE").containsEntry("score", 70);
        assertThat((Map<String, Object>) smyths.get("web")).containsEntry("website", link("https://smyths.ie", false));
        assertThat(names(id, "?semSite=true")).containsExactly("Smyths");
        assertThat(progress(id)).containsEntry("state", "ON").containsEntry("checked", 2).containsEntry("pending", 0)
                .containsEntry("sites", 1).containsEntry("toConfirm", 1).containsEntry("error", null);

        // Só o nome e a cidade saem daqui, com preferência para o país e a chave no header.
        google.verify(1, postRequestedFor(urlEqualTo("/search"))
                .withHeader("Authorization", equalTo("Bearer " + PlacesMockConfiguration.TEST_WEB_KEY))
                .withRequestBody(equalToJson("""
                        {"query":"Save H2O Mobile Car Dry Cleaning Dublin","topic":"general","search_depth":"basic",
                         "max_results":20,"country":"ireland"}""")));
        assertThat(jdbc.queryForObject("select count(*) from api_usage_log where sku = 'WEB_SEARCH' and search_id = ?::uuid",
                Integer.class, id)).isEqualTo(2);
        // As requisições da busca continuam sendo só as do Google.
        assertThat((Integer) JsonPath.read(search(id), "$.requestsUsed")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(api.get("/api/usage/maps").body(), "$.webUsed")).isEqualTo(2);
    }

    @Test
    void soGastaConsultaComQuemParecePrecisarDeSite() {
        googleFinds(place("com-site", "Já Tem Site", "+353 87 111 1111", "https://jatem.ie"),
                place("sem-telefone", "Sem Telefone", null, null),
                place("so-instagram", "So Instagram", "+353 87 222 2222", "https://instagram.com/soinstagram"));

        String id = runSearch();

        verifyWebCalls(1);
        google.verify(1, postRequestedFor(urlEqualTo("/search"))
                .withRequestBody(matchingJsonPath("$.query", equalTo("So Instagram Dublin"))));
        assertThat(result(id, "So Instagram")).containsEntry("websiteKind", "SOCIAL");
        assertThat(result(id, "Já Tem Site").get("web")).isNull();
    }

    /** O resumo da busca quase nunca tem o telefone; a página inicial do candidato quase sempre tem. */
    @Test
    void abreAPaginaInicialDoCandidatoParaTerProva() {
        saveH2oAndSmyths();
        sites.pages.put("https://smyths.ie", new Page("https://smyths.ie", "Smyths Valeting",
                "Call us: tel:+353879998888 https://www.instagram.com/smyths_valet_dublin/ " + "Car valeting. ".repeat(50)));

        String id = runSearch();

        assertThat(sites.opened).containsExactlyInAnyOrder("https://www.save-h2o.com", "https://smyths.ie");
        assertThat(result(id, "Smyths")).containsEntry("websiteKind", "SITE");
        assertThat((Map<String, Object>) result(id, "Smyths").get("web"))
                .containsEntry("website", link("https://smyths.ie", true))
                .containsEntry("instagram", link("https://www.instagram.com/smyths_valet_dublin", true));
        // Fora do ar: fica valendo o que a busca mostrou.
        assertThat((Map<String, Object>) result(id, "Save H2O").get("web"))
                .containsEntry("website", link("https://www.save-h2o.com", true));
        verifyWebCalls(2); // abrir o site não é consulta
    }

    /** Com o país como preferência, a Tavily às vezes não devolve nada: pergunta de novo com ele no texto. */
    @Test
    void voltouQuaseNadaPerguntaDeNovoSemAPreferenciaDePais() {
        googleFinds(place("save", "Save H2O", "+353 87 123 4567", null));
        webFinds("Save H2O", "{\"results\":[]}", 2);
        webFinds("Save H2O Dublin Ireland", SAVE_H2O, 1);

        String id = runSearch();

        verifyWebCalls(2);
        google.verify(1, postRequestedFor(urlEqualTo("/search")).withRequestBody(equalToJson("""
                {"query":"Save H2O Dublin Ireland","topic":"general","search_depth":"basic","max_results":20}""")));
        assertThat(result(id, "Save H2O")).containsEntry("websiteKind", "SITE");
        assertThat((Integer) JsonPath.read(api.get("/api/usage/maps").body(), "$.webUsed")).isEqualTo(2);
    }

    @Test
    void omesmoLugarEmOutraBuscaReaproveitaPor30Dias() {
        saveH2oAndSmyths();
        runSearch();
        verifyWebCalls(2);

        String second = runSearch();

        verifyWebCalls(2);
        assertThat(result(second, "Save H2O")).containsEntry("websiteKind", "SITE").containsEntry("score", 30);

        jdbc.update("update web_check set checked_at = now() - interval '31 days'");
        runSearch();
        verifyWebCalls(4);
    }

    @Test
    void comLimiteZeroNaoVerificaMasUsaOQueJaSabe() {
        saveH2oAndSmyths();
        runSearch();
        api.put("/api/settings/maps", "{\"mapsMonthlyLimitEnterprise\":900,\"webSearchMonthlyLimit\":0}");
        google.resetRequests();

        String id = runSearch();

        verifyWebCalls(0);
        assertThat(progress(id)).containsEntry("state", "OFF");
        assertThat(result(id, "Save H2O")).containsEntry("websiteKind", "SITE");
        HttpResponse<String> button = api.post("/api/searches/" + id + "/web-check", "");
        assertThat(button.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(button.body(), "$.detail")).contains("desligada");
    }

    // ── Cota e erros ──────────────────────────────────────────────────────────

    @Test
    void noLimiteDoMesParaEDizQuantosFaltam() {
        saveH2oAndSmyths();
        HttpResponse<String> tooHigh = api.put("/api/settings/maps",
                "{\"mapsMonthlyLimitEnterprise\":900,\"webSearchMonthlyLimit\":901}");
        HttpResponse<String> lowered = api.put("/api/settings/maps",
                "{\"mapsMonthlyLimitEnterprise\":900,\"webSearchMonthlyLimit\":1}");

        String id = runSearch();

        assertThat((String) JsonPath.read(tooHigh.body(), "$.errors.webSearchMonthlyLimit")).contains("Entre 0 e 900");
        assertThat((Integer) JsonPath.read(lowered.body(), "$.webSearchMonthlyLimit")).isEqualTo(1);
        verifyWebCalls(1);
        assertThat((String) JsonPath.read(search(id), "$.status")).isEqualTo("DONE");
        assertThat((Object) JsonPath.read(search(id), "$.error")).isNull(); // a busca não tem culpa
        Map<String, Object> progress = progress(id);
        assertThat(progress).containsEntry("checked", 1).containsEntry("pending", 1);
        assertThat((String) progress.get("error")).contains("Limite local de 1 verificações na web");

        HttpResponse<String> button = api.post("/api/searches/" + id + "/web-check", "");
        assertThat(button.statusCode()).isEqualTo(409);
        verifyWebCalls(1);
    }

    @Test
    void chaveRecusadaOuCreditosNoFimParamNaPrimeiraSemVazarAChave() {
        saveH2oAndSmyths();
        webAnswers(401);
        String refused = runSearch();
        verifyWebCalls(1);
        assertThat((String) progress(refused).get("error")).contains("TAVILY_API_KEY")
                .doesNotContain(PlacesMockConfiguration.TEST_WEB_KEY);

        webAnswers(432);
        String noCredits = runSearch();
        verifyWebCalls(2);
        assertThat((String) progress(noCredits).get("error")).contains("créditos da Tavily acabaram");
        assertThat(progress(noCredits)).containsEntry("pending", 2);
    }

    @Test
    void instabilidadeTentaDeNovoUmaVezEOBotaoContinuaDeOndeParou() {
        saveH2oAndSmyths();
        webAnswers(500);
        String id = runSearch();
        verifyWebCalls(2); // a primeira e uma repetição; depois para
        assertThat((String) progress(id).get("error")).contains("HTTP 500");

        saveH2oAndSmyths();
        HttpResponse<String> button = api.post("/api/searches/" + id + "/web-check", "");
        assertThat(button.statusCode()).as(button.body()).isEqualTo(202);
        waitFor(id);

        assertThat(progress(id)).containsEntry("checked", 2).containsEntry("pending", 0).containsEntry("error", null);
        assertThat(result(id, "Save H2O")).containsEntry("websiteKind", "SITE");
    }

    /** Uma pergunta que a Tavily não aceita não pode deixar os outros sem verificação. */
    @Test
    void perguntaRecusadaPulaSoAquele() {
        saveH2oAndSmyths();
        google.stubFor(post(urlEqualTo("/search")).atPriority(1)
                .withRequestBody(matchingJsonPath("$.query", containing("Save H2O"))).willReturn(aResponse().withStatus(422)));

        String id = runSearch();

        assertThat(progress(id)).containsEntry("checked", 1).containsEntry("pending", 1);
        assertThat((String) progress(id).get("error")).startsWith("Save H2O");
        assertThat(result(id, "Smyths").get("web")).isNotNull();
    }

    // ── Conferir ──────────────────────────────────────────────────────────────

    @Test
    void confirmarODuvidosoVirasSiteERecusarNaoVoltaNemNaProximaVerificacao() {
        saveH2oAndSmyths();
        String id = runSearch();

        assertThat(decide(id, "Smyths", "WEBSITE", true).statusCode()).isEqualTo(200);
        assertThat(result(id, "Smyths")).containsEntry("websiteKind", "SITE").containsEntry("score", 30);

        assertThat(decide(id, "Smyths", "WEBSITE", false).statusCode()).isEqualTo(200);
        assertThat(result(id, "Smyths")).containsEntry("websiteKind", "NONE").containsEntry("score", 70);
        assertThat(decide(id, "Smyths", "WEBSITE", false).statusCode()).isEqualTo(409); // já não está lá

        jdbc.update("update web_check set checked_at = now() - interval '31 days'");
        String again = runSearch();
        assertThat((Map<String, Object>) result(again, "Smyths").get("web")).containsEntry("website", null);
        assertThat(api.post("/api/search-results/" + result(again, "Smyths").get("id") + "/web-link", "{}").statusCode())
                .isEqualTo(400);
    }

    @Test
    void recusarUmSiteCertoErradoDevolveOLead() {
        saveH2oAndSmyths();
        String id = runSearch();

        decide(id, "Save H2O", "WEBSITE", false);

        // Ainda tem o Instagram: "só rede social", 30 + 20 (celular) + 10 (avaliações).
        assertThat(result(id, "Save H2O")).containsEntry("websiteKind", "SOCIAL").containsEntry("score", 60);
        assertThat(names(id, "?semSite=true")).hasSize(2);
    }

    // ── Cadastro ──────────────────────────────────────────────────────────────

    /** Importar e descartar encolhiam o resumo, e a lista continuava mostrando os sites achados. */
    @Test
    void resumoContaTambemQuemJaImporteiOuDescartei() {
        saveH2oAndSmyths();
        String id = runSearch();

        importOne(id, "Save H2O");
        assertThat(progress(id)).containsEntry("checked", 2).containsEntry("sites", 1).containsEntry("toConfirm", 1);

        api.post("/api/search-results/" + result(id, "Smyths").get("id") + "/discard", "{\"discarded\":true}");
        assertThat(progress(id)).containsEntry("checked", 2).containsEntry("sites", 1).containsEntry("pending", 0)
                .containsEntry("toConfirm", 0); // descartado, não há o que conferir
    }

    @Test
    void importarPreencheSoOQueTemCerteza() {
        saveH2oAndSmyths();
        String id = runSearch();

        String save = importOne(id, "Save H2O");
        String smyths = importOne(id, "Smyths");

        assertThat((String) JsonPath.read(save, "$.website")).isEqualTo("https://www.save-h2o.com");
        assertThat((String) JsonPath.read(save, "$.instagram")).isEqualTo("https://www.instagram.com/saveh2o.ie");
        assertThat((Object) JsonPath.read(smyths, "$.website")).isNull();
        // Quem virou cliente não gasta mais consulta, nem em outra busca.
        google.resetRequests();
        jdbc.update("delete from web_check");
        runSearch();
        verifyWebCalls(0);
    }

    @Test
    void noCadastroMostraOQueAchouSemGravarEReaproveitaAMesmaPergunta() {
        webFinds("Save H2O", SAVE_H2O, 1);
        String body = """
                {"businessName":"Save H2O","category":"Lava-rápido","countryCode":"IE","city":"Dublin",
                 "phone":"+353 87 123 4567","theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}""";
        String manual = JsonPath.read(api.post("/api/clients", body).body(), "$.id");
        String maps = JsonPath.read(api.post("/api/clients", body).body(), "$.id");
        jdbc.update("update client set place_id = 'save' where id = ?::uuid", maps);

        HttpResponse<String> first = api.post("/api/clients/" + maps + "/web-check", "");
        HttpResponse<String> second = api.post("/api/clients/" + maps + "/web-check", "");
        HttpResponse<String> byHand = api.post("/api/clients/" + manual + "/web-check", "");

        assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
        assertThat((Map<String, Object>) JsonPath.read(first.body(), "$.website"))
                .isEqualTo(link("https://www.save-h2o.com", true));
        assertThat((Boolean) JsonPath.read(first.body(), "$.reused")).isFalse();
        assertThat((Boolean) JsonPath.read(second.body(), "$.reused")).isTrue();
        assertThat((Boolean) JsonPath.read(byHand.body(), "$.reused")).isFalse();
        verifyWebCalls(2);
        assertThat((Object) JsonPath.read(api.get("/api/clients/" + maps).body(), "$.website")).isNull();

        // Com o nome corrigido, é outra pergunta.
        api.put("/api/clients/" + maps, body.replace("Save H2O", "Save H2O Car Cleaning"));
        api.post("/api/clients/" + maps + "/web-check", "");
        verifyWebCalls(3);

        webAnswers(401);
        HttpResponse<String> refused = api.post("/api/clients/" + manual + "/web-check", "");
        assertThat(refused.statusCode()).isEqualTo(502);
        assertThat(api.post("/api/clients/00000000-0000-0000-0000-000000000001/web-check", "").statusCode()).isEqualTo(404);
    }

    // ── Guardar ───────────────────────────────────────────────────────────────

    @Test
    void retencaoApagaCom60DiasEGuardaSoOQueEuRecusei() {
        saveH2oAndSmyths();
        String id = runSearch();
        decide(id, "Smyths", "WEBSITE", false);
        jdbc.update("update web_check set checked_at = now() - interval '61 days'");

        retention.purge();

        assertThat(jdbc.queryForList("select place_id from web_check", String.class)).containsExactly("smyths");
    }

    @Test
    void naoAcharDestaVezNaoApagaOQueEuJaTinha() {
        Link sure = new Link("https://a.ie", true);
        Link doubt = new Link("https://a.ie", false);
        Link other = new Link("https://b.ie", false);

        assertThat(WebChecks.merge(sure, null, List.of())).isEqualTo(sure);
        assertThat(WebChecks.merge(sure, doubt, List.of())).isEqualTo(sure);
        assertThat(WebChecks.merge(sure, other, List.of())).isEqualTo(sure);
        assertThat(WebChecks.merge(doubt, other, List.of())).isEqualTo(other);
        assertThat(WebChecks.merge(null, other, List.of("https://b.ie"))).isNull();
    }
}
