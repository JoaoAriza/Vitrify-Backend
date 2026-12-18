package com.joao.vitrify.outreach.contact;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.showcase.ShowcaseService;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Fase 4 (HANDOFF §10): "link abre WhatsApp com texto correto em pt-BR, es e en; envio
 * registrado" — mais a trava do primeiro contato (§4.9). Desde a 4b o primeiro contato só sai
 * pela Fila do dia: "Enviar agora" = fixar o cliente na fila de hoje + abrir o item.
 */
class ContactIntegrationTests extends LoggedInIntegrationTest {

    /** Quarta-feira, 10:00 em São Paulo: dentro da janela padrão de um cliente no Brasil. */
    static final Instant WEDNESDAY_10H_BRT = Instant.parse("2026-12-02T13:00:00Z");

    @Autowired
    private ShowcaseService showcases;

    @BeforeEach
    void reset() {
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        jdbc.update("update app_settings set sender_name = 'João', sender_company = null");
        clock.set(WEDNESDAY_10H_BRT);
    }

    /** Cliente com vitrine gerada (só HTML: o PNG é gerado quando pedido). */
    private String client(String name, String country, String phone, String city) {
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"%s","category":"Padaria","countryCode":"%s","city":"%s","phone":"%s",
                 "theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}"""
                .formatted(name, country, city, phone));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        showcases.createVersion(UUID.fromString(id));
        return id;
    }

    /** "Enviar agora" da tela do cliente: fixa na fila de hoje e abre o item. */
    private HttpResponse<String> sendFirst(String clientId) {
        HttpResponse<String> pinned = api.post("/api/queue/pin/" + clientId, "");
        if (pinned.statusCode() != 200) {
            return pinned;
        }
        String itemId = JsonPath.read(pinned.body(), "$.id");
        return api.post("/api/queue/items/" + itemId + "/open", "");
    }

    private static String decodedText(String url) {
        return WhatsAppLinksTest.textParam(url);
    }

    private void noInterval() {
        jdbc.update("update app_settings set min_send_interval_s = 0");
    }

    // ── Idiomas ───────────────────────────────────────────────────────────────

    @Test
    void ptBrAbreOWhatsappComOTextoDoTemplateERegistraOEnvio() {
        String id = client("Padaria da Vila", "BR", "(44) 99999-8888", "Maringá");

        HttpResponse<String> response = sendFirst(id);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        String url = JsonPath.read(response.body(), "$.waUrl");
        assertThat(url).startsWith("https://web.whatsapp.com/send?phone=5544999998888&text=Ol%C3%A1%2C%20tudo%20bem%3F%20")
                .contains("%0A%0A"); // os parágrafos chegam ao WhatsApp
        String text = decodedText(url);
        assertThat(text).startsWith("Olá, tudo bem? Aqui é João, eu faço sites para negócios locais.\n\n")
                .contains("Vi Padaria da Vila no Google Maps", "Segue a imagem",
                        "É só uma amostra", "fotos, logo, textos, serviços e preços",
                        "Posso mandar um vídeo curto", "não mando mais mensagens")
                .isEqualTo(JsonPath.read(response.body(), "$.message"));
        assertThat((String) JsonPath.read(response.body(), "$.locale")).isEqualTo("pt-BR");
        assertThat((String) JsonPath.read(response.body(), "$.pngUrl")).endsWith("/png?device=mobile");

        var row = jdbc.queryForMap("select kind, phone_e164, locale, message_rendered, showcase_id, template_id, "
                + "queue_item_id, undone from contact_attempt where client_id = ?::uuid", id);
        assertThat(row).containsEntry("kind", "AMOSTRA").containsEntry("phone_e164", "+5544999998888")
                .containsEntry("locale", "pt-BR").containsEntry("message_rendered", text).containsEntry("undone", false);
        assertThat(row.get("showcase_id")).isNotNull();
        assertThat(row.get("template_id")).isNotNull();
        assertThat(row.get("queue_item_id")).isNotNull();
        assertThat((String) JsonPath.read(api.get("/api/clients/" + id).body(), "$.status")).isEqualTo("ENVIADO");
    }

    @Test
    void espanholEInglesSaemNoIdiomaDoPais() {
        // 12:30 em São Paulo = 09:30 na Cidade do México e 10:30 em Nova York: as três janelas abertas.
        clock.set(Instant.parse("2026-12-02T15:30:00Z"));
        noInterval();
        String mx = client("Panadería Sol", "MX", "55 1234 5678", "Ciudad de México");
        String us = client("Joe's Diner", "US", "(212) 736-5000", "New York");

        HttpResponse<String> esResponse = sendFirst(mx);
        HttpResponse<String> enResponse = sendFirst(us);

        assertThat(esResponse.statusCode()).as(esResponse.body()).isEqualTo(200);
        assertThat(enResponse.statusCode()).as(enResponse.body()).isEqualTo(200);
        String es = decodedText(JsonPath.read(esResponse.body(), "$.waUrl"));
        String en = decodedText(JsonPath.read(enResponse.body(), "$.waUrl"));
        assertThat(es).startsWith("¡Hola! ¿Qué tal? Soy João").contains("Vi Panadería Sol en Google Maps",
                "Es solo una muestra");
        assertThat(en).startsWith("Hi, I'm João and I build websites").contains("I came across Joe's Diner on Google Maps",
                "It's just a sample");
    }

    // ── Trava ─────────────────────────────────────────────────────────────────

    @Test
    void primeiroContatoNaoSaiMaisDiretoPelaTelaDoCliente() {
        String id = client("Padaria da Vila", "BR", "(44) 99999-8888", "Maringá");

        HttpResponse<String> response = api.post("/api/clients/" + id + "/contacts", "{\"kind\":\"AMOSTRA\"}");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).contains("Fila do dia").contains("Enviar agora");
        assertThat(jdbc.queryForObject("select count(*) from contact_attempt", Integer.class)).isZero();
    }

    @Test
    void mesmoClienteOuMesmoTelefoneNaoRecebeSegundoPrimeiroContato() {
        noInterval();
        String first = client("Padaria da Vila", "BR", "(44) 99999-8888", "Maringá");
        assertThat(sendFirst(first).statusCode()).isEqualTo(200);

        HttpResponse<String> again = sendFirst(first);
        String duplicate = client("Padaria da Vila (cadastro repetido)", "BR", "44 99999-8888", "Maringá");
        HttpResponse<String> otherRecord = sendFirst(duplicate);

        assertThat(again.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(again.body(), "$.detail")).contains("já recebeu o primeiro contato");
        assertThat(otherRecord.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(otherRecord.body(), "$.detail")).contains("em outro cadastro");
    }

    @Test
    void intervaloMinimoEntrePrimeirosContatos() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        String b = client("Padaria B", "BR", "(44) 99999-0002", "Maringá");
        assertThat(sendFirst(a).statusCode()).isEqualTo(200);

        HttpResponse<String> response = sendFirst(b);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).contains("Intervalo mínimo de 3 min");
        String preview = api.get("/api/clients/" + b + "/contact-preview").body();
        assertThat((String) JsonPath.read(preview, "$.nextAllowedAt")).isNotNull();
        assertThat((Boolean) JsonPath.read(preview, "$.canSend")).isFalse();

        clock.advance(Duration.ofMinutes(3));
        assertThat(sendFirst(b).statusCode()).isEqualTo(200);
    }

    @Test
    void limitePorHoraEhUmaJanelaCorridaDe60Minutos() {
        noInterval();
        jdbc.update("update app_settings set hourly_send_cap = 2");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        String b = client("Padaria B", "BR", "(44) 99999-0002", "Maringá");
        String c = client("Padaria C", "BR", "(44) 99999-0003", "Maringá");
        String d = client("Padaria D", "BR", "(44) 99999-0004", "Maringá");
        Instant start = clock.instant();
        assertThat(sendFirst(a).statusCode()).isEqualTo(200);
        clock.advance(Duration.ofMinutes(20));
        assertThat(sendFirst(b).statusCode()).isEqualTo(200);

        clock.advance(Duration.ofMinutes(39)); // 59 min depois do primeiro
        HttpResponse<String> third = sendFirst(c);
        assertThat(third.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(third.body(), "$.detail"))
                .contains("Limite de 2 primeiros contatos por hora");
        String preview = api.get("/api/clients/" + c + "/contact-preview").body();
        assertThat(Instant.parse(JsonPath.read(preview, "$.nextAllowedAt"))).isEqualTo(start.plus(Duration.ofHours(1)));

        // Completou a hora do primeiro: abre uma vaga só; a seguinte espera a hora do segundo.
        clock.advance(Duration.ofMinutes(1));
        assertThat(sendFirst(c).statusCode()).isEqualTo(200);
        assertThat(sendFirst(d).statusCode()).isEqualTo(409);
        clock.advance(Duration.ofMinutes(20));
        assertThat(sendFirst(d).statusCode()).isEqualTo(200);
    }

    @Test
    void numeroSemWhatsAppNaoOcupaVagaDaHoraEZeroDesligaOLimite() {
        noInterval();
        jdbc.update("update app_settings set hourly_send_cap = 1");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        String b = client("Padaria B", "BR", "(44) 99999-0002", "Maringá");
        String c = client("Padaria C", "BR", "(44) 99999-0003", "Maringá");
        assertThat(sendFirst(a).statusCode()).isEqualTo(200);
        assertThat(sendFirst(b).statusCode()).isEqualTo(409);

        assertThat(api.put("/api/clients/" + a + "/outcome", "{\"result\":\"SEM_WHATSAPP\"}").statusCode())
                .isEqualTo(200);
        assertThat(sendFirst(b).statusCode()).as("a mensagem não saiu").isEqualTo(200);
        assertThat(sendFirst(c).statusCode()).isEqualTo(409);

        jdbc.update("update app_settings set hourly_send_cap = 0");
        assertThat(sendFirst(c).statusCode()).isEqualTo(200);
    }

    @Test
    void limiteDiarioBloqueiaOProximoEConversaNaoConta() {
        noInterval();
        jdbc.update("update app_settings set daily_send_cap = 2");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        String b = client("Padaria B", "BR", "(44) 99999-0002", "Maringá");
        String c = client("Padaria C", "BR", "(44) 99999-0003", "Maringá");
        assertThat(sendFirst(a).statusCode()).isEqualTo(200);
        // Conversa depois do 1º contato: livre e fora do limite.
        assertThat(api.post("/api/clients/" + a + "/contacts", "{\"kind\":\"TEXTO\"}").statusCode()).isEqualTo(201);
        assertThat(sendFirst(b).statusCode()).isEqualTo(200);

        HttpResponse<String> third = sendFirst(c);

        assertThat(third.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(third.body(), "$.detail")).contains("Limite de 2 primeiros contatos");
        assertThat(jdbc.queryForObject("select count(*) from contact_attempt where kind = 'AMOSTRA'", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void duasChamadasSimultaneasNaUltimaVagaSoUmaPassa() throws Exception {
        noInterval();
        jdbc.update("update app_settings set daily_send_cap = 1");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        String b = client("Padaria B", "BR", "(44) 99999-0002", "Maringá");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<HttpResponse<String>>> results = pool.invokeAll(List.<Callable<HttpResponse<String>>>of(
                    () -> sendFirst(a), () -> sendFirst(b)));
            List<Integer> statuses = List.of(results.get(0).get().statusCode(), results.get(1).get().statusCode());
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdown();
        }
        assertThat(jdbc.queryForObject("select count(*) from contact_attempt where kind = 'AMOSTRA'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void desfazerEm10sDevolveAVagaEOClienteVoltaParaAFila() {
        noInterval();
        jdbc.update("update app_settings set daily_send_cap = 1");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        String contactId = JsonPath.read(sendFirst(a).body(), "$.contactId");

        HttpResponse<String> undo = api.post("/api/contacts/" + contactId + "/undo", "");

        assertThat(undo.statusCode()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(undo.body(), "$.undone")).isTrue();
        // Desfeito pela tela do cliente: ele volta para a fila de hoje e a vaga (limite 1) volta.
        assertThat((String) JsonPath.read(api.get("/api/clients/" + a).body(), "$.status")).isEqualTo("NA_FILA");
        assertThat(sendFirst(a).statusCode()).isEqualTo(200);
    }

    @Test
    void depoisDe10sODesfazerEhRecusadoEOEnvioConta() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        String contactId = JsonPath.read(sendFirst(a).body(), "$.contactId");
        clock.advance(Duration.ofSeconds(20));

        HttpResponse<String> undo = api.post("/api/contacts/" + contactId + "/undo", "");

        assertThat(undo.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(undo.body(), "$.detail")).contains("Passou o prazo de 10 s");
        assertThat((String) JsonPath.read(api.get("/api/clients/" + a).body(), "$.status")).isEqualTo("ENVIADO");
    }

    @Test
    void naoContatarBloqueiaEnvioELinkEApareceNoCadastro() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        assertThat(api.post("/api/clients/" + a + "/do-not-contact", "{\"reason\":\"Pediu para parar\"}").statusCode())
                .isEqualTo(201);

        HttpResponse<String> send = sendFirst(a);

        assertThat(send.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(send.body(), "$.detail")).contains("não contatar");
        assertThat((Boolean) JsonPath.read(api.get("/api/clients/" + a).body(), "$.doNotContact")).isTrue();
        assertThat((List<String>) JsonPath.read(api.get("/api/clients/" + a + "/contact-preview").body(), "$.blockers"))
                .anyMatch(b -> b.contains("não contatar"));
    }

    @Test
    void fixoSemWhatsappESemVitrineSaoBloqueadosComOMotivo() {
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"Fixo","category":"Padaria","countryCode":"BR","city":"Maringá",
                 "phone":"44 3222-1234","theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}""");
        String id = JsonPath.read(created.body(), "$.id");

        List<String> blockers = JsonPath.read(api.get("/api/clients/" + id + "/contact-preview").body(), "$.blockers");

        assertThat(blockers).anyMatch(b -> b.contains("sem WhatsApp")).anyMatch(b -> b.contains("Gere as vitrines"));
        assertThat(sendFirst(id).statusCode()).isEqualTo(409);
    }

    @Test
    void semMeuNomeNasConfiguracoesOEnvioExplicaOQueFalta() {
        jdbc.update("update app_settings set sender_name = null");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        HttpResponse<String> response = sendFirst(a);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).contains("Meu nome");
    }

    @Test
    void foraDaJanelaDoClienteAPreviaDizQuandoAbre() {
        clock.set(Instant.parse("2026-12-02T15:00:00Z")); // 12:00 em São Paulo: entre as duas faixas
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        String preview = api.get("/api/clients/" + a + "/contact-preview").body();
        HttpResponse<String> send = sendFirst(a);

        assertThat((List<String>) JsonPath.read(preview, "$.blockers"))
                .anyMatch(b -> b.contains("Fora da janela de envio agora: a próxima abre às 14:00"));
        assertThat((String) JsonPath.read(preview, "$.windowOpensAt")).isEqualTo("2026-12-02T17:00:00Z");
        assertThat(send.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(send.body(), "$.detail")).contains("Fora da janela");
    }

    @Test
    void prevVisualizacaoDoPrimeiroContatoNuncaEntregaOLink() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        String preview = api.get("/api/clients/" + a + "/contact-preview?kind=AMOSTRA").body();

        assertThat((Boolean) JsonPath.read(preview, "$.canSend")).isTrue();
        assertThat((String) JsonPath.read(preview, "$.message")).contains("Padaria A");
        assertThat((Object) JsonPath.read(preview, "$.url")).isNull(); // só sai pelo open da fila, que passa pela trava
    }

    // ── Conversa depois do 1º contato ────────────────────────────────────────

    @Test
    void whatsappLinkDaConversaSoDepoisDoPrimeiroContato() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        HttpResponse<String> before = api.get("/api/clients/" + a + "/whatsapp-link");
        sendFirst(a);
        HttpResponse<String> after = api.get("/api/clients/" + a + "/whatsapp-link");

        assertThat(before.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(before.body(), "$.detail")).contains("Enviar agora");
        assertThat(after.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(after.body(), "$.url")).isEqualTo("https://web.whatsapp.com/send?phone=5544999990001");
        assertThat((String) JsonPath.read(after.body(), "$.phoneType")).isEqualTo("MOBILE");
    }

    @Test
    void historicoMostraOsEnviosDoMaisNovoParaOMaisAntigo() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        sendFirst(a);
        clock.advance(Duration.ofSeconds(1));
        api.post("/api/clients/" + a + "/contacts", "{\"kind\":\"TEXTO\"}");

        String history = api.get("/api/clients/" + a + "/contacts").body();

        assertThat((List<String>) JsonPath.read(history, "$[*].kind")).containsExactly("TEXTO", "AMOSTRA");
    }

    // ── Frase de benefícios (depois da imagem) ───────────────────────────────

    @Test
    void primeiroContatoPreparaAFraseDeBeneficiosParaDepoisDaImagem() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        String preview = api.get("/api/clients/" + a + "/contact-preview?kind=AMOSTRA").body();
        String queueItem = api.post("/api/queue/pin/" + a, "").body();
        HttpResponse<String> sent = api.post("/api/queue/items/" + JsonPath.read(queueItem, "$.id") + "/open", "");

        String followUp = JsonPath.read(preview, "$.followUp");
        assertThat(followUp).startsWith("Um site próprio ajuda Padaria A a ser encontrado no Google")
                .contains("WhatsApp");
        assertThat((String) JsonPath.read(queueItem, "$.followUp")).isEqualTo(followUp);
        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(sent.body(), "$.followUp")).isEqualTo(followUp);
        // Vai depois da imagem, em outra mensagem: não entra no texto do link.
        assertThat(decodedText(JsonPath.read(sent.body(), "$.waUrl"))).doesNotContain("Um site próprio");
        assertThat(jdbc.queryForObject("select follow_up_message from contact_attempt where client_id = ?::uuid",
                String.class, a)).isEqualTo(followUp);
    }

    @Test
    void historicoGuardaAFraseDoPrimeiroContatoEAConversaNaoTemFrase() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        sendFirst(a);
        clock.advance(Duration.ofSeconds(1));
        HttpResponse<String> conversation = api.post("/api/clients/" + a + "/contacts", "{\"kind\":\"TEXTO\"}");

        String history = api.get("/api/clients/" + a + "/contacts").body();

        assertThat((Object) JsonPath.read(conversation.body(), "$.followUp")).isNull();
        assertThat((Object) JsonPath.read(history, "$[0].followUp")).isNull();
        assertThat((String) JsonPath.read(history, "$[1].followUp")).startsWith("Um site próprio ajuda Padaria A");
    }

    @Test
    void fraseDeBeneficiosSaiNoIdiomaDoCliente() {
        String pl = client("Piekarnia Kowalski", "PL", "512 345 678", "Kraków");
        String mx = client("Panadería Sol", "MX", "55 1234 5678", "Ciudad de México");

        String plFollowUp = JsonPath.read(api.get("/api/clients/" + pl + "/contact-preview").body(), "$.followUp");
        String esFollowUp = JsonPath.read(api.get("/api/clients/" + mx + "/contact-preview").body(), "$.followUp");

        assertThat(plFollowUp).startsWith("Własna strona internetowa pomaga klientom znaleźć Państwa w Google");
        assertThat(esFollowUp).startsWith("Un sitio web propio ayuda a que Panadería Sol aparezca en Google");
    }

    @Test
    void semTemplateDeBeneficiosOPrimeiroContatoSaiIgualSemFrase() {
        jdbc.update("update message_template set is_default = false "
                + "where locale = 'pt-BR' and purpose = 'BENEFICIOS_AMOSTRA'");
        try {
            String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

            String preview = api.get("/api/clients/" + a + "/contact-preview").body();
            HttpResponse<String> sent = sendFirst(a);

            assertThat((Boolean) JsonPath.read(preview, "$.canSend")).isTrue();
            assertThat((Object) JsonPath.read(preview, "$.followUp")).isNull();
            assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
            assertThat((Object) JsonPath.read(sent.body(), "$.followUp")).isNull();
        } finally {
            jdbc.update("update message_template set is_default = true "
                    + "where locale = 'pt-BR' and purpose = 'BENEFICIOS_AMOSTRA' and name = 'Benefícios após a imagem'");
        }
    }

    // ── Primeiro contato só com texto ─────────────────────────────────────────

    @Test
    void soTextoPedeParaMandarOVideoSemImagemESemFraseDeBeneficios() {
        firstContactMode("TEXTO");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        String preview = api.get("/api/clients/" + a + "/contact-preview?kind=AMOSTRA").body();
        String queueItem = api.post("/api/queue/pin/" + a, "").body();
        HttpResponse<String> sent = api.post("/api/queue/items/" + JsonPath.read(queueItem, "$.id") + "/open", "");

        assertThat((Boolean) JsonPath.read(preview, "$.canSend")).as(preview).isTrue();
        assertThat((String) JsonPath.read(preview, "$.firstContactMode")).isEqualTo("TEXTO");
        assertThat((String) JsonPath.read(preview, "$.templateName")).isEqualTo("Primeiro contato só texto");
        assertThat((Object) JsonPath.read(preview, "$.followUp")).isNull();
        assertThat((String) JsonPath.read(queueItem, "$.firstContactMode")).isEqualTo("TEXTO");
        assertThat((Object) JsonPath.read(queueItem, "$.pngUrl")).isNull();

        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(sent.body(), "$.firstContactMode")).isEqualTo("TEXTO");
        assertThat((Object) JsonPath.read(sent.body(), "$.videoUrl")).isNull();
        assertThat((Object) JsonPath.read(sent.body(), "$.pngUrl")).isNull();
        assertThat((Object) JsonPath.read(sent.body(), "$.followUp")).isNull();
        assertThat(decodedText(JsonPath.read(sent.body(), "$.waUrl")))
                .startsWith("Olá, tudo bem? Aqui é João, eu faço sites para negócios locais.\n\nVi Padaria A no Google Maps")
                .contains("É só uma amostra", "Posso mandar um vídeo curto mostrando como ficou?",
                        "não mando mais mensagens")
                .doesNotContain("imagem").doesNotContain("http");
        // Continua sendo o primeiro contato: conta no limite, anda o funil e guarda a vitrine oferecida.
        assertThat(jdbc.queryForMap("select kind, first_contact_mode, follow_up_message, showcase_id is not null as showcase "
                + "from contact_attempt where client_id = ?::uuid", a))
                .containsEntry("kind", "AMOSTRA").containsEntry("first_contact_mode", "TEXTO")
                .containsEntry("follow_up_message", null).containsEntry("showcase", true);
        String client = api.get("/api/clients/" + a).body();
        assertThat((String) JsonPath.read(client, "$.status")).isEqualTo("ENVIADO");
        assertThat((String) JsonPath.read(api.get("/api/clients/" + a + "/contacts").body(), "$[0].firstContactMode"))
                .isEqualTo("TEXTO");
    }

    @Test
    void soTextoSaiNoIdiomaDoCliente() {
        firstContactMode("TEXTO");
        String pl = client("Piekarnia Kowalski", "PL", "512 345 678", "Kraków");
        String us = client("Joe's Diner", "US", "(212) 736-5000", "New York");

        assertThat((String) JsonPath.read(api.get("/api/clients/" + pl + "/contact-preview").body(), "$.message"))
                .startsWith("Dzień dobry! Nazywam się João").contains("Czy mogę przesłać krótki film z podglądem?");
        assertThat((String) JsonPath.read(api.get("/api/clients/" + us + "/contact-preview").body(), "$.message"))
                .startsWith("Hi, I'm João").contains("Can I send you a short video of how it looks?");
    }

    @Test
    void trocarOJeitoDoPrimeiroContatoNaoMudaOQueJaSaiu() {
        noInterval();
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        String b = client("Padaria B", "BR", "(44) 99999-0002", "Maringá");
        sendFirst(a);
        firstContactMode("TEXTO");
        sendFirst(b);

        String today = api.get("/api/queue/today").body();

        assertThat((List<String>) JsonPath.read(today, "$.items[?(@.businessName == 'Padaria A')].firstContactMode"))
                .containsExactly("IMAGEM");
        assertThat((List<String>) JsonPath.read(today, "$.items[?(@.businessName == 'Padaria A')].pngUrl"))
                .singleElement().asString().endsWith("/png?device=mobile");
        assertThat((List<String>) JsonPath.read(today, "$.items[?(@.businessName == 'Padaria A')].followUp"))
                .singleElement().asString().startsWith("Um site próprio");
        assertThat((List<String>) JsonPath.read(today, "$.items[?(@.businessName == 'Padaria B')].firstContactMode"))
                .containsExactly("TEXTO");
    }

    @Test
    void soTextoExigeOTemplateDeleEAVitrinePronta() {
        firstContactMode("TEXTO");
        jdbc.update("update message_template set is_default = false where locale = 'pt-BR' and purpose = 'CONVITE'");
        try {
            String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
            jdbc.update("delete from showcase where client_id = ?::uuid", a);

            List<String> blockers = JsonPath.read(api.get("/api/clients/" + a + "/contact-preview").body(), "$.blockers");

            assertThat(blockers).anySatisfy(b -> assertThat(b).contains("template de primeiro contato só texto padrão em pt-BR"))
                    .anySatisfy(b -> assertThat(b).startsWith("Gere as vitrines antes do primeiro contato"));
        } finally {
            jdbc.update("update message_template set is_default = true where locale = 'pt-BR' and purpose = 'CONVITE' "
                    + "and name = 'Primeiro contato só texto'"); // o "(anterior)" continua fora do padrão
        }
    }

    // ── Primeiro contato com vídeo ────────────────────────────────────────────

    @Test
    void comVideoAFilaPedeOVideoESoLiberaOEnvioComElePronto() {
        firstContactMode("VIDEO");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        String queueItem = api.post("/api/queue/pin/" + a, "").body();
        String itemId = JsonPath.read(queueItem, "$.id");
        HttpResponse<String> notReady = api.post("/api/queue/items/" + itemId + "/open", "");

        // Entrou na fila: o vídeo foi pedido (nos testes a thread de vídeo fica desligada).
        assertThat(jdbc.queryForList("select video_status from showcase where client_id = ?::uuid "
                + "and video_status is not null", String.class, a)).containsExactly("PENDENTE");
        assertThat((String) JsonPath.read(queueItem, "$.firstContactMode")).isEqualTo("VIDEO");
        assertThat((Object) JsonPath.read(queueItem, "$.pngUrl")).isNull();
        assertThat((Object) JsonPath.read(queueItem, "$.videoUrl")).isNull();
        assertThat((List<String>) JsonPath.read(queueItem, "$.blockers"))
                .containsExactly("O vídeo ainda está sendo gerado (pendente). Volte em alguns minutos.");
        assertThat(notReady.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(notReady.body(), "$.detail")).contains("O vídeo ainda está sendo gerado");
        assertThat(jdbc.queryForObject("select count(*) from contact_attempt", Integer.class)).isZero();

        videoReady(a);
        String today = api.get("/api/queue/today").body();
        HttpResponse<String> sent = api.post("/api/queue/items/" + itemId + "/open", "");

        String video = "/api/showcases/" + jdbc.queryForObject("select id::text from showcase where client_id = ?::uuid "
                + "and video_status = 'PRONTO'", String.class, a) + "/video?variant=";
        assertThat((List<String>) JsonPath.read(today, "$.items[0].blockers")).isEmpty();
        assertThat((String) JsonPath.read(today, "$.items[0].videoUrl")).isEqualTo(video + "envio");
        assertThat((String) JsonPath.read(today, "$.items[0].videoPosterUrl")).isEqualTo(video + "poster");
        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(sent.body(), "$.firstContactMode")).isEqualTo("VIDEO");
        assertThat((String) JsonPath.read(sent.body(), "$.videoUrl")).isEqualTo(video + "envio");
        assertThat((Object) JsonPath.read(sent.body(), "$.pngUrl")).isNull();
        // A frase de benefícios é a mesma da imagem: entre os dois jeitos, só a mídia muda.
        assertThat((String) JsonPath.read(sent.body(), "$.followUp")).startsWith("Um site próprio ajuda Padaria A");
        assertThat(decodedText(JsonPath.read(sent.body(), "$.waUrl")))
                .startsWith("Olá, tudo bem? Aqui é João, eu faço sites para negócios locais.\n\nVi Padaria A no Google Maps")
                .contains("Segue um vídeo curto mostrando como ele fica no celular.", "É só uma amostra",
                        "O que acharam? Se tiverem interesse, me respondam que eu explico como funciona.",
                        "não mando mais mensagens")
                .doesNotContain("imagem").doesNotContain("Posso mandar").doesNotContain("http");
        assertThat(jdbc.queryForMap("select kind, first_contact_mode from contact_attempt where client_id = ?::uuid", a))
                .containsEntry("kind", "AMOSTRA").containsEntry("first_contact_mode", "VIDEO");
        assertThat((String) JsonPath.read(api.get("/api/clients/" + a + "/contacts").body(), "$[0].firstContactMode"))
                .isEqualTo("VIDEO");
        assertThat((String) JsonPath.read(api.get("/api/queue/today").body(), "$.items[0].videoUrl"))
                .isEqualTo(video + "envio");
    }

    @Test
    void trocarParaVideoComAFilaMontadaPedeOsVideosDeQuemEspera() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        api.post("/api/queue/pin/" + a, "");
        assertThat(jdbc.queryForObject("select count(*) from showcase where video_status is not null", Integer.class))
                .isZero();

        firstContactMode("VIDEO");
        String today = api.get("/api/queue/today").body();

        assertThat(jdbc.queryForList("select video_status from showcase where client_id = ?::uuid "
                + "and video_status is not null", String.class, a)).containsExactly("PENDENTE");
        assertThat((String) JsonPath.read(today, "$.items[0].firstContactMode")).isEqualTo("VIDEO");
        assertThat((String) JsonPath.read(today, "$.items[0].message")).contains("Segue um vídeo curto");
    }

    @Test
    void comVideoUsaOVideoQueJaExisteEPedeDeNovoSoQuemNaoTem() {
        firstContactMode("VIDEO");
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");
        // O dono já tinha gerado o vídeo de outro modelo: é ele que vai, sem pedir outro.
        String chosen = jdbc.queryForObject("select id::text from showcase where client_id = ?::uuid "
                + "and template_code = 'classico'", String.class, a);
        assertThat(api.post("/api/showcases/" + chosen + "/video", "").statusCode()).isEqualTo(202);

        api.post("/api/queue/pin/" + a, "");

        assertThat(jdbc.queryForList("select id::text from showcase where client_id = ?::uuid "
                + "and video_status is not null", String.class, a)).containsExactly(chosen);
    }

    @Test
    void comVideoSaiNoIdiomaDoCliente() {
        firstContactMode("VIDEO");
        String pl = client("Piekarnia Kowalski", "PL", "512 345 678", "Kraków");
        String us = client("Joe's Diner", "US", "(212) 736-5000", "New York");

        String plPreview = api.get("/api/clients/" + pl + "/contact-preview").body();
        assertThat((String) JsonPath.read(plPreview, "$.message"))
                .startsWith("Dzień dobry! Nazywam się João").contains("W krótkim filmie widać", "Jak się Państwu podoba?");
        assertThat((String) JsonPath.read(plPreview, "$.templateName")).isEqualTo("Primeiro contato com vídeo");
        assertThat((String) JsonPath.read(api.get("/api/clients/" + us + "/contact-preview").body(), "$.message"))
                .startsWith("Hi, I'm João").contains("Here's a short video of how it looks on a phone.",
                        "What do you think?");
    }

    @Test
    void comVideoExigeOTemplateDele() {
        firstContactMode("VIDEO");
        jdbc.update("update message_template set is_default = false where locale = 'pt-BR' and purpose = 'AMOSTRA_VIDEO'");
        try {
            String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

            List<String> blockers = JsonPath.read(api.get("/api/clients/" + a + "/contact-preview").body(), "$.blockers");
            HttpResponse<String> pinned = api.post("/api/queue/pin/" + a, "");

            assertThat(blockers).anySatisfy(b -> assertThat(b).contains("template de primeiro contato com vídeo padrão em pt-BR"));
            assertThat(pinned.statusCode()).isEqualTo(409);
            // Sem template não entra na fila, e nenhum vídeo é gerado à toa.
            assertThat(jdbc.queryForObject("select count(*) from showcase where video_status is not null", Integer.class))
                    .isZero();
        } finally {
            jdbc.update("update message_template set is_default = true where locale = 'pt-BR' "
                    + "and purpose = 'AMOSTRA_VIDEO'");
        }
    }

    @Test
    void osTresJeitosTemTextoNosOitoIdiomas() {
        assertThat(jdbc.queryForList("""
                        select purpose || ' ' || locale from message_template
                        where is_default and purpose in ('AMOSTRA', 'CONVITE', 'AMOSTRA_VIDEO')
                          and body like '%{{meuNome}}%' and body like '%{{estabelecimento}}%'
                        order by 1""", String.class))
                .filteredOn(row -> row.startsWith("AMOSTRA_VIDEO "))
                .containsExactly("AMOSTRA_VIDEO de", "AMOSTRA_VIDEO en", "AMOSTRA_VIDEO es", "AMOSTRA_VIDEO fr",
                        "AMOSTRA_VIDEO it", "AMOSTRA_VIDEO pl", "AMOSTRA_VIDEO pt-BR", "AMOSTRA_VIDEO pt-PT");
    }

    /** O jeito de sair o primeiro contato, pela tela de Configurações, como o dono faz. */
    private void firstContactMode(String mode) {
        HttpResponse<String> saved = api.put("/api/settings", """
                {"senderName":"João","dailySendCap":20,"minSendIntervalMinutes":8,"firstContactMode":"%s"}"""
                .formatted(mode));
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(saved.body(), "$.firstContactMode")).isEqualTo(mode);
    }

    private void videoReady(String clientId) {
        jdbc.update("update showcase set video_status = 'PRONTO', video_send_path = 'videos/x/v1/envio.mp4' "
                + "where client_id = ?::uuid and video_status is not null", clientId);
    }

    @Test
    void videoSoDepoisDoAceite() {
        String a = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        HttpResponse<String> response = api.post("/api/clients/" + a + "/contacts", "{\"kind\":\"VIDEO\"}");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).contains("aceitar a amostra");
    }
}
