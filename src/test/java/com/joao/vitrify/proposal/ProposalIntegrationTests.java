package com.joao.vitrify.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.showcase.ShowcaseService;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Proposta pelo WhatsApp: nível, o que inclui e preço, no idioma do cliente e só depois da resposta. */
class ProposalIntegrationTests extends LoggedInIntegrationTest {

    /** Quarta-feira, 10:00 em São Paulo. */
    static final Instant WED_10H = Instant.parse("2026-12-02T13:00:00Z");

    @Autowired
    private ShowcaseService showcases;

    @BeforeEach
    void reset() {
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
        jdbc.update("update app_settings set sender_name = 'João', sender_company = null, min_send_interval_s = 0, "
                + "daily_send_cap = 20");
        clock.set(WED_10H);
    }

    private String client(String name, String category, String country, String phone, String city) {
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"%s","category":"%s","countryCode":"%s","city":"%s","phone":"%s",
                 "theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}"""
                .formatted(name, category, country, city, phone));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        showcases.createVersion(UUID.fromString(id));
        return id;
    }

    private String contacted(String name, String category, String country, String phone, String city) {
        String id = client(name, category, country, phone, city);
        // Primeiro contato direto no banco: a janela de horário de cada país não é o assunto aqui.
        // Pela fila ele só sai para número com WhatsApp (o "11 2345-6789" de Buenos Aires parece fixo).
        jdbc.update("""
                insert into contact_attempt (client_id, kind, first_contact_mode, phone_e164, locale, message_rendered, sent_at)
                select id, 'AMOSTRA', 'IMAGEM', phone_e164, locale, 'Olá', ? from client where id = ?::uuid""",
                java.sql.Timestamp.from(clock.instant()), id);
        jdbc.update("update client set status = 'ENVIADO', whatsapp_enabled = true where id = ?::uuid", id);
        return id;
    }

    private String answered(String name, String category, String country, String phone, String city) {
        String id = contacted(name, category, country, phone, city);
        assertThat(api.post("/api/clients/" + id + "/responded", "").statusCode()).isEqualTo(201);
        return id;
    }

    private String barber() {
        return answered("Barbearia do Zé", "Barbearia", "BR", "(44) 99999-0001", "Maringá");
    }

    private HttpResponse<String> send(String id, String json) {
        return api.post("/api/clients/" + id + "/proposals", json);
    }

    private static String textParam(String url) {
        String query = URI.create(url).getRawQuery();
        for (String part : query.split("&")) {
            if (part.startsWith("text=")) {
                return URLDecoder.decode(part.substring(5), StandardCharsets.UTF_8);
            }
        }
        return "";
    }

    // ── Opções ────────────────────────────────────────────────────────────────

    @Test
    void opcoesTrazemOsNiveisComPrecoDoPaisEOSugeridoPelaCategoria() {
        String options = api.get("/api/clients/" + barber() + "/proposal").body();

        assertThat((String) JsonPath.read(options, "$.currency")).isEqualTo("BRL");
        assertThat((String) JsonPath.read(options, "$.countryName")).isEqualTo("Brasil");
        assertThat((Boolean) JsonPath.read(options, "$.hasPriceTable")).isTrue();
        assertThat((Integer) JsonPath.read(options, "$.suggestedTier")).isEqualTo(3);
        assertThat((String) JsonPath.read(options, "$.suggestionReason")).isNotBlank();
        assertThat((List<Integer>) JsonPath.read(options, "$.tiers[*].number")).containsExactly(1, 2, 3, 4, 5);
        assertThat((Integer) JsonPath.read(options, "$.tiers[2].price.setupMin")).isEqualTo(1590);
        assertThat((Object) JsonPath.read(options, "$.last")).isNull();
        assertThat((List<?>) JsonPath.read(options, "$.blockers")).isEmpty();
    }

    @Test
    void paisSemTabelaPropoeValoresDigitadosNaMoedaDoPais() {
        String id = answered("Peluquería Sol", "Peluquería", "ES", "612 345 678", "Madrid");

        String options = api.get("/api/clients/" + id + "/proposal").body();
        HttpResponse<String> sent = send(id, "{\"tier\":1,\"setup\":350,\"monthly\":35}");

        assertThat((Boolean) JsonPath.read(options, "$.hasPriceTable")).isFalse();
        assertThat((String) JsonPath.read(options, "$.currency")).isEqualTo("EUR");
        assertThat((Object) JsonPath.read(options, "$.tiers[0].price")).isNull();
        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(201);
        assertThat((String) JsonPath.read(sent.body(), "$.message")).contains("350 €").contains("35 €");
    }

    // ── Envio ─────────────────────────────────────────────────────────────────

    @Test
    void propostaSaiComNivelItensEValoresEFicaGuardadaParaOFechamento() {
        String id = barber();

        HttpResponse<String> preview = api.post("/api/clients/" + id + "/proposal/preview",
                "{\"tier\":3,\"setup\":1590,\"monthly\":152.5}");
        HttpResponse<String> sent = send(id, "{\"tier\":3,\"setup\":1590,\"monthly\":152.5}");

        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(201);
        String message = JsonPath.read(sent.body(), "$.message");
        assertThat(message).isEqualTo("""
                Segue a proposta para Barbearia do Zé:

                *Site com Agenda e Painel*
                • Tudo do Site Vitrine
                • Agendamento de horários pelo site
                • Painel com senha para vocês mesmos editarem serviços e preços
                • Cadastro de clientes

                Criação (pagamento único): R$ 1.590
                Mensalidade (hospedagem e manutenção): R$ 152,50

                Se quiserem ajustar alguma coisa, é só me falar. Podemos seguir?""");
        assertThat((String) JsonPath.read(preview.body(), "$.message")).isEqualTo(message);
        String url = JsonPath.read(sent.body(), "$.url");
        assertThat(url).startsWith("https://web.whatsapp.com/send?phone=5544999990001");
        assertThat(textParam(url)).isEqualTo(message);
        assertThat((String) JsonPath.read(sent.body(), "$.kind")).isEqualTo("PROPOSTA");

        String last = api.get("/api/clients/" + id + "/proposal").body();
        assertThat((Integer) JsonPath.read(last, "$.last.tier")).isEqualTo(3);
        assertThat((Double) JsonPath.read(last, "$.last.monthly")).isEqualTo(152.5);
        assertThat((String) JsonPath.read(last, "$.last.currency")).isEqualTo("BRL");
        // Proposta não muda o funil nem gasta o limite do dia.
        assertThat((String) JsonPath.read(api.get("/api/clients/" + id).body(), "$.status")).isEqualTo("RESPONDEU");
        assertThat((Integer) JsonPath.read(api.get("/api/queue/today").body(), "$.sentToday")).isEqualTo(1);
    }

    @Test
    void desfazerEm10sApagaAPropostaDoFechamento() {
        String id = barber();
        send(id, "{\"tier\":1,\"setup\":497,\"monthly\":69}");
        clock.advance(Duration.ofMinutes(1));
        String second = JsonPath.read(send(id, "{\"tier\":3,\"setup\":1590,\"monthly\":152}").body(), "$.contactId");

        assertThat(api.post("/api/contacts/" + second + "/undo", "").statusCode()).isEqualTo(200);

        assertThat((Integer) JsonPath.read(api.get("/api/clients/" + id + "/proposal").body(), "$.last.tier"))
                .as("volta a valer a anterior").isEqualTo(1);
        assertThat((String) JsonPath.read(api.get("/api/clients/" + id).body(), "$.status")).isEqualTo("RESPONDEU");
    }

    @Test
    void aMensagemSaiNoIdiomaENaMoedaDoCliente() {
        String pl = answered("Fryzjer Nowak", "Fryzjer", "PL", "512 345 678", "Kraków");
        String de = answered("Friseur Müller", "Friseur", "DE", "0151 23456789", "Berlin");
        String ar = answered("Barbería Sur", "Barbería", "AR", "11 2345-6789", "Buenos Aires");

        String polish = JsonPath.read(send(pl, "{\"tier\":1,\"setup\":990,\"monthly\":99}").body(), "$.message");
        String german = JsonPath.read(send(de, "{\"tier\":1,\"setup\":1245}").body(), "$.message");
        String spanish = JsonPath.read(send(ar, "{\"tier\":1,\"monthly\":20}").body(), "$.message");

        assertThat(polish).startsWith("Przesyłam propozycję — Fryzjer Nowak:").contains("990 zł");
        assertThat(german).startsWith("Hier ist mein Vorschlag für Friseur Müller:").contains("1.245 €")
                .as("sem mensalidade, a linha some").doesNotContain("Monatlich");
        assertThat(spanish).startsWith("Les envío la propuesta para Barbería Sur:")
                .as("na Argentina a tabela é em dólar").contains("US").doesNotContain("único");
        assertThat(List.of(polish, german, spanish)).allSatisfy(m -> assertThat(m).doesNotContain("{{", "{0}"));
    }

    // ── Quando pode ───────────────────────────────────────────────────────────

    @Test
    void soDepoisDoPrimeiroContatoEDaResposta() {
        String fresh = client("Barbearia Nova", "Barbearia", "BR", "(44) 99999-0002", "Maringá");
        String quiet = contacted("Barbearia Quieta", "Barbearia", "BR", "(44) 99999-0003", "Maringá");
        String json = "{\"tier\":1,\"setup\":497,\"monthly\":69}";

        HttpResponse<String> first = send(fresh, json);
        HttpResponse<String> waiting = send(quiet, json);
        String preview = api.post("/api/clients/" + quiet + "/proposal/preview", json).body();

        assertThat(first.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(first.body(), "$.detail")).contains("Fila do dia");
        assertThat(waiting.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(waiting.body(), "$.detail")).contains("ainda não respondeu");
        // A prévia mostra o texto mesmo assim, com o motivo.
        assertThat((String) JsonPath.read(preview, "$.message")).contains("R$ 497");
        assertThat((List<?>) JsonPath.read(preview, "$.blockers")).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from contact_attempt where kind = 'PROPOSTA'", Integer.class))
                .isZero();
    }

    @Test
    void recusouENaoContatarImpedemEQuemFechouPodeReceberOProximoNivel() {
        String refused = barber();
        String blocked = answered("Salão Dois", "Salão de beleza", "BR", "(44) 99999-0004", "Maringá");
        String closed = answered("Salão Três", "Salão de beleza", "BR", "(44) 99999-0005", "Maringá");
        api.put("/api/clients/" + refused + "/outcome", "{\"result\":\"RECUSOU\",\"refusalReason\":\"PRECO\"}");
        api.post("/api/do-not-contact", "{\"phone\":\"+55 44 99999-0004\"}");
        api.put("/api/clients/" + closed + "/outcome", "{\"result\":\"FECHADO\",\"dealValue\":497}");
        String json = "{\"tier\":3,\"setup\":1590,\"monthly\":152}";

        HttpResponse<String> toRefused = send(refused, json);
        HttpResponse<String> toBlocked = send(blocked, json);

        assertThat((String) JsonPath.read(toRefused.body(), "$.detail")).contains("recusou");
        assertThat((String) JsonPath.read(toBlocked.body(), "$.detail")).contains("não contatar");
        assertThat(send(closed, json).statusCode()).isEqualTo(201);
    }

    @Test
    void nivelEValoresSaoConferidos() {
        String id = barber();

        HttpResponse<String> noTier = send(id, "{\"setup\":100}");
        HttpResponse<String> wrong = send(id, "{\"tier\":6,\"setup\":-1,\"monthly\":10}");
        HttpResponse<String> free = send(id, "{\"tier\":1,\"setup\":0}");

        assertThat((Map<String, String>) JsonPath.read(noTier.body(), "$.errors")).containsOnlyKeys("tier");
        assertThat((Map<String, String>) JsonPath.read(wrong.body(), "$.errors")).containsOnlyKeys("tier", "setup");
        assertThat((String) JsonPath.read(free.body(), "$.errors.setup")).contains("a mensalidade ou as duas");
        assertThat(api.get("/api/clients/" + UUID.randomUUID() + "/proposal").statusCode()).isEqualTo(404);
    }

    // ── Template ──────────────────────────────────────────────────────────────

    @Test
    void variaveisDaPropostaSoValemNaProposta() {
        String body = "{{pacote}}\\n{{itens}}\\n{{valores}}";
        HttpResponse<String> first = api.post("/api/message-templates", """
                {"locale":"it","purpose":"AMOSTRA","name":"Teste","body":"%s","isDefault":false}""".formatted(body));
        HttpResponse<String> withLink = api.post("/api/message-templates", """
                {"locale":"it","purpose":"PROPOSTA","name":"Teste","body":"%s {{link}}","isDefault":false}""".formatted(body));
        HttpResponse<String> ok = api.post("/api/message-templates", """
                {"locale":"it","purpose":"PROPOSTA","name":"Teste","body":"%s","isDefault":false}""".formatted(body));
        String preview = api.post("/api/message-templates/preview",
                "{\"purpose\":\"PROPOSTA\",\"body\":\"" + body + "\"}").body();
        try {
            assertThat((String) JsonPath.read(first.body(), "$.errors.body")).contains("{{pacote}}");
            assertThat((String) JsonPath.read(withLink.body(), "$.errors.body")).contains("{{link}}");
            assertThat(ok.statusCode()).as(ok.body()).isEqualTo(201);
            assertThat((String) JsonPath.read(preview, "$.text")).startsWith("Site Vitrine\n• Site feito");
            assertThat((List<?>) JsonPath.read(preview, "$.unknownVariables")).isEmpty();
            assertThat((List<String>) JsonPath.read(preview, "$.variables")).contains("valores").doesNotContain("link");
        } finally {
            jdbc.update("delete from message_template where name = 'Teste' and locale = 'it'");
        }
    }

    @Test
    void propostaNaoSaiPelaConversaNemPeloEnvioComum() {
        String id = barber();
        String template = jdbc.queryForObject("select id::text from message_template "
                + "where locale = 'pt-BR' and purpose = 'PROPOSTA'", String.class);

        HttpResponse<String> conversation = api.post("/api/clients/" + id + "/contacts",
                "{\"kind\":\"TEXTO\",\"templateId\":\"" + template + "\"}");
        HttpResponse<String> direct = api.post("/api/clients/" + id + "/contacts", "{\"kind\":\"PROPOSTA\"}");

        assertThat(conversation.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(conversation.body(), "$.detail")).contains("painel Proposta");
        assertThat(direct.statusCode()).isEqualTo(400);
    }
}
