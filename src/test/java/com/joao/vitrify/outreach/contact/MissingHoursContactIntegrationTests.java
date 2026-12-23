package com.joao.vitrify.outreach.contact;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.shared.web.SiteDns.Answer;
import com.joao.vitrify.showcase.ShowcaseService;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** O primeiro contato de quem tem a ficha do Google sem horário. */
class MissingHoursContactIntegrationTests extends LoggedInIntegrationTest {

    /** Quarta-feira, 10:00 em São Paulo e 14:00 em Roma: as duas janelas abertas. */
    private static final Instant WED_10H = Instant.parse("2026-12-02T13:00:00Z");
    /** O começo da mensagem, para saber que é a deste idioma. */
    private static final Map<String, String> NOTICE = Map.of(
            "pt-BR", "a ficha não mostra o horário de funcionamento",
            "pt-PT", "quem vos procura não sabe quando pode ir ou ligar",
            "es", "la ficha no muestra el horario de atención",
            "en", "the listing doesn't show any opening hours",
            "fr", "la fiche n'affiche pas d'horaires",
            "de", "dort keine Öffnungszeiten stehen",
            "it", "la scheda non mostra gli orari di apertura",
            "pl", "nie ma godzin otwarcia");

    @Autowired
    private ShowcaseService showcases;

    @BeforeEach
    void reset() {
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        jdbc.update("update app_settings set sender_name = 'João', sender_company = null, first_contact_mode = 'VIDEO'");
        clock.set(WED_10H);
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private static String body(String name, String phone, String extra) {
        return """
                {"businessName":"%s","category":"Alfaiate","countryCode":"IT","city":"Torino","phone":"%s",
                 %s,"theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}""".formatted(name, phone, extra);
    }

    private String client(String name, String phone, String extra) {
        HttpResponse<String> created = api.post("/api/clients", body(name, phone, extra));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        showcases.createVersion(UUID.fromString(id));
        return id;
    }

    private String rita() {
        return client("Sartoria Rita", "347 123 4567", "\"googleHoursMissing\":true");
    }

    private String preview(String clientId) {
        return api.get("/api/clients/" + clientId + "/contact-preview").body();
    }

    // ── A mensagem ────────────────────────────────────────────────────────────

    @Test
    void avisaDoHorarioSoTextoMesmoComOJeitoEmVideo() {
        String id = rita();

        String pinned = api.post("/api/queue/pin/" + id, "").body();
        HttpResponse<String> sent = api.post("/api/queue/items/" + JsonPath.read(pinned, "$.id") + "/open", "");

        assertThat((Boolean) JsonPath.read(pinned, "$.googleHoursMissing")).isTrue();
        assertThat((Object) JsonPath.read(pinned, "$.deadSite")).isNull();
        assertThat((String) JsonPath.read(pinned, "$.firstContactMode")).isEqualTo("TEXTO");
        assertThat((List<String>) JsonPath.read(pinned, "$.blockers")).isEmpty(); // não espera o vídeo
        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
        assertThat(WhatsAppLinksTest.textParam(JsonPath.read(sent.body(), "$.waUrl"))).isEqualTo("""
                Buongiorno! Mi chiamo João e realizzo siti web per attività locali.

                Ho visto Sartoria Rita su Google Maps e ho notato che la scheda non mostra gli orari di apertura: chi vi cerca non sa quando può venire o chiamare.

                Potete aggiungerli gratis dal profilo Google. Se volete avere anche un sito, vi ho preparato, senza impegno, un esempio.

                Volete vederlo? Se non vi interessa, basta dirmelo e non vi scriverò più.""");
        assertThat((Object) JsonPath.read(sent.body(), "$.pngUrl")).isNull();
        assertThat((Object) JsonPath.read(sent.body(), "$.videoUrl")).isNull();
        assertThat((Object) JsonPath.read(sent.body(), "$.followUp")).isNull();
        // O vídeo é feito mesmo assim: se disserem que querem ver, já está pronto.
        assertThat(jdbc.queryForObject("select count(*) from showcase where client_id = ?::uuid and video_status is not null",
                Integer.class, id)).isEqualTo(1);
    }

    @Test
    void cadaIdiomaTemASuaMensagem() {
        String id = rita();

        NOTICE.forEach((locale, notice) -> {
            jdbc.update("update client set locale = ? where id = ?::uuid", locale, id);
            String preview = preview(id);
            assertThat((String) JsonPath.read(preview, "$.message")).as(locale)
                    .contains(notice, "João", "Sartoria Rita", "Google").doesNotContain("{{").hasSizeLessThan(700);
            assertThat((Boolean) JsonPath.read(preview, "$.googleHoursMissing")).isTrue();
        });
        assertThat(jdbc.queryForObject("select count(*) from message_template where purpose = 'SEM_HORARIO' and is_default",
                Integer.class)).isEqualTo(NOTICE.size());
    }

    // ── Quando vale outra mensagem ────────────────────────────────────────────

    @Test
    void oSiteForaDoArVemAntes() {
        dns.answers.put("sartoria-rita.it", Answer.GONE);
        String id = client("Sartoria Rita", "347 123 4567",
                "\"googleHoursMissing\":true,\"deadWebsite\":\"http://sartoria-rita.it\"");

        String preview = preview(id);

        assertThat((String) JsonPath.read(preview, "$.deadSite")).isEqualTo("sartoria-rita.it");
        assertThat((Boolean) JsonPath.read(preview, "$.googleHoursMissing")).isFalse();
        assertThat((String) JsonPath.read(preview, "$.message")).contains("sartoria-rita.it").doesNotContain("orari");
    }

    @Test
    void comSiteNoCadastroOuDesmarcandoSaiAMensagemNormal() {
        String withSite = client("Sartoria Sito", "347 765 4321",
                "\"googleHoursMissing\":true,\"website\":\"https://sito.it\"");
        String id = rita();

        assertThat((String) JsonPath.read(preview(withSite), "$.firstContactMode")).isEqualTo("VIDEO");
        assertThat((Boolean) JsonPath.read(preview(withSite), "$.googleHoursMissing")).isFalse();

        // Já colocaram o horário lá: desmarco no cadastro (tela antiga, que não manda o campo, dá no mesmo).
        assertThat(api.put("/api/clients/" + id, body("Sartoria Rita", "347 123 4567", "\"notes\":null")).statusCode())
                .isEqualTo(200);
        assertThat((String) JsonPath.read(preview(id), "$.firstContactMode")).isEqualTo("VIDEO");
        assertThat((String) JsonPath.read(preview(id), "$.message")).doesNotContain("orari");
    }

    /** O horário do cadastro vai para a vitrine e abre a janela de envio; o que falta é o da ficha. */
    @Test
    void preencherOHorarioDoCadastroNaoMudaAMensagem() {
        String id = client("Sartoria Rita", "347 123 4567", "\"googleHoursMissing\":true,"
                + "\"openingHours\":{\"WED\":[{\"open\":\"09:00\",\"close\":\"18:00\"}]}");

        assertThat((String) JsonPath.read(preview(id), "$.message")).contains("orari di apertura");
    }

    // ── A fila ────────────────────────────────────────────────────────────────

    @Test
    void aFilaOlhaOTemplateDeQuemEstaSemHorario() {
        rita();
        client("Sartoria Normale", "347 765 4321", "\"googleHoursMissing\":false");
        client("Sartoria Sito", "347 222 3333", "\"googleHoursMissing\":true,\"website\":\"https://sito.it\"");
        jdbc.update("update message_template set is_default = false where locale = 'it' and purpose = 'AMOSTRA_VIDEO'");
        try {
            assertThat((List<String>) JsonPath.read(api.get("/api/queue/today").body(), "$.items[*].businessName"))
                    .containsExactly("Sartoria Rita");
        } finally {
            jdbc.update("update message_template set is_default = true where locale = 'it' and purpose = 'AMOSTRA_VIDEO'");
        }
    }

    @Test
    void semOTemplateDizQualFalta() {
        String id = rita();
        jdbc.update("update message_template set is_default = false where locale = 'it' and purpose = 'SEM_HORARIO'");
        try {
            assertThat((List<String>) JsonPath.read(preview(id), "$.blockers"))
                    .anySatisfy(b -> assertThat(b).contains("primeiro contato de ficha sem horário padrão em it"));
        } finally {
            jdbc.update("update message_template set is_default = true where locale = 'it' and purpose = 'SEM_HORARIO'");
        }
    }
}
