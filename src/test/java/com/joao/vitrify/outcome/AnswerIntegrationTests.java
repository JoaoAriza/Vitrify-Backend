package com.joao.vitrify.outcome;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.showcase.ShowcaseService;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Tela "Respostas" (22/12/2026): registrar com um clique, com a data certa, e desfazer. */
class AnswerIntegrationTests extends LoggedInIntegrationTest {

    /** Quarta-feira, 10:00 em São Paulo. */
    static final Instant WED_10H = Instant.parse("2026-12-02T13:00:00Z");

    @Autowired
    private ShowcaseService showcases;

    @Autowired
    private NoResponseJob noResponseJob;

    @BeforeEach
    void reset() {
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        jdbc.update("update app_settings set sender_name = 'João', sender_company = null, min_send_interval_s = 0");
        clock.set(WED_10H);
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private String client(String name, String phone) {
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"%s","category":"Padaria","countryCode":"BR","city":"Maringá","phone":"%s",
                 "theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}""".formatted(name, phone));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        showcases.createVersion(UUID.fromString(id));
        return id;
    }

    private String contacted(String name, String phone) {
        String id = client(name, phone);
        String itemId = JsonPath.read(api.post("/api/queue/pin/" + id, "").body(), "$.id");
        HttpResponse<String> opened = api.post("/api/queue/items/" + itemId + "/open", "");
        assertThat(opened.statusCode()).as(opened.body()).isEqualTo(200);
        return id;
    }

    /** Registra e devolve o id do registro (o que "desfazer" recebe). */
    private String outcome(String clientId, String json) {
        HttpResponse<String> response = api.put("/api/clients/" + clientId + "/outcome", json);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonPath.read(response.body(), "$.id");
    }

    private String responded(String clientId, String json) {
        HttpResponse<String> response = api.post("/api/clients/" + clientId + "/responded", json);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return JsonPath.read(response.body(), "$.id");
    }

    private HttpResponse<String> undo(String id) {
        return api.post("/api/answers/" + id + "/undo", "");
    }

    private String status(String clientId) {
        return JsonPath.read(api.get("/api/clients/" + clientId).body(), "$.status");
    }

    private String answers() {
        HttpResponse<String> response = api.get("/api/answers");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private boolean brakeActive() {
        return JsonPath.read(api.get("/api/queue/today").body(), "$.brakeActive");
    }

    private static String refused(String reason) {
        return "{\"result\":\"RECUSOU\",\"refusalReason\":\"" + reason + "\"}";
    }

    // ── Os motivos novos ──────────────────────────────────────────────────────

    @ParameterizedTest
    @CsvSource({"RECEBE_MUITAS_OFERTAS,recebe muitas ofertas", "FAZ_COM_IA,faz com IA"})
    void motivoNovoFicaNoHistoricoENoRelatorio(String reason, String label) {
        String id = contacted("Padaria A", "(44) 99999-0001");

        outcome(id, refused(reason));

        assertThat(status(id)).isEqualTo("RECUSOU");
        assertThat((List<String>) JsonPath.read(api.get("/api/clients/" + id + "/timeline").body(), "$.events[*].title"))
                .contains("Recusou: " + label);
        String reasons = api.get("/api/reports/refusal-reasons").body();
        assertThat((List<String>) JsonPath.read(reasons, "$[*].key")).containsExactly(reason);
        assertThat(api.get("/api/reports/export.csv?type=resultados").body()).contains(reason);
    }

    @Test
    void comPercentualLigadoOsMotivosNovosContamNoFreioComoSemInteresse() {
        jdbc.update("update app_settings set daily_send_cap = 10, brake_refusal_pct = 30");
        List<String> reasons = List.of("PRECO", "JA_TEM_SITE", "SEM_TEMPO_AGORA", "RECEBE_MUITAS_OFERTAS");
        for (int i = 0; i < reasons.size(); i++) {
            outcome(contacted("Padaria " + i, "(44) 99999-000" + i), refused(reasons.get(i)));
        }
        assertThat(brakeActive()).as("só 4 respostas").isFalse();

        String last = outcome(contacted("Padaria 5", "(44) 99999-0005"), refused("FAZ_COM_IA"));

        String queue = api.get("/api/queue/today").body();
        assertThat((Boolean) JsonPath.read(queue, "$.brakeActive")).as("2 de 5 = 40%").isTrue();
        assertThat((String) JsonPath.read(queue, "$.brakeReason"))
                .contains("2 de 5 respostas em 7 dias foram \"sem interesse\", \"recebe muitas ofertas\" ou \"faz com IA\"");
        assertThat(undo(last).statusCode()).isEqualTo(204);
        assertThat(brakeActive()).as("desfeito: o freio solta").isFalse();
    }

    // ── A data da resposta ────────────────────────────────────────────────────

    @Test
    void respondeuComADataCertaEORelogioContaDoRegistro() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        clock.advance(Duration.ofDays(9));
        noResponseJob.run();
        assertThat(status(id)).isEqualTo("SEM_RESPOSTA");

        responded(id, "{\"note\":\"Pediu o preço\",\"respondedOn\":\"2026-12-03\"}");

        assertThat(jdbc.queryForObject("select at from client_event where client_id = ?::uuid",
                java.sql.Timestamp.class, id).toInstant()).isEqualTo(Instant.parse("2026-12-03T15:00:00Z"));
        assertThat(noResponseJob.run()).as("registrado agora: não volta para \"sem resposta\" na mesma hora").isZero();
        assertThat(status(id)).isEqualTo("RESPONDEU");
        assertThat((String) JsonPath.read(api.get("/api/clients/" + id + "/timeline").body(), "$.noResponseAt"))
                .isEqualTo("2026-12-18T13:00:00Z");
        clock.advance(Duration.ofDays(7).plusMinutes(1));
        assertThat(noResponseJob.run()).isEqualTo(1);
    }

    @Test
    void aRespostaNaoPodeSerAntesDoPrimeiroContatoNemNoFuturo() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        clock.advance(Duration.ofDays(3));

        HttpResponse<String> before = api.put("/api/clients/" + id + "/outcome",
                "{\"result\":\"RECUSOU\",\"refusalReason\":\"FAZ_COM_IA\",\"decidedOn\":\"2026-12-01\"}");
        HttpResponse<String> respondedBefore =
                api.post("/api/clients/" + id + "/responded", "{\"respondedOn\":\"2026-12-01\"}");
        HttpResponse<String> future = api.post("/api/clients/" + id + "/responded", "{\"respondedOn\":\"2026-12-06\"}");

        assertThat(before.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(before.body(), "$.errors.decidedOn")).contains("primeiro contato foi em 02/12");
        assertThat((String) JsonPath.read(respondedBefore.body(), "$.errors.respondedOn")).contains("02/12");
        assertThat((String) JsonPath.read(future.body(), "$.errors.respondedOn")).contains("futuro");
        assertThat(status(id)).as("nada foi gravado").isEqualTo("ENVIADO");
    }

    @Test
    void noMesmoDiaAOrdemEADoRegistro() {
        // Enviado às 16h; dois registros com a data daquele dia: depois do envio, e o último vale.
        clock.set(Instant.parse("2026-12-02T19:00:00Z"));
        String id = contacted("Padaria A", "(44) 99999-0001");
        clock.advance(Duration.ofDays(2));

        responded(id, "{\"respondedOn\":\"2026-12-02\"}");
        outcome(id, "{\"result\":\"RECUSOU\",\"refusalReason\":\"PRECO\",\"decidedOn\":\"2026-12-02\"}");
        outcome(id, "{\"result\":\"RECUSOU\",\"refusalReason\":\"FAZ_COM_IA\",\"decidedOn\":\"2026-12-02\"}");

        List<String> titles = JsonPath.read(api.get("/api/clients/" + id + "/timeline").body(), "$.events[*].title");
        assertThat(titles).containsSubsequence("Recusou: faz com IA", "Recusou: preço", "Cliente respondeu",
                "Primeiro contato enviado (amostra)");
        assertThat((List<String>) JsonPath.read(api.get("/api/reports/refusal-reasons").body(), "$[*].key"))
                .as("a correção é que conta").containsExactly("FAZ_COM_IA");
    }

    // ── A lista ───────────────────────────────────────────────────────────────

    @Test
    void listaQuemAindaPodeResponderComOMaisRecentePrimeiro() {
        String quiet = contacted("Padaria Quieta", "(44) 99999-0001");
        clock.advance(Duration.ofDays(8));
        noResponseJob.run();
        String refused = contacted("Padaria Recusou", "(44) 99999-0002");
        outcome(refused, refused("RECEBE_MUITAS_OFERTAS"));
        clock.advance(Duration.ofMinutes(5));
        contacted("Padaria Nova", "(44) 99999-0003");
        client("Padaria Sem Contato", "(44) 99999-0004");

        String body = answers();

        assertThat((List<String>) JsonPath.read(body, "$.waiting[*].businessName"))
                .containsExactly("Padaria Nova", "Padaria Quieta");
        assertThat((List<String>) JsonPath.read(body, "$.waiting[*].status")).containsExactly("ENVIADO", "SEM_RESPOSTA");
        assertThat((String) JsonPath.read(body, "$.waiting[1].clientId")).isEqualTo(quiet);
        assertThat((String) JsonPath.read(body, "$.waiting[1].sentAt")).isEqualTo("2026-12-02T13:00:00Z");
        assertThat((String) JsonPath.read(body, "$.waiting[0].phoneInternational")).isEqualTo("+55 44 99999-0003");
        List<Map<String, Object>> recent = JsonPath.read(body, "$.recent");
        assertThat(recent).as("o \"sem resposta\" automático não entra").hasSize(1);
        assertThat(recent.getFirst()).containsEntry("businessName", "Padaria Recusou").containsEntry("answer", "RECUSOU")
                .containsEntry("refusalReason", "RECEBE_MUITAS_OFERTAS").containsEntry("undoable", true);

        clock.advance(Duration.ofDays(85));
        assertThat((List<String>) JsonPath.read(answers(), "$.waiting[*].businessName"))
                .as("sem resposta há mais de 90 dias sai da lista").doesNotContain("Padaria Quieta");
    }

    // ── Desfazer ──────────────────────────────────────────────────────────────

    @Test
    void desfazerUmaRecusaVoltaASituacaoEOsRelatorios() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        String wrong = outcome(id, refused("FAZ_COM_IA"));

        assertThat(undo(wrong).statusCode()).isEqualTo(204);

        assertThat(status(id)).isEqualTo("ENVIADO");
        assertThat((List<?>) JsonPath.read(api.get("/api/reports/refusal-reasons").body(), "$")).isEmpty();
        String summary = api.get("/api/reports/summary").body();
        assertThat((Integer) JsonPath.read(summary, "$.responded")).isZero();
        assertThat((List<?>) JsonPath.read(answers(), "$.recent")).isEmpty();
        assertThat((List<String>) JsonPath.read(answers(), "$.waiting[*].clientId")).containsExactly(id);
        assertThat(undo(wrong).statusCode()).as("de novo").isEqualTo(404);
    }

    @Test
    void desfazerRespondeuEAmostraAceita() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        String answer = responded(id, "");
        clock.advance(Duration.ofMinutes(1));
        String accepted = outcome(id, "{\"result\":\"AMOSTRA_ACEITA\"}");

        List<Map<String, Object>> recent = JsonPath.read(answers(), "$.recent");
        assertThat(recent).extracting(r -> r.get("answer")).containsExactly("AMOSTRA_ACEITA", "RESPONDEU");
        assertThat(recent).extracting(r -> r.get("undoable")).as("só o último").containsExactly(true, false);
        assertThat(undo(answer).statusCode()).isEqualTo(409);
        assertThat(undo(accepted).statusCode()).isEqualTo(204);
        assertThat(status(id)).isEqualTo("RESPONDEU");
        assertThat(undo(answer).statusCode()).as("agora ele é o último").isEqualTo(204);
        assertThat(status(id)).isEqualTo("ENVIADO");
    }

    @Test
    void desfazerWhatsAppNaoDisponivelMarcaOTelefoneDeNovo() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        String wrong = outcome(id, "{\"result\":\"SEM_WHATSAPP\"}");
        assertThat((Boolean) JsonPath.read(api.get("/api/clients/" + id).body(), "$.whatsappEnabled")).isFalse();

        undo(wrong);

        String client = api.get("/api/clients/" + id).body();
        assertThat((Boolean) JsonPath.read(client, "$.whatsappEnabled")).isTrue();
        assertThat((String) JsonPath.read(client, "$.status")).isEqualTo("ENVIADO");
    }

    @Test
    void desfazerBloqueouSoTiraDaListaQuemEntrouPorEle() {
        String blocked = "{\"result\":\"RECUSOU\",\"refusalReason\":\"BLOQUEOU_OU_DENUNCIOU\",\"addToDoNotContact\":true}";
        String newly = contacted("Padaria A", "(44) 99999-0001");
        String already = contacted("Padaria B", "(44) 99999-0002");
        jdbc.update("insert into do_not_contact (phone_e164, reason) values ('+5544999990002', 'Pediu para parar')");
        String first = outcome(newly, blocked);
        String second = outcome(already, blocked);
        assertThat(jdbc.queryForObject("select count(*) from do_not_contact", Long.class)).isEqualTo(2);

        undo(first);
        undo(second);

        assertThat(jdbc.queryForList("select reason from do_not_contact", String.class))
                .containsExactly("Pediu para parar");
    }

    @Test
    void naoDesfazDepoisDoPrazoNemOAutomaticoNemComVideoJaEnviado() {
        String late = contacted("Padaria A", "(44) 99999-0001");
        String lateAnswer = outcome(late, refused("PRECO"));
        String quiet = contacted("Padaria Quieta", "(44) 99999-0002");
        clock.advance(Duration.ofHours(24));

        assertThat(undo(lateAnswer).statusCode()).isEqualTo(409);
        assertThat(undo(lateAnswer).body()).contains("24 horas");
        assertThat((List<?>) JsonPath.read(answers(), "$.recent")).isEmpty();

        clock.advance(Duration.ofDays(7));
        noResponseJob.run();
        String automatic = jdbc.queryForObject("select id::text from outcome where client_id = ?::uuid", String.class, quiet);
        assertThat(undo(automatic).statusCode()).isEqualTo(409);
        assertThat(status(quiet)).isEqualTo("SEM_RESPOSTA");

        String accepted = outcome(quiet, "{\"result\":\"AMOSTRA_ACEITA\"}");
        jdbc.update("update client set status = 'VIDEO_ENVIADO' where id = ?::uuid", quiet);
        assertThat(undo(accepted).statusCode()).isEqualTo(409);
        assertThat(undo(accepted).body()).contains("mais novo");
        assertThat((Boolean) JsonPath.read(answers(), "$.recent[0].undoable")).isFalse();
    }

    @Test
    void desfazerNotaOuRegistroQueNaoExiste() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        String note = JsonPath.read(api.post("/api/clients/" + id + "/notes", "{\"note\":\"Ligar depois\"}").body(), "$.id");

        assertThat(undo(note).statusCode()).as("nota não é resposta").isEqualTo(409);
        assertThat(undo(UUID.randomUUID().toString()).statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("select count(*) from client_event", Long.class)).isEqualTo(1);
    }
}
