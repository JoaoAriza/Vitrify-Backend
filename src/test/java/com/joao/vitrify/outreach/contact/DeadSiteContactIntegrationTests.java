package com.joao.vitrify.outreach.contact;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.shared.web.SiteDns.Answer;
import com.joao.vitrify.showcase.ShowcaseService;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** O primeiro contato de quem tem no Google o link de um site que não existe mais. */
class DeadSiteContactIntegrationTests extends LoggedInIntegrationTest {

    /** Quarta-feira, 10:00 em São Paulo e 14:00 em Roma: as duas janelas abertas. */
    private static final Instant WED_10H = Instant.parse("2026-12-02T13:00:00Z");
    private static final String LINK = "https://www.sartoria-rita.it/contatti?utm=google";

    @Autowired
    private ShowcaseService showcases;

    @BeforeEach
    void reset() {
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        jdbc.update("update app_settings set sender_name = 'João', sender_company = null, first_contact_mode = 'VIDEO'");
        clock.set(WED_10H);
        dns.answers.put("sartoria-rita.it", Answer.GONE);
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private static String body(String name, String country, String city, String phone, String website, String dead) {
        return """
                {"businessName":"%s","category":"Alfaiate","countryCode":"%s","city":"%s","phone":"%s",
                 "website":%s,"deadWebsite":%s,"theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}"""
                .formatted(name, country, city, phone, quoted(website), quoted(dead));
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private String client(String name, String country, String city, String phone, String website, String dead) {
        HttpResponse<String> created = api.post("/api/clients", body(name, country, city, phone, website, dead));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        showcases.createVersion(UUID.fromString(id));
        return id;
    }

    private String rita() {
        return client("Sartoria Rita", "IT", "Torino", "347 123 4567", null, LINK);
    }

    private String preview(String clientId) {
        return api.get("/api/clients/" + clientId + "/contact-preview").body();
    }

    private String today() {
        return api.get("/api/queue/today").body();
    }

    // ── A mensagem ────────────────────────────────────────────────────────────

    @Test
    void avisaDoLinkQuebradoSoTextoMesmoComOJeitoEmVideo() {
        String id = rita();

        String pinned = api.post("/api/queue/pin/" + id, "").body();
        HttpResponse<String> sent = api.post("/api/queue/items/" + JsonPath.read(pinned, "$.id") + "/open", "");

        assertThat((String) JsonPath.read(pinned, "$.deadSite")).isEqualTo("sartoria-rita.it");
        assertThat((String) JsonPath.read(pinned, "$.firstContactMode")).isEqualTo("TEXTO");
        assertThat((List<String>) JsonPath.read(pinned, "$.blockers")).isEmpty(); // não espera o vídeo
        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
        assertThat(WhatsAppLinksTest.textParam(JsonPath.read(sent.body(), "$.waUrl"))).isEqualTo("""
                Buongiorno! Mi chiamo João e realizzo siti web per attività locali.

                Ho visto Sartoria Rita su Google Maps e ho notato che il link del sito porta a sartoria-rita.it, che non si apre più: chi clicca trova un errore.

                Se il sito non vi serve più, basta togliere il link dal profilo Google. Se invece volete riaverne uno, vi ho preparato, senza impegno, un esempio.

                Volete vederlo? Se non vi interessa, basta dirmelo e non vi scriverò più.""");
        assertThat((Object) JsonPath.read(sent.body(), "$.pngUrl")).isNull();
        assertThat((Object) JsonPath.read(sent.body(), "$.videoUrl")).isNull();
        assertThat((Object) JsonPath.read(sent.body(), "$.followUp")).isNull();
        assertThat(jdbc.queryForMap("select first_contact_mode from contact_attempt where client_id = ?::uuid", id))
                .containsEntry("first_contact_mode", "TEXTO");
        // O vídeo é feito mesmo assim: se disserem que querem ver, já está pronto.
        assertThat(jdbc.queryForObject("select count(*) from showcase where client_id = ?::uuid and video_status is not null",
                Integer.class, id)).isEqualTo(1);
    }

    @Test
    void comUmSiteNovoNoCadastroVoltaAMensagemNormal() {
        String id = client("Sartoria Rita", "IT", "Torino", "347 123 4567", "https://rita.it", LINK);

        String preview = preview(id);

        assertThat((Object) JsonPath.read(preview, "$.deadSite")).isNull();
        assertThat((String) JsonPath.read(preview, "$.firstContactMode")).isEqualTo("VIDEO");
        assertThat((String) JsonPath.read(preview, "$.message")).doesNotContain("sartoria-rita.it");
    }

    @Test
    void cadaIdiomaDizOEnderecoEUsaASuaMensagem() {
        List<String> bodies = jdbc.queryForList(
                "select body from message_template where purpose = 'SITE_FORA_DO_AR' and is_default", String.class);

        assertThat(bodies).hasSize(8).allSatisfy(body -> assertThat(body)
                .contains("{{meuNome}}", "{{estabelecimento}}", "{{siteAntigo}}", "Google").hasSizeLessThan(700));
        assertThat((String) JsonPath.read(preview(client("Sastrería Sol", "CO", "Bogotá", "300 123 4567", null,
                "http://sastreriasol.com")), "$.message")).startsWith("¡Hola! ¿Qué tal? Soy João")
                .contains("lleva a sastreriasol.com, que ya no abre");
        assertThat((String) JsonPath.read(preview(client("Alfaiataria Sol", "PT", "Porto", "912 345 678", null,
                "alfaiataria.pt")), "$.message")).startsWith("Olá, bom dia! O meu nome é João")
                .contains("leva a alfaiataria.pt, que já não abre");
    }

    // ── No dia do envio ───────────────────────────────────────────────────────

    @Test
    void seOSiteVoltouNoDiaDoEnvioNaoDeixaMandar() {
        String id = rita();
        String itemId = JsonPath.read(api.post("/api/queue/pin/" + id, "").body(), "$.id");

        dns.answers.clear();
        HttpResponse<String> refused = api.post("/api/queue/items/" + itemId + "/open", "");

        assertThat(refused.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(refused.body(), "$.detail")).contains("sartoria-rita.it").contains("voltou a existir");
        assertThat((List<String>) JsonPath.read(today(), "$.items[0].blockers"))
                .singleElement().asString().contains("voltou a existir");
        assertThat(jdbc.queryForObject("select count(*) from contact_attempt", Integer.class)).isZero();

        // Sem resposta do DNS não segura: na importação o domínio já não existia.
        dns.answers.put("sartoria-rita.it", Answer.UNKNOWN);
        assertThat(api.post("/api/queue/items/" + itemId + "/open", "").statusCode()).isEqualTo(200);
    }

    @Test
    void comAFilaAndandoQuemTemOSiteDeVoltaSaiSozinhoENaoVoltaNoDiaSeguinte() {
        String id = rita();
        api.post("/api/queue/today/start", "");
        dns.answers.clear();

        String today = today();
        clock.set(Instant.parse("2026-12-03T13:00:00Z"));
        String tomorrow = today();

        assertThat((String) JsonPath.read(today, "$.items[0].status")).isEqualTo("PULADO");
        assertThat((String) JsonPath.read(today, "$.items[0].skipReason")).contains("voltou a existir");
        assertThat((List<?>) JsonPath.read(tomorrow, "$.items")).isEmpty();
        assertThat(api.post("/api/queue/pin/" + id, "").statusCode()).isEqualTo(409);

        // Apaguei o endereço antigo no cadastro: vale a mensagem normal.
        assertThat(api.put("/api/clients/" + id, body("Sartoria Rita", "IT", "Torino", "347 123 4567", null, null))
                .statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(preview(id), "$.firstContactMode")).isEqualTo("VIDEO");
        assertThat(api.post("/api/queue/pin/" + id, "").statusCode()).isEqualTo(200);
    }

    @Test
    void aFilaOlhaOTemplateDeQuemTemOSiteForaDoAr() {
        rita();
        client("Sartoria Normale", "IT", "Torino", "347 765 4321", null, null);
        jdbc.update("update message_template set is_default = false where locale = 'it' and purpose = 'AMOSTRA_VIDEO'");
        try {
            assertThat((List<String>) JsonPath.read(today(), "$.items[*].businessName")).containsExactly("Sartoria Rita");
        } finally {
            jdbc.update("update message_template set is_default = true where locale = 'it' and purpose = 'AMOSTRA_VIDEO'");
        }
    }

    @Test
    void naConversaOTemplateSoServeParaQuemTemOSiteForaDoAr() {
        String id = client("Sartoria Normale", "IT", "Torino", "347 765 4321", null, null);
        String template = jdbc.queryForObject("select id::text from message_template where locale = 'it' "
                + "and purpose = 'SITE_FORA_DO_AR'", String.class);

        List<String> blockers = JsonPath.read(api.get("/api/clients/" + id + "/contact-preview?kind=TEXTO&templateId="
                + template).body(), "$.blockers");

        assertThat(blockers).anySatisfy(b -> assertThat(b).contains("não tem site fora do ar no cadastro"));
    }
}
