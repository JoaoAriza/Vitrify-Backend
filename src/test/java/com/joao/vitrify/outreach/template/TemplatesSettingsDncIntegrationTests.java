package com.joao.vitrify.outreach.template;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Configurações (§4.8): remetente e limites, templates com prévia, lista "não contatar". */
class TemplatesSettingsDncIntegrationTests extends LoggedInIntegrationTest {

    @BeforeEach
    void reset() {
        jdbc.update("delete from do_not_contact");
        jdbc.update("update app_settings set sender_name = 'João', sender_company = 'Vitrify Sites'");
    }

    /** Os templates do seed são usados por outras classes de teste: volta tudo como estava. */
    @AfterEach
    void restoreSeedTemplates() {
        jdbc.update("delete from message_template where name like 'Teste%'");
        jdbc.update("update message_template set is_default = true where name in ('Primeiro contato', 'Envio do vídeo', "
                + "'Benefícios após a imagem', 'Benefícios após o vídeo')");
        jdbc.update("update app_settings set daily_send_cap = 20, min_send_interval_s = 180");
    }

    // ── Configurações ─────────────────────────────────────────────────────────

    @Test
    void salvaRemetenteELimitesEmMinutos() {
        HttpResponse<String> response = api.put("/api/settings", """
                {"senderName":"Maria","senderCompany":"Sites da Maria","dailySendCap":30,"minSendIntervalMinutes":5}""");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.senderName")).isEqualTo("Maria");
        assertThat((Integer) JsonPath.read(response.body(), "$.dailySendCap")).isEqualTo(30);
        assertThat((Integer) JsonPath.read(response.body(), "$.minSendIntervalMinutes")).isEqualTo(5);
        assertThat((Integer) JsonPath.read(response.body(), "$.hardDailyCap")).isEqualTo(50);
        assertThat(jdbc.queryForObject("select min_send_interval_s from app_settings", Integer.class)).isEqualTo(300);
    }

    @Test
    void limiteAcimaDoTetoDoCodigoEhRecusado() {
        HttpResponse<String> response = api.put("/api/settings",
                "{\"senderName\":\"Maria\",\"dailySendCap\":51,\"minSendIntervalMinutes\":3}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.errors.dailySendCap")).contains("50");
    }

    @Test
    void limitePorHoraSalvaZeroEhSemLimiteETelaAntigaNaoMexe() {
        String body = "{\"senderName\":\"Maria\",\"dailySendCap\":20,\"minSendIntervalMinutes\":3%s}";
        assertThat((Integer) JsonPath.read(api.get("/api/settings").body(), "$.hourlySendCap")).isEqualTo(5);

        String eight = api.put("/api/settings", body.formatted(",\"hourlySendCap\":8")).body();
        String untouched = api.put("/api/settings", body.formatted("")).body();
        String none = api.put("/api/settings", body.formatted(",\"hourlySendCap\":0")).body();

        assertThat((Integer) JsonPath.read(eight, "$.hourlySendCap")).isEqualTo(8);
        assertThat((Integer) JsonPath.read(untouched, "$.hourlySendCap")).isEqualTo(8);
        assertThat((Integer) JsonPath.read(none, "$.hourlySendCap")).isZero();
        for (String invalid : List.of("-1", "51")) {
            HttpResponse<String> response = api.put("/api/settings", body.formatted(",\"hourlySendCap\":" + invalid));
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat((String) JsonPath.read(response.body(), "$.errors.hourlySendCap")).isNotBlank();
        }
    }

    // ── Templates ─────────────────────────────────────────────────────────────

    @Test
    void listaOsTemplatesDoSeedComUmPadraoPorIdiomaEFinalidade() {
        String list = api.get("/api/message-templates").body();

        for (String purpose : List.of("AMOSTRA", "CONVITE", "AMOSTRA_VIDEO", "SITE_FORA_DO_AR", "SEM_HORARIO",
                "VIDEO", "BENEFICIOS_AMOSTRA", "BENEFICIOS_VIDEO", "PROPOSTA")) {
            assertThat((List<String>) JsonPath.read(list,
                    "$[?(@.isDefault == true && @.purpose == '" + purpose + "')].locale"))
                    .as(purpose)
                    .containsExactlyInAnyOrder("pt-BR", "pt-PT", "es", "en", "fr", "de", "it", "pl");
        }
    }

    @Test
    void fraseDeBeneficiosEhUmaFinalidadePropriaComPadraoSeparado() {
        HttpResponse<String> created = api.post("/api/message-templates", """
                {"locale":"it","purpose":"BENEFICIOS_VIDEO","name":"Teste benefici","body":"Il sito porta a {{estabelecimento}}…","isDefault":true}""");

        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        assertThat((String) JsonPath.read(created.body(), "$.purpose")).isEqualTo("BENEFICIOS_VIDEO");
        String list = api.get("/api/message-templates").body();
        // Trocou só o padrão de benefícios após o vídeo; o de depois da imagem e o do vídeo continuam.
        assertThat((List<String>) JsonPath.read(list,
                "$[?(@.locale == 'it' && @.purpose == 'BENEFICIOS_VIDEO' && @.isDefault == true)].name"))
                .containsExactly("Teste benefici");
        assertThat((List<String>) JsonPath.read(list,
                "$[?(@.locale == 'it' && @.purpose == 'BENEFICIOS_AMOSTRA' && @.isDefault == true)].name"))
                .containsExactly("Benefícios após a imagem");
        assertThat((List<String>) JsonPath.read(list,
                "$[?(@.locale == 'it' && @.purpose == 'VIDEO' && @.isDefault == true)].name"))
                .containsExactly("Envio do vídeo");
    }

    @Test
    void variavelDesconhecidaImpedeSalvar() {
        HttpResponse<String> response = api.post("/api/message-templates", """
                {"locale":"it","purpose":"AMOSTRA","name":"Teste ruim","body":"Ciao {{nome}}!","isDefault":false}""");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.errors.body"))
                .contains("{{nome}}").contains("{{estabelecimento}}");
    }

    @Test
    void novoPadraoTiraOPadraoAnteriorDoMesmoIdioma() {
        HttpResponse<String> created = api.post("/api/message-templates", """
                {"locale":"it","purpose":"AMOSTRA","name":"Teste curto","body":"Ciao {{estabelecimento}}, sono {{meuNome}}.","isDefault":true}""");

        assertThat(created.statusCode()).isEqualTo(201);
        assertThat((Boolean) JsonPath.read(created.body(), "$.isDefault")).isTrue();
        List<String> itDefaults = JsonPath.read(api.get("/api/message-templates").body(),
                "$[?(@.locale == 'it' && @.purpose == 'AMOSTRA' && @.isDefault == true)].name");
        assertThat(itDefaults).containsExactly("Teste curto");
    }

    @Test
    void padraoNaoPodeSerExcluidoNemDesmarcado() {
        String seedIt = JsonPath.<List<String>>read(api.get("/api/message-templates").body(),
                "$[?(@.locale == 'it' && @.purpose == 'AMOSTRA' && @.isDefault == true)].id").getFirst();

        assertThat(api.delete("/api/message-templates/" + seedIt).statusCode()).isEqualTo(409);
        HttpResponse<String> unset = api.put("/api/message-templates/" + seedIt, """
                {"locale":"it","purpose":"AMOSTRA","name":"Primeiro contato","body":"Ciao!","isDefault":false}""");
        assertThat(unset.statusCode()).isEqualTo(409);
    }

    @Test
    void naoPadraoPodeSerEditadoEExcluido() {
        String id = JsonPath.read(api.post("/api/message-templates", """
                {"locale":"it","purpose":"AMOSTRA","name":"Teste alternativo","body":"Salve {{estabelecimento}}","isDefault":false}""")
                .body(), "$.id");

        HttpResponse<String> updated = api.put("/api/message-templates/" + id, """
                {"locale":"it","purpose":"AMOSTRA","name":"Teste alternativo 2","body":"Salve {{cidade}}","isDefault":false}""");

        assertThat((String) JsonPath.read(updated.body(), "$.name")).isEqualTo("Teste alternativo 2");
        assertThat(api.delete("/api/message-templates/" + id).statusCode()).isEqualTo(204);
    }

    @Test
    void previaUsaValoresDeExemploEOsDadosDoRemetente() {
        HttpResponse<String> response = api.post("/api/message-templates/preview",
                "{\"body\":\"Oi {{estabelecimento}} de {{cidade}}! {{meuNome}} ({{minhaEmpresa}}) {{link}} {{xpto}}\"}");

        assertThat((String) JsonPath.read(response.body(), "$.text"))
                .isEqualTo("Oi Padaria da Vila de Maringá! João (Vitrify Sites) {{xpto}}");
        assertThat((List<String>) JsonPath.read(response.body(), "$.unknownVariables")).containsExactly("xpto");
    }

    // ── Não contatar ──────────────────────────────────────────────────────────

    @Test
    void adicionaTelefoneNormalizadoSemDuplicarERemove() {
        HttpResponse<String> first = api.post("/api/do-not-contact",
                "{\"phone\":\"(44) 99999-8888\",\"countryCode\":\"BR\",\"reason\":\"Pediu para não receber\"}");
        api.post("/api/do-not-contact", "{\"phone\":\"+55 44 99999-8888\"}");

        assertThat(first.statusCode()).isEqualTo(201);
        String list = api.get("/api/do-not-contact").body();
        assertThat((List<String>) JsonPath.read(list, "$[*].phoneE164")).containsExactly("+5544999998888");
        assertThat((List<String>) JsonPath.read(list, "$[*].phoneInternational")).containsExactly("+55 44 99999-8888");

        String id = JsonPath.<List<String>>read(list, "$[*].id").getFirst();
        assertThat(api.delete("/api/do-not-contact/" + id).statusCode()).isEqualTo(204);
        assertThat((List<?>) JsonPath.read(api.get("/api/do-not-contact").body(), "$")).isEmpty();
    }

    @Test
    void telefoneInvalidoNaListaEh400() {
        HttpResponse<String> response = api.post("/api/do-not-contact", "{\"phone\":\"123\",\"countryCode\":\"BR\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.errors.phone")).contains("Telefone inválido");
    }
}
