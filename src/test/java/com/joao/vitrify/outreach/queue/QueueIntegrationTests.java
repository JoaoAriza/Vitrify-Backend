package com.joao.vitrify.outreach.queue;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.showcase.ShowcaseService;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Fase 4b (HANDOFF §10): "Fila gerada pelas regras da 4.9; 21º envio bloqueado com limite 20;
 * adiados voltam no dia seguinte" — e o resto da lista de testes da Fila do dia (§8).
 *
 * <p>O relógio fica parado em dias úteis de 2026 (São Paulo, UTC−3, sem horário de verão):
 * seg 30/11, ter 01/12, qua 02/12, qui 03/12.
 */
class QueueIntegrationTests extends LoggedInIntegrationTest {

    static final Instant MON_10H = Instant.parse("2026-11-30T13:00:00Z");
    static final Instant TUE_10H = Instant.parse("2026-12-01T13:00:00Z");
    static final Instant WED_10H = Instant.parse("2026-12-02T13:00:00Z");
    static final Instant THU_10H = Instant.parse("2026-12-03T13:00:00Z");

    @Autowired
    private ShowcaseService showcases;

    @BeforeEach
    void reset() {
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        jdbc.update("update app_settings set sender_name = 'João', sender_company = null");
        clock.set(WED_10H);
    }

    @AfterEach
    void restoreTemplates() {
        jdbc.update("update message_template set is_default = true where name in ('Primeiro contato', 'Envio do vídeo', "
                + "'Benefícios após a imagem', 'Benefícios após o vídeo', 'Primeiro contato só texto')");
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private String client(String name, String phone) {
        return client(name, "Padaria", "BR", "Maringá", phone, null, true);
    }

    private String client(String name, String category, String country, String city, String phone, String timeZone,
                          boolean withShowcase) {
        String zone = timeZone == null ? "" : ",\"timeZone\":\"" + timeZone + "\"";
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"%s","category":"%s","countryCode":"%s","city":"%s","phone":"%s"%s,
                 "theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}"""
                .formatted(name, category, country, city, phone, zone));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        if (withShowcase) {
            showcases.createVersion(UUID.fromString(id));
        }
        return id;
    }

    private String today() {
        HttpResponse<String> response = api.get("/api/queue/today");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private String post(String path) {
        HttpResponse<String> response = api.post(path, "");
        assertThat(response.statusCode()).as(path + " → " + response.body()).isEqualTo(200);
        return response.body();
    }

    private static List<String> names(String today) {
        return JsonPath.read(today, "$.items[*].businessName");
    }

    private static List<String> names(String today, String status) {
        return JsonPath.read(today, "$.items[?(@.status == '" + status + "')].businessName");
    }

    private static Map<String, Object> item(String today, String businessName) {
        List<Map<String, Object>> found = JsonPath.read(today, "$.items[?(@.businessName == '" + businessName + "')]");
        assertThat(found).as(businessName + " na fila").hasSize(1);
        return found.getFirst();
    }

    private static String itemId(String today, String businessName) {
        return (String) item(today, businessName).get("id");
    }

    private HttpResponse<String> open(String itemId) {
        return api.post("/api/queue/items/" + itemId + "/open", "");
    }

    private void noInterval() {
        jdbc.update("update app_settings set min_send_interval_s = 0");
    }

    private String status(String clientId) {
        return JsonPath.read(api.get("/api/clients/" + clientId).body(), "$.status");
    }

    // ── Geração ───────────────────────────────────────────────────────────────

    @Test
    void antesDas7NaoGeraENaPrimeiraAberturaDepoisGera() {
        clock.set(Instant.parse("2026-12-02T09:30:00Z")); // 06:30 em São Paulo
        client("Padaria A", "(44) 99999-0001");

        String early = today();
        clock.set(Instant.parse("2026-12-02T10:00:00Z")); // 07:00
        String generated = today();

        assertThat((Object) JsonPath.read(early, "$.status")).isNull();
        assertThat(names(early)).isEmpty();
        assertThat((String) JsonPath.read(early, "$.generatesAt")).startsWith("07:00");
        assertThat((String) JsonPath.read(generated, "$.status")).isEqualTo("GERADA");
        assertThat((String) JsonPath.read(generated, "$.date")).isEqualTo("2026-12-02");
        assertThat(names(generated)).containsExactly("Padaria A");
    }

    @Test
    void poolSoTemQuemPassaEmTodasAsRegras() {
        String ready = client("Pronta", "(44) 99999-0001");
        client("Sem vitrine", "Padaria", "BR", "Maringá", "(44) 99999-0002", null, false);
        client("Fixo sem WhatsApp", "Padaria", "BR", "Maringá", "(44) 3222-1234", null, true);
        String dnc = client("Não contatar", "(44) 99999-0003");
        api.post("/api/clients/" + dnc + "/do-not-contact", "{\"reason\":\"pediu\"}");
        String contacted = client("Já contatado", "(44) 99999-0004");
        jdbc.update("""
                insert into contact_attempt (client_id, kind, first_contact_mode, phone_e164, locale, message_rendered, sent_at)
                values (?::uuid, 'AMOSTRA', 'IMAGEM', '+5544999990004', 'pt-BR', 'oi', now() - interval '2 days')""", contacted);
        client("Outro cadastro do mesmo número", "(44) 99999-0004");
        jdbc.update("update message_template set is_default = false where locale = 'fr' and purpose = 'AMOSTRA'");
        client("Boulangerie sem template", "Padaria", "FR", "Paris", "06 12 34 56 78", "Europe/Paris", true);
        // Janela 09:00–11:30 e 14:00–17:30 em Tóquio não cruza com 08:00–19:00 em São Paulo.
        client("Sem sobreposição", "Padaria", "JP", "Tóquio", "090-1234-5678", "Asia/Tokyo", true);

        String today = today();

        assertThat(names(today)).containsExactly("Pronta");
        assertThat((String) item(today, "Pronta").get("reason")).isEqualTo("SCORE");
        assertThat(status(ready)).isEqualTo("NA_FILA");
    }

    @Test
    void geracaoNuncaPassaDoLimiteEDiversificaCategoriaNaCidade() {
        jdbc.update("update app_settings set daily_send_cap = 4"); // 50% de 4 = 2 por categoria + cidade
        client("Padaria 1", "(44) 99999-0001");
        client("Padaria 2", "(44) 99999-0002");
        client("Padaria 3", "(44) 99999-0003");
        client("Padaria 4", "(44) 99999-0004");
        client("Barbearia", "Barbearia", "BR", "Maringá", "(44) 99999-0005", null, true);
        client("Padaria de Londrina", "Padaria", "BR", "Londrina", "(43) 99999-0006", null, true);

        String today = today();

        assertThat(names(today)).containsExactly("Padaria 1", "Padaria 2", "Barbearia", "Padaria de Londrina");
        assertThat((Integer) JsonPath.read(today, "$.dailyCap")).isEqualTo(4);
    }

    // ── Liberação ─────────────────────────────────────────────────────────────

    @Test
    void liberaPortugalAntesDoBrasilDeManhaCedo() {
        noInterval();
        clock.set(Instant.parse("2026-12-02T11:15:00Z")); // 08:15 em SP = 11:15 em Lisboa
        client("Padaria BR", "(44) 99999-0001");
        client("Pastelaria PT", "Padaria", "PT", "Lisboa", "912 345 678", "Europe/Lisbon", true);
        assertThat(names(today(), "LIBERADO")).as("antes de iniciar o dia ninguém é liberado").isEmpty();

        String started = post("/api/queue/today/start");

        assertThat(names(started, "LIBERADO")).containsExactly("Pastelaria PT");
        Map<String, Object> br = item(started, "Padaria BR");
        assertThat(br.get("windowOpen")).isEqualTo(false);
        assertThat(br.get("windowOpensAt")).isEqualTo("2026-12-02T12:00:00Z"); // 09:00 em SP
        assertThat(open(itemId(started, "Pastelaria PT")).statusCode()).isEqualTo(200);
        String afterSend = today();
        assertThat(names(afterSend, "LIBERADO")).isEmpty();
        assertThat((String) JsonPath.read(afterSend, "$.nextReleaseAt")).isEqualTo("2026-12-02T12:00:00Z");

        clock.set(Instant.parse("2026-12-02T12:00:00Z"));
        assertThat(names(today(), "LIBERADO")).containsExactly("Padaria BR");
    }

    @Test
    void comHorarioDeFuncionamentoAJanelaEOHorarioDoCadastro() {
        noInterval();
        clock.set(Instant.parse("2026-12-02T15:00:00Z")); // qua 12:00 em SP: a janela padrão está no almoço
        client("Padaria sem horário", "(44) 99999-0001");
        String open = client("Padaria aberta", "(44) 99999-0002");
        jdbc.update("update client set opening_hours = ?::jsonb where id = ?::uuid",
                "{\"WED\":[{\"open\":\"07:00\",\"close\":\"18:00\"}]}", open);

        String started = post("/api/queue/today/start");

        assertThat(names(started, "LIBERADO")).containsExactly("Padaria aberta");
        Map<String, Object> withHours = item(started, "Padaria aberta");
        assertThat(withHours.get("openingHours")).isEqualTo(true);
        assertThat(withHours.get("windowClosesAt")).isEqualTo("2026-12-02T21:00:00Z"); // 18:00, quando fecha
        Map<String, Object> withoutHours = item(started, "Padaria sem horário");
        assertThat(withoutHours.get("openingHours")).isEqualTo(false);
        assertThat(withoutHours.get("windowOpensAt")).isEqualTo("2026-12-02T17:00:00Z"); // 14:00, a janela padrão
    }

    @Test
    void numeroSemWhatsAppDevolveAVagaECompletarFilaPuxaOutro() {
        jdbc.update("update app_settings set daily_send_cap = 1");
        String a = client("Padaria A", "(44) 99999-0001");
        String today = today();
        assertThat(open(itemId(today, "Padaria A")).statusCode()).isEqualTo(200);
        client("Padaria B", "(44) 99999-0002");
        assertThat(names(post("/api/queue/today/generate"))).as("limite de 1 já usado").containsExactly("Padaria A");

        HttpResponse<String> outcome = api.put("/api/clients/" + a + "/outcome", "{\"result\":\"SEM_WHATSAPP\"}");
        assertThat(outcome.statusCode()).as(outcome.body()).isEqualTo(200);

        String completed = post("/api/queue/today/generate");
        assertThat((Integer) JsonPath.read(completed, "$.sentToday")).as("a mensagem não saiu").isZero();
        assertThat(names(completed)).containsExactlyInAnyOrder("Padaria A", "Padaria B");
        assertThat(item(completed, "Padaria A").get("status")).isEqualTo("ENVIADO");
    }

    @Test
    void comAsDuasJanelasAbertasLiberaAQueFechaPrimeiro() {
        clock.set(Instant.parse("2026-12-02T14:10:00Z")); // 11:10 em SP (fecha 11:30); 14:10 em Lisboa (fecha 17:30)
        client("Pastelaria PT", "Padaria", "PT", "Lisboa", "912 345 678", "Europe/Lisbon", true);
        client("Padaria BR", "(44) 99999-0001");

        String started = post("/api/queue/today/start");

        assertThat(names(started, "LIBERADO")).containsExactly("Padaria BR");
        assertThat(item(started, "Padaria BR").get("windowClosesAt")).isEqualTo("2026-12-02T14:30:00Z");
    }

    @Test
    void intervaloMinimoEPcDormindo3hVoltaLiberandoUmPorVez() {
        clock.set(Instant.parse("2026-12-02T17:00:00Z")); // 14:00 em SP
        client("Padaria A", "(44) 99999-0001");
        client("Padaria B", "(44) 99999-0002");
        client("Padaria C", "(44) 99999-0003");
        String started = post("/api/queue/today/start");
        assertThat(names(started, "LIBERADO")).containsExactly("Padaria A");
        assertThat(open(itemId(started, "Padaria A")).statusCode()).isEqualTo(200);

        String waiting = today();
        clock.advance(Duration.ofHours(3)); // 17:00 em SP, janela ainda aberta até 17:30
        String back = today();

        assertThat(names(waiting, "LIBERADO")).as("intervalo mínimo de 3 min").isEmpty();
        assertThat((String) JsonPath.read(waiting, "$.nextReleaseAt")).isEqualTo("2026-12-02T17:03:00Z");
        assertThat(names(back, "LIBERADO")).hasSize(1);
        assertThat(names(back, "NA_FILA")).hasSize(1);
    }

    @Test
    void limitePorHoraSeguraALiberacaoEATelaSabeOMotivo() {
        jdbc.update("update app_settings set hourly_send_cap = 2");
        clock.set(Instant.parse("2026-12-02T17:00:00Z")); // 14:00 em SP
        client("Padaria A", "(44) 99999-0001");
        client("Padaria B", "(44) 99999-0002");
        client("Padaria C", "(44) 99999-0003");
        String started = post("/api/queue/today/start");
        assertThat(open(itemId(started, "Padaria A")).statusCode()).isEqualTo(200);
        String interval = today();
        clock.advance(Duration.ofMinutes(3));
        assertThat(open(itemId(today(), "Padaria B")).statusCode()).isEqualTo(200);

        clock.advance(Duration.ofMinutes(3)); // o intervalo já passou; a hora, não
        String held = today();
        clock.set(Instant.parse("2026-12-02T18:00:00Z"));
        String back = today();

        assertThat((Boolean) JsonPath.read(interval, "$.hourlyLimited")).as("aqui quem segura é o intervalo").isFalse();
        assertThat(names(held, "LIBERADO")).isEmpty();
        assertThat((Boolean) JsonPath.read(held, "$.hourlyLimited")).isTrue();
        assertThat((Integer) JsonPath.read(held, "$.hourlyCap")).isEqualTo(2);
        assertThat((String) JsonPath.read(held, "$.nextReleaseAt")).isEqualTo("2026-12-02T18:00:00Z");
        assertThat(names(back, "LIBERADO")).containsExactly("Padaria C");
        assertThat((Boolean) JsonPath.read(back, "$.hourlyLimited")).isFalse();
    }

    // ── Trava ─────────────────────────────────────────────────────────────────

    @Test
    void vigesimoPrimeiroEnvioBloqueadoComLimite20() {
        noInterval();
        jdbc.update("update app_settings set hourly_send_cap = 0");
        clock.set(Instant.parse("2026-12-02T17:00:00Z"));
        for (int i = 1; i <= 21; i++) {
            client("Loja %02d".formatted(i), "Categoria %02d".formatted(i), "BR", "Maringá",
                    "(44) 99998-%04d".formatted(i), null, true);
        }
        String today = today();
        List<String> ids = JsonPath.read(today, "$.items[*].id");
        assertThat(ids).as("a geração para no limite").hasSize(20);
        // O 21º chega por fora (aba velha, chamada direta à API): a trava no envio segura.
        String queueId = jdbc.queryForObject("select id::text from daily_queue", String.class);
        String leftover = jdbc.queryForObject("select id::text from client where id not in "
                + "(select client_id from daily_queue_item)", String.class);
        String showcase = jdbc.queryForObject("select id::text from showcase where client_id = ?::uuid limit 1",
                String.class, leftover);
        String extra = jdbc.queryForObject("""
                insert into daily_queue_item (queue_id, client_id, showcase_id, position, selection_reason)
                values (?::uuid, ?::uuid, ?::uuid, 21, 'FIXADO') returning id::text""",
                String.class, queueId, leftover, showcase);

        for (String id : ids) {
            assertThat(open(id).statusCode()).isEqualTo(200);
        }
        HttpResponse<String> twentyFirst = open(extra);

        assertThat(twentyFirst.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(twentyFirst.body(), "$.detail")).contains("Limite de 20 primeiros contatos");
        assertThat(jdbc.queryForObject("select count(*) from contact_attempt where kind = 'AMOSTRA'", Integer.class))
                .isEqualTo(20);
    }

    @Test
    void duasAberturasSimultaneasNaUltimaVagaSoUmaPassa() throws Exception {
        noInterval();
        jdbc.update("update app_settings set daily_send_cap = 3");
        client("Padaria A", "(44) 99999-0001");
        client("Barbearia B", "Barbearia", "BR", "Maringá", "(44) 99999-0002", null, true);
        client("Mercado C", "Mercado", "BR", "Maringá", "(44) 99999-0003", null, true);
        String today = today();
        jdbc.update("update app_settings set daily_send_cap = 2");
        assertThat(open(itemId(today, "Padaria A")).statusCode()).isEqualTo(200);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<HttpResponse<String>>> results = pool.invokeAll(List.<Callable<HttpResponse<String>>>of(
                    () -> open(itemId(today, "Barbearia B")), () -> open(itemId(today, "Mercado C"))));
            assertThat(List.of(results.get(0).get().statusCode(), results.get(1).get().statusCode()))
                    .containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdown();
        }
        assertThat(jdbc.queryForObject("select count(*) from contact_attempt where kind = 'AMOSTRA'", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void desfazerDevolveAVaga() {
        jdbc.update("update app_settings set daily_send_cap = 1");
        String a = client("Padaria A", "(44) 99999-0001");
        String today = today();
        String itemId = itemId(today, "Padaria A");
        assertThat(open(itemId).statusCode()).isEqualTo(200);
        assertThat(status(a)).isEqualTo("ENVIADO");

        String undone = post("/api/queue/items/" + itemId + "/undo");

        assertThat((Integer) JsonPath.read(undone, "$.sentToday")).isZero();
        assertThat(item(undone, "Padaria A").get("status")).isEqualTo("NA_FILA");
        assertThat(status(a)).isEqualTo("NA_FILA");
        assertThat(open(itemId).statusCode()).as("a vaga voltou").isEqualTo(200);
    }

    @Test
    void naoContatarDepoisDaGeracaoBloqueiaOItem() {
        String a = client("Padaria A", "(44) 99999-0001");
        String today = today();
        api.post("/api/clients/" + a + "/do-not-contact", "{\"reason\":\"Pediu para parar\"}");

        HttpResponse<String> response = open(itemId(today, "Padaria A"));
        String started = post("/api/queue/today/start");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).contains("não contatar");
        assertThat(item(started, "Padaria A").get("status")).isEqualTo("PULADO");
        assertThat((String) item(started, "Padaria A").get("skipReason")).startsWith("Saiu sozinho").contains("não contatar");
        assertThat(status(a)).isEqualTo("VITRINE_GERADA");
    }

    @Test
    void pausarBloqueiaOEnvioERetomarLibera() {
        client("Padaria A", "(44) 99999-0001");
        String itemId = itemId(post("/api/queue/today/start"), "Padaria A");
        post("/api/queue/today/pause");

        HttpResponse<String> paused = open(itemId);
        post("/api/queue/today/resume");
        HttpResponse<String> resumed = open(itemId);

        assertThat(paused.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(paused.body(), "$.detail")).contains("pausados");
        assertThat(resumed.statusCode()).isEqualTo(200);
    }

    // ── Virada do dia e adiados ───────────────────────────────────────────────

    @Test
    void viradaDoDiaNoMeuFusoAdiaOsNaoEnviadosQueVoltamComPrioridade() {
        client("Padaria A", "(44) 99999-0001");
        String b = client("Padaria B", "(44) 99999-0002");
        assertThat(open(itemId(today(), "Padaria A")).statusCode()).isEqualTo(200);

        clock.set(Instant.parse("2026-12-03T02:50:00Z")); // qua 23:50 em SP (já é quinta em UTC)
        String lateWednesday = today();
        clock.set(Instant.parse("2026-12-03T03:10:00Z")); // qui 00:10 em SP
        String afterMidnight = today();
        String c = client("Padaria C", "(44) 99999-0003");
        clock.set(THU_10H);
        String thursday = today();

        assertThat((String) JsonPath.read(lateWednesday, "$.date")).isEqualTo("2026-12-02");
        assertThat(names(lateWednesday, "NA_FILA")).containsExactly("Padaria B");
        assertThat((String) JsonPath.read(afterMidnight, "$.date")).isEqualTo("2026-12-03");
        assertThat((Object) JsonPath.read(afterMidnight, "$.status")).as("antes das 07:00").isNull();
        assertThat(jdbc.queryForObject("select status from daily_queue where queue_date = '2026-12-02'", String.class))
                .isEqualTo("FECHADA");
        assertThat(jdbc.queryForObject("""
                select i.status || ':' || i.postpone_count from daily_queue_item i join client c on c.id = i.client_id
                join daily_queue q on q.id = i.queue_id where q.queue_date = '2026-12-02' and c.business_name = 'Padaria B'""",
                String.class)).isEqualTo("ADIADO:1");
        assertThat(names(thursday)).containsExactly("Padaria B", "Padaria C");
        assertThat((String) item(thursday, "Padaria B").get("reason")).isEqualTo("ADIADO");
        assertThat((Integer) item(thursday, "Padaria B").get("postponeCount")).isEqualTo(1);
        assertThat(status(b)).isEqualTo("NA_FILA");
        assertThat(status(c)).isEqualTo("NA_FILA");
    }

    @Test
    void terceiroAdiamentoSaiDaSelecaoEVaiParaRevisar() {
        clock.set(MON_10H);
        String a = client("Padaria A", "(44) 99999-0001");
        assertThat(names(today())).containsExactly("Padaria A");
        clock.set(TUE_10H);
        assertThat((Integer) item(today(), "Padaria A").get("postponeCount")).isEqualTo(1);
        clock.set(WED_10H);
        assertThat((Integer) item(today(), "Padaria A").get("postponeCount")).isEqualTo(2);

        clock.set(THU_10H);
        String thursday = today();

        assertThat(names(thursday)).isEmpty();
        assertThat((List<String>) JsonPath.read(thursday, "$.review[*].businessName")).containsExactly("Padaria A");
        assertThat((List<Integer>) JsonPath.read(thursday, "$.review[*].postponeCount")).containsExactly(3);
        // Só volta se eu fixar.
        HttpResponse<String> pinned = api.post("/api/queue/pin/" + a, "");
        assertThat(pinned.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(pinned.body(), "$.reason")).isEqualTo("FIXADO");
    }

    // ── Freio ─────────────────────────────────────────────────────────────────

    private int answered;

    /** O resultado de um cliente antigo, um por chamada: o freio conta clientes. */
    private void outcome(String result, String reason, Instant decidedAt) {
        answered++;
        String old = client("Cliente antigo " + answered, "Padaria", "BR", "Maringá", "(44) 99998-000" + answered,
                null, false);
        jdbc.update("insert into outcome (client_id, result, refusal_reason, decided_at) values (?::uuid, ?, ?, ?)",
                old, result, reason, Timestamp.from(decidedAt));
    }

    @Test
    void doisBloqueiosEm7DiasReduzemOLimitePelaMetade() {
        jdbc.update("update app_settings set daily_send_cap = 4");
        outcome("RECUSOU", "BLOQUEOU_OU_DENUNCIOU", WED_10H.minus(Duration.ofDays(1)));
        outcome("RECUSOU", "BLOQUEOU_OU_DENUNCIOU", WED_10H.minus(Duration.ofDays(3)));
        for (int i = 1; i <= 4; i++) {
            client("Loja " + i, "Categoria " + i, "BR", "Maringá", "(44) 99999-000" + i, null, true);
        }

        String today = today();

        assertThat((Boolean) JsonPath.read(today, "$.brakeActive")).isTrue();
        assertThat((String) JsonPath.read(today, "$.brakeReason")).contains("2 bloqueios").contains("até 07/12");
        assertThat((Integer) JsonPath.read(today, "$.dailyCap")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(today, "$.configuredCap")).isEqualTo(4);
        assertThat(names(today)).hasSize(2);
    }

    @Test
    void recusaEducadaNaoLigaOFreioSoBloqueioOuDenuncia() {
        jdbc.update("update app_settings set daily_send_cap = 4");
        Instant yesterday = WED_10H.minus(Duration.ofDays(1));
        for (String reason : List.of("SEM_INTERESSE", "SEM_INTERESSE", "RECEBE_MUITAS_OFERTAS", "FAZ_COM_IA",
                "SEM_INTERESSE", "SEM_INTERESSE")) {
            outcome("RECUSOU", reason, yesterday);
        }
        outcome("RECUSOU", "BLOQUEOU_OU_DENUNCIOU", yesterday);

        String polite = today();
        assertThat((Boolean) JsonPath.read(polite, "$.brakeActive")).as("6 recusas e só 1 bloqueio").isFalse();
        assertThat((Integer) JsonPath.read(polite, "$.dailyCap")).isEqualTo(4);

        outcome("RECUSOU", "BLOQUEOU_OU_DENUNCIOU", yesterday);
        String blocked = today();
        assertThat((String) JsonPath.read(blocked, "$.brakeReason")).startsWith("Freio de qualidade: 2 bloqueios/denúncias");
        assertThat((Integer) JsonPath.read(blocked, "$.dailyCap")).isEqualTo(2);
    }

    @Test
    void freioPorPercentualPrecisaDeAmostraEDuraSeteDias() {
        jdbc.update("update app_settings set brake_refusal_pct = 30");
        Instant yesterday = WED_10H.minus(Duration.ofDays(1));
        outcome("RECUSOU", "SEM_INTERESSE", yesterday);
        outcome("RECUSOU", "SEM_INTERESSE", yesterday);
        outcome("AMOSTRA_ACEITA", null, yesterday);
        outcome("AMOSTRA_ACEITA", null, yesterday);
        outcome("SEM_RESPOSTA", null, yesterday); // não conta

        assertThat((Boolean) JsonPath.read(today(), "$.brakeActive")).as("4 respostas: pouco para %").isFalse();

        outcome("FECHADO", null, yesterday); // 2 de 5 = 40% ≥ 30%
        assertThat((Boolean) JsonPath.read(today(), "$.brakeActive")).isTrue();

        clock.set(Instant.parse("2026-12-08T13:00:00Z")); // disparou na terça 01/12: vale até 07/12
        assertThat((Boolean) JsonPath.read(today(), "$.brakeActive")).isFalse();
    }

    // ── Revisão: fixar, pular, substituir, mover ──────────────────────────────

    @Test
    void fixarComFilaCheiaTiraOUltimoEscolhidoAutomaticamente() {
        jdbc.update("update app_settings set daily_send_cap = 2");
        client("Padaria A", "(44) 99999-0001");
        String b = client("Barbearia B", "Barbearia", "BR", "Maringá", "(44) 99999-0002", null, true);
        String c = client("Mercado C", "Mercado", "BR", "Maringá", "(44) 99999-0003", null, true);
        String a = jdbc.queryForObject("select id::text from client where business_name = 'Padaria A'", String.class);
        assertThat(names(today())).containsExactly("Padaria A", "Barbearia B");

        HttpResponse<String> pinned = api.post("/api/queue/pin/" + c, "");
        String today = today();

        assertThat(pinned.statusCode()).isEqualTo(200);
        assertThat(names(today)).containsExactly("Mercado C", "Padaria A");
        assertThat(status(b)).isEqualTo("VITRINE_GERADA");
        // A fixado de novo + C fixado: não sobra ninguém automático para sair.
        assertThat(api.post("/api/queue/pin/" + a, "").statusCode()).isEqualTo(200);
        HttpResponse<String> full = api.post("/api/queue/pin/" + b, "");
        assertThat(full.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(full.body(), "$.detail")).contains("Sem vaga hoje");
    }

    @Test
    void enviarAgoraAntesDaGeracaoCriaAFilaDeHoje() {
        clock.set(Instant.parse("2026-12-02T09:30:00Z")); // 06:30: a fila ainda não foi gerada
        String a = client("Padaria A", "(44) 99999-0001");

        HttpResponse<String> pinned = api.post("/api/queue/pin/" + a, "");

        assertThat(pinned.statusCode()).as(pinned.body()).isEqualTo(200);
        String today = today();
        assertThat((String) JsonPath.read(today, "$.status")).isEqualTo("GERADA");
        assertThat(names(today)).containsExactly("Padaria A");
        // 06:30 está fora do meu horário (08:00–19:00): fica fixado, sai quando abrir.
        HttpResponse<String> send = open((String) JsonPath.read(pinned.body(), "$.id"));
        assertThat(send.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(send.body(), "$.detail")).contains("Fora da janela de envio");
    }

    @Test
    void substituirPularEMover() {
        jdbc.update("update app_settings set daily_send_cap = 3");
        client("Padaria A", "(44) 99999-0001");
        client("Barbearia B", "Barbearia", "BR", "Maringá", "(44) 99999-0002", null, true);
        client("Mercado C", "Mercado", "BR", "Maringá", "(44) 99999-0003", null, true);
        client("Farmácia D", "Farmácia", "BR", "Maringá", "(44) 99999-0004", null, true);
        String today = today();
        assertThat(names(today)).containsExactly("Padaria A", "Barbearia B", "Mercado C");

        String replaced = post("/api/queue/items/" + itemId(today, "Padaria A") + "/replace");
        assertThat(names(replaced, "NA_FILA")).containsExactly("Farmácia D", "Barbearia B", "Mercado C");
        assertThat((String) item(replaced, "Farmácia D").get("reason")).isEqualTo("SUBSTITUTO");
        assertThat((String) item(replaced, "Padaria A").get("skipReason")).isEqualTo("Substituído");

        HttpResponse<String> noOneLeft = api.post("/api/queue/items/" + itemId(replaced, "Barbearia B") + "/replace", "");
        assertThat(noOneLeft.statusCode()).isEqualTo(409);

        HttpResponse<String> moved = api.post("/api/queue/items/" + itemId(replaced, "Mercado C") + "/move",
                "{\"position\":1}");
        assertThat(moved.statusCode()).isEqualTo(200);
        assertThat(names(moved.body(), "NA_FILA")).containsExactly("Mercado C", "Farmácia D", "Barbearia B");

        HttpResponse<String> skipped = api.post("/api/queue/items/" + itemId(replaced, "Barbearia B") + "/skip",
                "{\"reason\":\"Fechado para reforma\"}");
        assertThat(skipped.statusCode()).isEqualTo(200);
        assertThat((String) item(skipped.body(), "Barbearia B").get("skipReason")).isEqualTo("Fechado para reforma");
        assertThat(names(skipped.body(), "NA_FILA")).containsExactly("Mercado C", "Farmácia D");
    }

    @Test
    void cadaItemMostraAMensagemEAAmostraQueVaoSair() {
        client("Padaria da Vila", "(44) 99999-0001");

        Map<String, Object> item = item(today(), "Padaria da Vila");

        assertThat((String) item.get("message")).startsWith("Olá, tudo bem? Aqui é João")
                .contains("Padaria da Vila");
        assertThat((String) item.get("pngUrl")).endsWith("/png?device=mobile");
        assertThat((String) item.get("clientTimeZone")).isEqualTo("America/Sao_Paulo");
        assertThat((List<?>) item.get("blockers")).isEmpty();
    }

    @Test
    void comSoTextoAFilaOlhaOTemplateSoTexto() {
        jdbc.update("update app_settings set first_contact_mode = 'TEXTO'");
        client("Padaria da Vila", "(44) 99999-0001");
        client("Trattoria Roma", "Restaurante", "IT", "Roma", "347 123 4567", "Europe/Rome", true);
        // Sem o template do primeiro contato com imagem, o italiano ainda entra: é o só texto que vale.
        jdbc.update("update message_template set is_default = false where locale = 'it' and purpose = 'AMOSTRA'");
        jdbc.update("update message_template set is_default = false where locale = 'pt-BR' and purpose = 'CONVITE'");

        assertThat(names(today())).containsExactly("Trattoria Roma");
    }

    // ── Configurações da fila ─────────────────────────────────────────────────

    @Test
    void configuracoesDaFilaValidamCadaCampo() {
        HttpResponse<String> invalid = api.put("/api/settings/queue", """
                {"clientWindow":{"days":[],"slots":[{"start":"11:30","end":"09:00"}]},
                 "ownerAvailability":{"timeZone":"Marte/Base","days":["MON"],"slots":[{"start":"08:00","end":"12:00"},
                                      {"start":"11:00","end":"19:00"}]},
                 "queueGenerationTime":"7h","diversityMaxPct":0,"brakeRefusalPct":101,"brakeBlockCount":0}""");

        assertThat(invalid.statusCode()).isEqualTo(400);
        assertThat((Map<String, String>) JsonPath.read(invalid.body(), "$.errors")).containsOnlyKeys(
                "clientWindow.days", "clientWindow.slots", "ownerAvailability.timeZone", "ownerAvailability.slots",
                "queueGenerationTime", "diversityMaxPct", "brakeRefusalPct", "brakeBlockCount");
        assertThat((String) JsonPath.read(invalid.body(), "$.errors.brakeRefusalPct")).isEqualTo("Entre 0 e 100.");

        HttpResponse<String> valid = api.put("/api/settings/queue", """
                {"clientWindow":{"days":["FRI","MON"],"slots":[{"start":"14:00","end":"17:30"},{"start":"09:00","end":"11:30"}]},
                 "ownerAvailability":{"timeZone":"Europe/Lisbon","days":["MON","FRI"],"slots":[{"start":"08:00","end":"18:00"}]},
                 "queueGenerationTime":"06:45","diversityMaxPct":40,"brakeRefusalPct":25,"brakeBlockCount":3}""");

        assertThat(valid.statusCode()).as(valid.body()).isEqualTo(200);
        String settings = api.get("/api/settings").body();
        assertThat((List<String>) JsonPath.read(settings, "$.clientWindow.days")).containsExactly("MON", "FRI");
        assertThat((List<String>) JsonPath.read(settings, "$.clientWindow.slots[*].start")).containsExactly("09:00", "14:00");
        assertThat((String) JsonPath.read(settings, "$.ownerTimeZone")).isEqualTo("Europe/Lisbon");
        assertThat((String) JsonPath.read(settings, "$.queueGenerationTime")).isEqualTo("06:45");
        assertThat((Integer) JsonPath.read(settings, "$.diversityMaxPct")).isEqualTo(40);
        assertThat((Integer) JsonPath.read(settings, "$.brakeRefusalPct")).isEqualTo(25);
    }

    @Test
    void percentualDoFreioVemZeradoEAceitaZeroMasNaoVazio() {
        assertThat((Integer) JsonPath.read(api.get("/api/settings").body(), "$.brakeRefusalPct")).as("padrão").isZero();

        String body = """
                {"clientWindow":{"days":["MON"],"slots":[{"start":"09:00","end":"11:30"}]},
                 "ownerAvailability":{"timeZone":"America/Sao_Paulo","days":["MON"],"slots":[{"start":"08:00","end":"18:00"}]},
                 "queueGenerationTime":"07:00","diversityMaxPct":50,"brakeRefusalPct":%s,"brakeBlockCount":2}""";

        assertThat(api.put("/api/settings/queue", body.formatted("0")).statusCode()).isEqualTo(200);
        assertThat(api.put("/api/settings/queue", body.formatted("null")).statusCode()).isEqualTo(400);
        assertThat(api.put("/api/settings/queue", body.formatted("-1")).statusCode()).isEqualTo(400);
    }
}
