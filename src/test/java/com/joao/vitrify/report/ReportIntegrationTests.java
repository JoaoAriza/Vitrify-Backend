package com.joao.vitrify.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Fase 7 (HANDOFF §10): "Todos os gráficos da 4.7 com filtros funcionando". Cenário montado
 * direto no banco, com os números esperados calculados à mão (horários de São Paulo, UTC−3):
 *
 * <pre>
 * A  BR Maringá  Padaria   busca S1  moderno  1º contato seg 02/11 10:00  respondeu 15:00, aceitou 03/11, fechou 10/11 (R$ 1.500)
 * B  BR Maringá  Padaria   busca S1  clássico 1º contato ter 03/11 14:00  recusou (sem interesse) 04/11 10:00
 * C  BR Londrina Barbearia           moderno  1º contato ter 10/11 10:00  nada
 * D  MX CDMX     Padaria   busca S2  minimal  1º contato qui 12/11 16:00  respondeu 13/11 16:00, recusou (preço) 14/11
 * E  BR Maringá  Padaria   (cadastro em 05/11, sem contato)
 * F  BR Maringá  Padaria   (contato desfeito: fora da coorte)
 * G  BR Maringá  Padaria   1º contato em 15/10 (fora de novembro)
 * </pre>
 */
class ReportIntegrationTests extends LoggedInIntegrationTest {

    static final String NOVEMBER = "from=2026-11-01&to=2026-11-30";

    private UUID s1;
    private String a;

    @BeforeEach
    void seed() {
        jdbc.update("delete from client");
        s1 = search("BR", "Maringá", "padaria", 40, "2026-11-01T12:00:00Z");
        UUID s2 = search("MX", "Ciudad de México", "panadería", 20, "2026-11-11T12:00:00Z");
        search("BR", "Maringá", "padaria", 10, "2026-10-10T12:00:00Z");

        a = client("Padaria A", "BR", "Maringá", "Padaria", s1, "2026-11-01T13:00:00Z");
        String b = client("Padaria B", "BR", "Maringá", "Padaria", s1, "2026-11-01T13:00:00Z");
        String c = client("Barbearia C", "BR", "Londrina", "Barbearia", null, "2026-11-01T13:00:00Z");
        String d = client("Panadería D", "MX", "Ciudad de México", "Padaria", s2, "2026-11-11T13:00:00Z");
        client("Padaria E", "BR", "Maringá", "Padaria", null, "2026-11-05T13:00:00Z");
        String f = client("Padaria F", "BR", "Maringá", "Padaria", null, "2026-11-01T13:00:00Z");
        String g = client("Padaria G", "BR", "Maringá", "Padaria", null, "2026-10-01T13:00:00Z");

        contact(a, showcase(a, "moderno", "2026-11-01T14:00:00Z"), "2026-11-02T13:00:00Z", false);
        event(a, "2026-11-02T18:00:00Z");
        outcome(a, "AMOSTRA_ACEITA", null, null, "2026-11-03T13:00:00Z");
        outcome(a, "FECHADO", null, 1500, "2026-11-10T13:00:00Z");

        contact(b, showcase(b, "classico", "2026-11-01T14:00:00Z"), "2026-11-03T17:00:00Z", false);
        outcome(b, "RECUSOU", "SEM_INTERESSE", null, "2026-11-04T13:00:00Z");

        contact(c, showcase(c, "moderno", "2026-11-01T14:00:00Z"), "2026-11-10T13:00:00Z", false);

        contact(d, showcase(d, "minimal", "2026-11-11T14:00:00Z"), "2026-11-12T19:00:00Z", false);
        event(d, "2026-11-13T19:00:00Z");
        outcome(d, "RECUSOU", "PRECO", null, "2026-11-14T13:00:00Z");

        contact(f, showcase(f, "moderno", "2026-11-01T14:00:00Z"), "2026-11-02T13:00:00Z", true);
        contact(g, showcase(g, "moderno", "2026-10-01T14:00:00Z"), "2026-10-15T13:00:00Z", false);
    }

    // ── Dados ─────────────────────────────────────────────────────────────────

    private UUID search(String country, String city, String label, int results, String at) {
        return jdbc.queryForObject("""
                insert into search (country_code, city, category_label, text_query, status, results_count, created_at)
                values (?, ?, ?, ?, 'DONE', ?, ?) returning id""", UUID.class,
                country, city, label, label + ", " + city, results, ts(at));
    }

    private String client(String name, String country, String city, String category, UUID searchId, String at) {
        return jdbc.queryForObject("""
                insert into client (source, business_name, category, country_code, city, phone_e164, locale, theme,
                                    status, search_id, created_at, updated_at)
                values ('MANUAL', ?, ?, ?, ?, '+5544999990000', 'pt-BR',
                        '{"primary":"#0f766e","mode":"light","fontPair":"moderna"}', 'ENVIADO', ?, ?, ?)
                returning id::text""", String.class, name, category, country, city, searchId, ts(at), ts(at));
    }

    private String showcase(String clientId, String template, String at) {
        return jdbc.queryForObject("""
                insert into showcase (client_id, template_code, version, slug, data_snapshot, html, created_at)
                values (?::uuid, ?, 1, ?, '{}', '<html></html>', ?) returning id::text""", String.class,
                clientId, template, "slug-" + UUID.randomUUID(), ts(at));
    }

    private void contact(String clientId, String showcaseId, String at, boolean undone) {
        jdbc.update("""
                insert into contact_attempt (client_id, showcase_id, kind, first_contact_mode, phone_e164, locale,
                                             message_rendered, sent_at, undone)
                values (?::uuid, ?::uuid, 'AMOSTRA', 'IMAGEM', '+5544999990000', 'pt-BR', 'Olá', ?, ?)""",
                clientId, showcaseId, ts(at), undone);
    }

    private void event(String clientId, String at) {
        jdbc.update("insert into client_event (client_id, kind, at) values (?::uuid, 'RESPONDEU', ?)", clientId, ts(at));
    }

    private void outcome(String clientId, String result, String reason, Integer value, String at) {
        jdbc.update("""
                insert into outcome (client_id, result, refusal_reason, deal_value, currency, decided_at)
                values (?::uuid, ?, ?, ?, ?, ?)""", clientId, result, reason, value,
                value == null ? null : "BRL", ts(at));
    }

    private void closed(String clientId, Integer tier, Integer value, Integer monthly, String at) {
        jdbc.update("""
                insert into outcome (client_id, result, tier, deal_value, monthly_value, currency, decided_at)
                values (?::uuid, 'FECHADO', ?, ?, ?, 'BRL', ?)""", clientId, tier, value, monthly, ts(at));
    }

    private static Timestamp ts(String instant) {
        return Timestamp.from(Instant.parse(instant));
    }

    private String get(String path) {
        HttpResponse<String> response = api.get(path);
        assertThat(response.statusCode()).as(path + " → " + response.body()).isEqualTo(200);
        return response.body();
    }

    // ── KPIs e funil ──────────────────────────────────────────────────────────

    @Test
    void kpisDaCoorteDeNovembro() {
        String summary = get("/api/reports/summary?" + NOVEMBER);

        assertThat((Integer) JsonPath.read(summary, "$.searches")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(summary, "$.leadsFound")).isEqualTo(60);
        assertThat((Integer) JsonPath.read(summary, "$.registered")).isEqualTo(6);
        assertThat((Integer) JsonPath.read(summary, "$.showcasesGenerated")).isEqualTo(5);
        assertThat((Integer) JsonPath.read(summary, "$.sent")).as("F desfeito e G de outubro ficam fora").isEqualTo(4);
        assertThat((Integer) JsonPath.read(summary, "$.responded")).isEqualTo(3);
        assertThat((Double) JsonPath.read(summary, "$.responseRate")).isEqualTo(75.0);
        assertThat((Integer) JsonPath.read(summary, "$.accepted")).isEqualTo(1);
        assertThat((Double) JsonPath.read(summary, "$.acceptRate")).isEqualTo(25.0);
        assertThat((Integer) JsonPath.read(summary, "$.closed")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(summary, "$.refused")).isEqualTo(2);
        assertThat((List<Map<String, Object>>) JsonPath.read(summary, "$.dealValue"))
                .containsExactly(Map.of("currency", "BRL", "total", 1500.0));
        // (5 h + 20 h + 24 h) / 3 = 16,3 h; A fechou 8 dias depois do contato.
        assertThat((Double) JsonPath.read(summary, "$.avgHoursToResponse")).isEqualTo(16.3);
        assertThat((Double) JsonPath.read(summary, "$.avgDaysToClose")).isEqualTo(8.0);
    }

    @Test
    void semWhatsAppNaoEntraNasTaxas() {
        // C (Londrina) não respondeu; registrar que o número não tem WhatsApp tira ele da conta.
        String c = jdbc.queryForObject("select id::text from client where business_name = 'Barbearia C'", String.class);
        outcome(c, "SEM_WHATSAPP", null, null, "2026-11-11T13:00:00Z");
        // B tinha registrado como recusa e corrigiu depois: vale o último resultado.
        String b = jdbc.queryForObject("select id::text from client where business_name = 'Padaria B'", String.class);
        outcome(b, "SEM_WHATSAPP", null, null, "2026-11-05T13:00:00Z");

        String summary = get("/api/reports/summary?" + NOVEMBER);

        assertThat((Integer) JsonPath.read(summary, "$.sent")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(summary, "$.responded")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(summary, "$.refused")).isEqualTo(1);
    }

    @Test
    void mesmoNivelCorrigeOutroNivelSomaEAMensalidadeEhADeAgora() {
        // A fechou sem nível por R$ 1.500 (conta como nível 1). Agora: corrige o nível 1 e sobe para o 3.
        closed(a, 1, 497, 69, "2026-11-11T13:00:00Z");
        closed(a, 3, 1590, 152, "2026-11-20T13:00:00Z");
        closed(a, 3, 1600, null, "2026-11-21T13:00:00Z");

        String summary = get("/api/reports/summary?" + NOVEMBER);

        assertThat((Integer) JsonPath.read(summary, "$.closed")).as("continua um cliente").isEqualTo(1);
        assertThat((List<Map<String, Object>>) JsonPath.read(summary, "$.dealValue"))
                .containsExactly(Map.of("currency", "BRL", "total", 2097.0));
        assertThat((List<Map<String, Object>>) JsonPath.read(summary, "$.monthlyValue"))
                .containsExactly(Map.of("currency", "BRL", "total", 152.0));

        closed(a, 3, 1600, 0, "2026-11-22T13:00:00Z");
        assertThat((List<?>) JsonPath.read(get("/api/reports/summary?" + NOVEMBER), "$.monthlyValue"))
                .as("zero = deixou de ter mensalidade").isEmpty();
        assertThat((List<?>) JsonPath.read(get("/api/reports/summary?" + NOVEMBER + "&country=MX"), "$.dealValue"))
                .as("fora do filtro não soma").isEmpty();
    }

    @Test
    void funilDoEncontradoAoFechado() {
        List<Integer> counts = JsonPath.read(get("/api/reports/funnel?" + NOVEMBER), "$[*].count");

        assertThat(counts).containsExactly(60, 6, 5, 4, 3, 1, 1);
    }

    @Test
    void filtrosMudamOsNumeros() {
        assertThat((Integer) JsonPath.read(get("/api/reports/summary?" + NOVEMBER + "&country=MX"), "$.sent")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(get("/api/reports/summary?" + NOVEMBER + "&city=MARINGÁ"), "$.sent")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(get("/api/reports/summary?" + NOVEMBER + "&category=padaria"), "$.sent")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(get("/api/reports/summary?" + NOVEMBER + "&template=moderno"), "$.sent")).isEqualTo(2);
        String bySearch = get("/api/reports/summary?" + NOVEMBER + "&searchId=" + s1);
        assertThat((Integer) JsonPath.read(bySearch, "$.sent")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(bySearch, "$.searches")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(bySearch, "$.leadsFound")).isEqualTo(40);
        String october = get("/api/reports/summary?from=2026-10-01&to=2026-10-31");
        assertThat((Integer) JsonPath.read(october, "$.sent")).isEqualTo(1);
        assertThat((Object) JsonPath.read(october, "$.acceptRate")).isEqualTo(0.0);
        String everything = get("/api/reports/summary");
        assertThat((Integer) JsonPath.read(everything, "$.sent")).isEqualTo(5);
    }

    @Test
    void filtrosInvalidosDao400() {
        assertThat(api.get("/api/reports/summary?from=2026-11-30&to=2026-11-01").statusCode()).isEqualTo(400);
        assertThat(api.get("/api/reports/summary?template=futurista").statusCode()).isEqualTo(400);
        assertThat(api.get("/api/reports/by-dimension?dim=planeta").statusCode()).isEqualTo(400);
        assertThat(api.get("/api/reports/timeseries?granularity=ano").statusCode()).isEqualTo(400);
    }

    // ── Dimensões, recusas, série, quando abordar ─────────────────────────────

    @Test
    void aceitePorModeloPaisECidade() {
        List<Map<String, Object>> byTemplate = JsonPath.read(get("/api/reports/by-dimension?dim=template&" + NOVEMBER), "$");
        List<Map<String, Object>> byCountry = JsonPath.read(get("/api/reports/by-dimension?dim=country&" + NOVEMBER), "$");
        List<String> cities = JsonPath.read(get("/api/reports/by-dimension?dim=city&" + NOVEMBER), "$[*].key");

        assertThat(byTemplate.getFirst()).containsEntry("key", "moderno").containsEntry("sent", 2)
                .containsEntry("accepted", 1).containsEntry("acceptRate", 50.0);
        assertThat(byTemplate).extracting(m -> m.get("key")).containsExactly("moderno", "classico", "minimal");
        assertThat(byCountry).extracting(m -> m.get("key") + ":" + m.get("sent")).containsExactly("BR:3", "MX:1");
        assertThat(cities).containsExactly("Maringá", "Ciudad de México", "Londrina");
    }

    @Test
    void comparaOsTresJeitosDoPrimeiroContato() {
        jdbc.update("update contact_attempt set first_contact_mode = 'TEXTO' where client_id = ?::uuid", a);
        jdbc.update("update contact_attempt set first_contact_mode = 'VIDEO' "
                + "where client_id = (select id from client where business_name = 'Barbearia C')");

        List<Map<String, Object>> rows = JsonPath.read(get("/api/reports/by-dimension?dim=message&" + NOVEMBER), "$");

        assertThat(rows).extracting(m -> m.get("key") + ":" + m.get("sent") + ":" + m.get("responded") + ":" + m.get("closed"))
                .containsExactly("IMAGEM:2:2:0", "TEXTO:1:1:1", "VIDEO:1:0:0");
    }

    @Test
    void motivosDeRecusa() {
        List<Map<String, Object>> reasons = JsonPath.read(get("/api/reports/refusal-reasons?" + NOVEMBER), "$");

        assertThat(reasons).extracting(m -> m.get("key") + ":" + m.get("count"))
                .containsExactlyInAnyOrder("SEM_INTERESSE:1", "PRECO:1");
    }

    @Test
    void serieTemporalPorSemanaEMesSemBuracos() {
        List<Map<String, Object>> weeks = JsonPath.read(get("/api/reports/timeseries?granularity=week&" + NOVEMBER), "$");
        List<Map<String, Object>> months = JsonPath.read(get("/api/reports/timeseries?granularity=month"), "$");

        assertThat(weeks).extracting(m -> m.get("period") + " " + m.get("sent") + "/" + m.get("accepted"))
                .containsExactly("2026-11-02 2/1", "2026-11-09 2/0");
        assertThat(months).extracting(m -> m.get("period") + " " + m.get("sent") + "/" + m.get("accepted"))
                .containsExactly("2026-10-01 1/0", "2026-11-01 4/1");
    }

    @Test
    void taxaDeRespostaPorDiaDaSemanaEHora() {
        String timing = get("/api/reports/send-timing?" + NOVEMBER);

        assertThat((List<Integer>) JsonPath.read(timing, "$.byWeekday[*].sent")).containsExactly(1, 2, 0, 1, 0, 0, 0);
        assertThat((Double) JsonPath.read(timing, "$.byWeekday[1].responseRate")).isEqualTo(50.0);
        assertThat((Object) JsonPath.read(timing, "$.byWeekday[2].responseRate")).isNull();
        assertThat((Integer) JsonPath.read(timing, "$.byHour[10].sent")).isEqualTo(2);
        assertThat((Double) JsonPath.read(timing, "$.byHour[10].responseRate")).isEqualTo(50.0);
        assertThat((Integer) JsonPath.read(timing, "$.byHour[16].responded")).isEqualTo(1);
    }

    // ── Google e Fila do dia ──────────────────────────────────────────────────

    @Test
    void usoDoGooglePorMesComCustoAcimaDaCotaGratis() {
        jdbc.update("""
                insert into api_usage_log (called_at, api, sku, http_status)
                select now() - interval '40 days', 'places.searchText', 'TEXT_SEARCH_ENTERPRISE', 200
                from generate_series(1, 1100)""");
        jdbc.update("""
                insert into api_usage_log (called_at, api, sku, http_status)
                select now(), 'places.searchText', 'TEXT_SEARCH_ENTERPRISE', 200 from generate_series(1, 3)""");

        List<Map<String, Object>> months = JsonPath.read(get("/api/reports/maps-usage?months=3"), "$");

        assertThat(months).hasSize(3);
        assertThat(months.getLast()).containsEntry("requests", 3).containsEntry("estimatedCostUsd", 0.0);
        assertThat(months).anySatisfy(m -> assertThat(m).containsEntry("requests", 1100)
                .containsEntry("estimatedCostUsd", 3.5).containsEntry("freeTier", 1000));
    }

    @Test
    void filaDoDiaPorDiaComFreioELiberacaoAteOEnvio() {
        UUID q1 = jdbc.queryForObject("""
                insert into daily_queue (queue_date, cap_applied, brake_active, status, generated_at)
                values ('2026-11-02', 20, false, 'FECHADA', '2026-11-02T10:00:00Z') returning id""", UUID.class);
        UUID q2 = jdbc.queryForObject("""
                insert into daily_queue (queue_date, cap_applied, brake_active, status, generated_at)
                values ('2026-11-03', 10, true, 'FECHADA', '2026-11-03T10:00:00Z') returning id""", UUID.class);
        String showcase = jdbc.queryForObject("select id::text from showcase limit 1", String.class);
        List<String> clients = jdbc.queryForList("select id::text from client order by business_name", String.class);
        item(q1, clients.get(0), showcase, "ENVIADO", "2026-11-02T13:00:00Z", "2026-11-02T13:05:00Z");
        item(q1, clients.get(1), showcase, "ENVIADO", "2026-11-02T14:00:00Z", "2026-11-02T14:15:00Z");
        item(q1, clients.get(2), showcase, "PULADO", null, null);
        item(q1, clients.get(3), showcase, "ADIADO", null, null);
        item(q2, clients.get(4), showcase, "ENVIADO", "2026-11-03T13:00:00Z", "2026-11-03T13:10:00Z");

        String report = get("/api/reports/queue?" + NOVEMBER);

        assertThat((List<String>) JsonPath.read(report, "$.days[*].date")).containsExactly("2026-11-02", "2026-11-03");
        assertThat((Map<String, Object>) JsonPath.read(report, "$.days[0]")).containsEntry("selected", 4)
                .containsEntry("sent", 2).containsEntry("skipped", 1).containsEntry("postponed", 1).containsEntry("cap", 20);
        assertThat((Integer) JsonPath.read(report, "$.brakeDays")).isEqualTo(1);
        assertThat((Double) JsonPath.read(report, "$.avgMinutesReleaseToSend")).isEqualTo(10.0);
    }

    @Test
    void filaDoDiaSemNenhumEnvioNoPeriodoNaoQuebra() {
        // O caso real: fila gerada (e pausada) sem nenhum envio — a média vem NULL do banco.
        UUID queue = jdbc.queryForObject("""
                insert into daily_queue (queue_date, cap_applied, brake_active, status, generated_at)
                values ('2026-11-04', 20, false, 'PAUSADA', '2026-11-04T10:00:00Z') returning id""", UUID.class);
        String showcase = jdbc.queryForObject("select id::text from showcase limit 1", String.class);
        String client = jdbc.queryForObject("select id::text from client order by business_name limit 1", String.class);
        item(queue, client, showcase, "LIBERADO", "2026-11-04T13:00:00Z", null);

        HttpResponse<String> response = api.get("/api/reports/queue?" + NOVEMBER);
        HttpResponse<String> empty = api.get("/api/reports/queue?from=2026-10-01&to=2026-10-31");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(response.body(), "$.days[0].sent")).isZero();
        assertThat((Object) JsonPath.read(response.body(), "$.avgMinutesReleaseToSend")).isNull();
        assertThat(empty.statusCode()).as(empty.body()).isEqualTo(200);
        assertThat((List<Object>) JsonPath.read(empty.body(), "$.days")).isEmpty();
    }

    private void item(UUID queue, String client, String showcase, String status, String released, String sent) {
        jdbc.update("""
                insert into daily_queue_item (queue_id, client_id, showcase_id, position, selection_reason, status,
                                              released_at, sent_at)
                values (?, ?::uuid, ?::uuid, 1, 'SCORE', ?, ?, ?)""",
                queue, client, showcase, status, released == null ? null : ts(released), sent == null ? null : ts(sent));
    }

    // ── CSV ───────────────────────────────────────────────────────────────────

    @Test
    void csvDosMeusDadosProntoParaOExcelESemFormula() {
        jdbc.update("update client set business_name = '=HYPERLINK(\"http://x\";\"clique\")' where id = ?::uuid", a);

        closed(a, 3, 1590, 152, "2026-11-20T13:00:00Z");

        HttpResponse<String> clients = api.get("/api/reports/export.csv?type=clientes");
        HttpResponse<String> contacts = api.get("/api/reports/export.csv?type=envios");
        HttpResponse<String> outcomes = api.get("/api/reports/export.csv?type=resultados");

        assertThat(clients.statusCode()).isEqualTo(200);
        assertThat(clients.headers().firstValue("Content-Disposition")).get().asString()
                .contains("attachment").contains("vitrify-clientes.csv");
        assertThat(clients.headers().firstValue("Content-Type")).get().asString().startsWith("text/csv");
        assertThat(clients.body()).startsWith("﻿id;nome;categoria;pais")
                .contains(";\"'=HYPERLINK(\"\"http://x\"\";\"\"clique\"\")\";")
                .contains("Padaria B;Padaria;BR;");
        assertThat(contacts.body().lines()).hasSize(1 + 6);
        assertThat(contacts.body()).contains(";AMOSTRA;2026-11-02 10:00;pt-BR;");
        assertThat(outcomes.body()).contains(";FECHADO;;;1500,00;BRL;;2026-11-10 10:00;;;")
                .contains(";FECHADO;;;1590,00;BRL;;2026-11-20 10:00;;3;152,00");
        assertThat(api.get("/api/reports/export.csv?type=resultados_da_busca").statusCode()).isEqualTo(400);
    }
}
