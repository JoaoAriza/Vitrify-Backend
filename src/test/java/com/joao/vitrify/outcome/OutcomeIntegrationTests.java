package com.joao.vitrify.outcome;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.showcase.ShowcaseService;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Fase 6 (HANDOFF §10): "Timeline completa; status muda sozinho após N dias; vídeo liberado
 * só após aceite" — mais o registro de resultado (§4.6) e o painel "Vídeos a enviar" (§4.9).
 */
class OutcomeIntegrationTests extends LoggedInIntegrationTest {

    /** Quarta-feira, 10:00 em São Paulo: janela do cliente aberta para o primeiro contato. */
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

    private String client(String name, String country, String phone, String city) {
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"%s","category":"Padaria","countryCode":"%s","city":"%s","phone":"%s",
                 "theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}"""
                .formatted(name, country, city, phone));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String id = JsonPath.read(created.body(), "$.id");
        showcases.createVersion(UUID.fromString(id));
        // Os dois gravam a hora real do computador: sem isto, depois de WED_10H eles ficariam no
        // futuro do relógio do teste, e a linha do tempo sairia fora de ordem.
        jdbc.update("update client set created_at = ? where id = ?::uuid",
                Timestamp.from(clock.instant().minus(Duration.ofMinutes(2))), id);
        jdbc.update("update showcase set created_at = ? where client_id = ?::uuid",
                Timestamp.from(clock.instant().minus(Duration.ofMinutes(1))), id);
        return id;
    }

    /** Cliente que já recebeu o primeiro contato (pela Fila do dia, como no app). */
    private String contacted(String name, String phone) {
        String id = client(name, "BR", phone, "Maringá");
        String itemId = JsonPath.read(api.post("/api/queue/pin/" + id, "").body(), "$.id");
        HttpResponse<String> opened = api.post("/api/queue/items/" + itemId + "/open", "");
        assertThat(opened.statusCode()).as(opened.body()).isEqualTo(200);
        return id;
    }

    private HttpResponse<String> outcome(String clientId, String json) {
        return api.put("/api/clients/" + clientId + "/outcome", json);
    }

    private String status(String clientId) {
        return JsonPath.read(api.get("/api/clients/" + clientId).body(), "$.status");
    }

    /** "Gerar vídeo" num dos modelos: em produção a fila gera; aqui ele fica PENDENTE. */
    private void chooseVideo(String clientId) {
        String showcaseId = jdbc.queryForObject("select id::text from showcase where client_id = ?::uuid "
                + "and template_code = 'moderno'", String.class, clientId);
        HttpResponse<String> response = api.post("/api/showcases/" + showcaseId + "/video", "");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
    }

    private void videoReady(String clientId) {
        jdbc.update("update showcase set video_status = 'PRONTO', video_send_path = 'videos/x/v1/envio.mp4' "
                + "where client_id = ?::uuid and video_status is not null", clientId);
    }

    // ── Resultado ─────────────────────────────────────────────────────────────

    @Test
    void resultadoSoDepoisDoPrimeiroContato() {
        String id = client("Padaria A", "BR", "(44) 99999-0001", "Maringá");

        HttpResponse<String> response = outcome(id, "{\"result\":\"AMOSTRA_ACEITA\"}");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).contains("depois do primeiro contato");
    }

    @Test
    void amostraAceitaAndaOFunilEGuardaOModeloEscolhido() {
        String id = contacted("Padaria A", "(44) 99999-0001");

        HttpResponse<String> response = outcome(id, "{\"result\":\"AMOSTRA_ACEITA\",\"chosenTemplate\":\"moderno\"}");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.chosenTemplate")).isEqualTo("moderno");
        assertThat(status(id)).isEqualTo("AMOSTRA_ACEITA");
    }

    @Test
    void recusaExigeMotivoEOutroExigeDescricao() {
        String id = contacted("Padaria A", "(44) 99999-0001");

        HttpResponse<String> noReason = outcome(id, "{\"result\":\"RECUSOU\"}");
        HttpResponse<String> otherWithoutNote = outcome(id, "{\"result\":\"RECUSOU\",\"refusalReason\":\"OUTRO\"}");
        HttpResponse<String> ok = outcome(id, """
                {"result":"RECUSOU","refusalReason":"OUTRO","refusalNote":"Vai fechar a loja"}""");

        assertThat(noReason.statusCode()).isEqualTo(400);
        assertThat((Map<String, String>) JsonPath.read(noReason.body(), "$.errors")).containsKey("refusalReason");
        assertThat((Map<String, String>) JsonPath.read(otherWithoutNote.body(), "$.errors")).containsKey("refusalNote");
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(status(id)).isEqualTo("RECUSOU");
    }

    @Test
    void bloqueouComNaoContatarVaiParaALista() {
        String id = contacted("Padaria A", "(44) 99999-0001");

        outcome(id, """
                {"result":"RECUSOU","refusalReason":"BLOQUEOU_OU_DENUNCIOU","addToDoNotContact":true}""");

        assertThat((Boolean) JsonPath.read(api.get("/api/clients/" + id).body(), "$.doNotContact")).isTrue();
        assertThat(jdbc.queryForObject("select reason from do_not_contact", String.class))
                .isEqualTo("Recusou: bloqueou ou denunciou");
    }

    @Test
    void fechouComValorNaMoedaDoPaisOuNaEscolhida() {
        String br = contacted("Padaria A", "(44) 99999-0001");
        String other = contacted("Padaria B", "(44) 99999-0002");

        HttpResponse<String> brl = outcome(br, """
                {"result":"FECHADO","dealValue":1500,"chosenTemplate":"classico","notes":"Pagou metade"}""");
        HttpResponse<String> eur = outcome(other, "{\"result\":\"FECHADO\",\"dealValue\":800.5,\"currency\":\"eur\"}");
        HttpResponse<String> invalid = outcome(other, "{\"result\":\"FECHADO\",\"dealValue\":-1,\"currency\":\"XYZ\"}");

        assertThat((String) JsonPath.read(brl.body(), "$.currency")).isEqualTo("BRL");
        assertThat((Double) JsonPath.read(brl.body(), "$.dealValue")).isEqualTo(1500.0);
        assertThat((String) JsonPath.read(eur.body(), "$.currency")).isEqualTo("EUR");
        assertThat(status(br)).isEqualTo("FECHADO");
        assertThat((Map<String, String>) JsonPath.read(invalid.body(), "$.errors")).containsKeys("dealValue", "currency");
    }

    @Test
    void fechouGuardaONivelEAMensalidade() {
        String id = contacted("Padaria A", "(44) 99999-0001");

        HttpResponse<String> full = outcome(id, """
                {"result":"FECHADO","dealValue":1590,"tier":3,"monthlyValue":152.5}""");
        HttpResponse<String> onlyMonthly = outcome(id, "{\"result\":\"FECHADO\",\"monthlyValue\":69}");
        HttpResponse<String> nothing = outcome(id, "{\"result\":\"FECHADO\"}");
        HttpResponse<String> accepted = outcome(id, "{\"result\":\"AMOSTRA_ACEITA\",\"tier\":3,\"monthlyValue\":10}");
        HttpResponse<String> invalid = outcome(id, "{\"result\":\"FECHADO\",\"tier\":6,\"monthlyValue\":-1}");

        assertThat(full.statusCode()).as(full.body()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(full.body(), "$.tier")).isEqualTo(3);
        assertThat((Double) JsonPath.read(full.body(), "$.monthlyValue")).isEqualTo(152.5);
        assertThat((String) JsonPath.read(onlyMonthly.body(), "$.currency"))
                .as("a moeda vale para os dois valores").isEqualTo("BRL");
        assertThat((Object) JsonPath.read(nothing.body(), "$.currency")).isNull();
        assertThat((Object) JsonPath.read(accepted.body(), "$.tier")).as("só no fechamento").isNull();
        assertThat((Map<String, String>) JsonPath.read(invalid.body(), "$.errors"))
                .containsOnlyKeys("tier", "monthlyValue");
    }

    @Test
    void semRespostaManualEDataNoFuturoNaoValem() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        clock.advance(Duration.ofDays(1));

        HttpResponse<String> manual = outcome(id, "{\"result\":\"SEM_RESPOSTA\"}");
        HttpResponse<String> future = outcome(id, "{\"result\":\"AMOSTRA_ACEITA\",\"decidedOn\":\"2026-12-04\"}");
        HttpResponse<String> yesterday = outcome(id, "{\"result\":\"AMOSTRA_ACEITA\",\"decidedOn\":\"2026-12-02\"}");

        assertThat((String) JsonPath.read(manual.body(), "$.errors.result")).contains("automático");
        assertThat((String) JsonPath.read(future.body(), "$.errors.decidedOn")).contains("futuro");
        assertThat((String) JsonPath.read(yesterday.body(), "$.decidedAt")).isEqualTo("2026-12-02T15:00:00Z");
    }

    @Test
    void recusasRegistradasContamNoFreioDaFila() {
        jdbc.update("update app_settings set daily_send_cap = 4");
        String a = contacted("Padaria A", "(44) 99999-0001");
        String b = contacted("Padaria B", "(44) 99999-0002");

        outcome(a, "{\"result\":\"RECUSOU\",\"refusalReason\":\"BLOQUEOU_OU_DENUNCIOU\"}");
        outcome(b, "{\"result\":\"RECUSOU\",\"refusalReason\":\"BLOQUEOU_OU_DENUNCIOU\"}");

        String queue = api.get("/api/queue/today").body();
        assertThat((Boolean) JsonPath.read(queue, "$.brakeActive")).isTrue();
        assertThat((Integer) JsonPath.read(queue, "$.dailyCap")).isEqualTo(2);
    }

    @Test
    void noFreioCadaClienteContaUmaVezPeloUltimoResultado() {
        // O caso real: clicar errado e corrigir contou 3 respostas de um cliente só, e o limite caiu pela metade.
        jdbc.update("update app_settings set daily_send_cap = 10, brake_refusal_pct = 30");
        String notInterested = "{\"result\":\"RECUSOU\",\"refusalReason\":\"SEM_INTERESSE\"}";
        String other = "{\"result\":\"RECUSOU\",\"refusalReason\":\"OUTRO\",\"refusalNote\":\"Sem WhatsApp\"}";
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            ids.add(contacted("Padaria " + i, "(44) 99999-000" + i));
        }
        outcome(ids.get(0), notInterested);
        clock.advance(Duration.ofSeconds(3));
        outcome(ids.get(0), "{\"result\":\"AMOSTRA_ACEITA\"}");
        clock.advance(Duration.ofSeconds(20));
        outcome(ids.get(0), notInterested);
        outcome(ids.get(1), other);
        outcome(ids.get(2), other);
        assertThat(brakeActive()).as("3 clientes responderam: menos que o mínimo de 5").isFalse();

        outcome(ids.get(3), notInterested);
        outcome(ids.get(4), other);
        assertThat(brakeActive()).as("2 de 5 sem interesse").isTrue();

        clock.advance(Duration.ofSeconds(5));
        outcome(ids.get(3), "{\"result\":\"AMOSTRA_ACEITA\"}");
        assertThat(brakeActive()).as("corrigido: 1 de 5").isFalse();
    }

    @Test
    void whatsAppNaoDisponivelMarcaOTelefoneENaoContaComoRespostaNoFreio() {
        // O caso real: números sem WhatsApp registrados como "Recusou: outro" contavam como resposta.
        jdbc.update("update app_settings set daily_send_cap = 10, brake_refusal_pct = 30");
        String notInterested = "{\"result\":\"RECUSOU\",\"refusalReason\":\"SEM_INTERESSE\"}";
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            ids.add(contacted("Padaria " + i, "(44) 99999-000" + i));
        }
        outcome(ids.get(0), notInterested);
        outcome(ids.get(1), notInterested);
        for (String id : ids.subList(2, 5)) {
            HttpResponse<String> response = outcome(id, "{\"result\":\"SEM_WHATSAPP\",\"refusalReason\":\"OUTRO\"}");
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            assertThat((Object) JsonPath.read(response.body(), "$.refusalReason")).isNull();
        }

        assertThat(brakeActive()).as("só 2 responderam: menos que o mínimo de 5").isFalse();
        String id = ids.get(2);
        assertThat(status(id)).isEqualTo("SEM_WHATSAPP");
        assertThat((Boolean) JsonPath.read(api.get("/api/clients/" + id).body(), "$.whatsappEnabled")).isFalse();
        String timeline = api.get("/api/clients/" + id + "/timeline").body();
        assertThat((List<String>) JsonPath.read(timeline, "$.events[*].title")).contains("WhatsApp não disponível");
        assertThat((Object) JsonPath.read(timeline, "$.noResponseAt")).as("não espera resposta").isNull();
        HttpResponse<String> conversation = api.post("/api/clients/" + id + "/contacts", "{\"kind\":\"TEXTO\"}");
        assertThat(conversation.statusCode()).isEqualTo(409);
        assertThat(conversation.body()).contains("marcado sem WhatsApp");
    }

    private boolean brakeActive() {
        return JsonPath.read(api.get("/api/queue/today").body(), "$.brakeActive");
    }

    // ── Respondeu e "sem resposta" automático ─────────────────────────────────

    @Test
    void respondeuAndaOFunil() {
        String id = contacted("Padaria A", "(44) 99999-0001");

        HttpResponse<String> response = api.post("/api/clients/" + id + "/responded",
                "{\"note\":\"Pediu o preço\"}");

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(status(id)).isEqualTo("RESPONDEU");
    }

    @Test
    void statusViraSemRespostaSozinhoDepoisDeNDiasSemAtualizacao() {
        String quiet = contacted("Padaria Quieta", "(44) 99999-0001");
        String answered = contacted("Padaria Respondeu", "(44) 99999-0002");

        clock.advance(Duration.ofDays(5));
        api.post("/api/clients/" + answered + "/responded", "");
        clock.advance(Duration.ofDays(2).plusHours(1)); // 7 dias e 1 h depois do envio
        int changed = noResponseJob.run();

        assertThat(changed).isEqualTo(1);
        assertThat(status(quiet)).isEqualTo("SEM_RESPOSTA");
        assertThat(status(answered)).as("respondeu há 2 dias: o relógio zerou").isEqualTo("RESPONDEU");
        assertThat(jdbc.queryForObject("select notes from outcome where client_id = ?::uuid", String.class, quiet))
                .isEqualTo("Automático: 7 dias sem atualização depois do contato.");
        // Depois do "sem resposta", se o cliente aparecer, o funil volta para "respondeu".
        api.post("/api/clients/" + quiet + "/responded", "");
        assertThat(status(quiet)).isEqualTo("RESPONDEU");
    }

    @Test
    void comoOAgendadorChamaOStatusTambemMuda() {
        // O @Scheduled chama scheduled() → run() na mesma classe: a transação precisa valer ali.
        String id = contacted("Padaria A", "(44) 99999-0001");
        clock.advance(Duration.ofDays(8));

        noResponseJob.scheduled();

        assertThat(status(id)).isEqualTo("SEM_RESPOSTA");
    }

    @Test
    void diasParaSemRespostaVemDasConfiguracoes() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        HttpResponse<String> saved = api.put("/api/settings", """
                {"senderName":"João","dailySendCap":20,"minSendIntervalMinutes":0,"noResponseDays":3}""");
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(saved.body(), "$.noResponseDays")).isEqualTo(3);

        clock.advance(Duration.ofDays(2));
        assertThat(noResponseJob.run()).isZero();
        assertThat((String) JsonPath.read(api.get("/api/clients/" + id + "/timeline").body(), "$.noResponseAt"))
                .isEqualTo("2026-12-05T13:00:00Z");
        clock.advance(Duration.ofDays(1).plusMinutes(1));
        assertThat(noResponseJob.run()).isEqualTo(1);
    }

    // ── Vídeo só depois do aceite ─────────────────────────────────────────────

    @Test
    void videoSoDepoisDoAceiteSoProntoEForaDoLimite() {
        jdbc.update("update app_settings set daily_send_cap = 1");
        String id = contacted("Padaria da Vila", "(44) 99999-0001");

        HttpResponse<String> beforeAccept = api.post("/api/clients/" + id + "/send-video", "");
        outcome(id, "{\"result\":\"AMOSTRA_ACEITA\"}");
        HttpResponse<String> noVideo = api.post("/api/clients/" + id + "/send-video", "");
        List<Map<String, Object>> pendingNoVideo = JsonPath.read(api.get("/api/videos/pending").body(), "$");
        chooseVideo(id);
        HttpResponse<String> notReady = api.post("/api/clients/" + id + "/send-video", "");
        List<Map<String, Object>> pendingBefore = JsonPath.read(api.get("/api/videos/pending").body(), "$");
        videoReady(id);
        HttpResponse<String> sent = api.post("/api/clients/" + id + "/send-video", "");

        assertThat(beforeAccept.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(beforeAccept.body(), "$.detail")).contains("aceitar a amostra");
        assertThat(noVideo.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(noVideo.body(), "$.detail")).contains("escolha o modelo");
        assertThat(pendingNoVideo).hasSize(1);
        assertThat(pendingNoVideo.getFirst()).containsEntry("ready", false).containsEntry("videoStatus", null);
        assertThat(notReady.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(notReady.body(), "$.detail")).contains("sendo gerado");
        assertThat(pendingBefore).hasSize(1);
        assertThat(pendingBefore.getFirst()).containsEntry("businessName", "Padaria da Vila")
                .containsEntry("ready", false).containsEntry("videoStatus", "PENDENTE");

        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(201);
        String url = JsonPath.read(sent.body(), "$.waUrl");
        String text = textParam(url);
        assertThat(text).startsWith("Oi! Como combinado, segue o vídeo da prévia do site de Padaria da Vila.");
        assertThat((String) JsonPath.read(sent.body(), "$.videoUrl")).endsWith("/video?variant=envio");
        assertThat(status(id)).isEqualTo("VIDEO_ENVIADO");
        assertThat((List<?>) JsonPath.read(api.get("/api/videos/pending").body(), "$")).isEmpty();
        // Limite 1 já usado pelo primeiro contato: o vídeo não conta.
        assertThat((Integer) JsonPath.read(api.get("/api/queue/today").body(), "$.sentToday")).isEqualTo(1);

        HttpResponse<String> undo = api.post("/api/contacts/" + JsonPath.read(sent.body(), "$.contactId") + "/undo", "");
        assertThat(undo.statusCode()).isEqualTo(200);
        assertThat(status(id)).isEqualTo("AMOSTRA_ACEITA");
    }

    @Test
    void versaoNovaSemVideoNaoOfereceOVideoDaVersaoAntiga() {
        String id = contacted("Padaria da Vila", "(44) 99999-0001");
        outcome(id, "{\"result\":\"AMOSTRA_ACEITA\"}");
        chooseVideo(id);
        videoReady(id);

        showcases.createVersion(UUID.fromString(id));

        List<Map<String, Object>> pending = JsonPath.read(api.get("/api/videos/pending").body(), "$");
        assertThat(pending).hasSize(1);
        assertThat(pending.getFirst()).containsEntry("ready", false).containsEntry("videoStatus", null);
        assertThat(api.post("/api/clients/" + id + "/send-video", "").statusCode()).isEqualTo(409);
    }

    @Test
    void quemRecebeuOVideoNoPrimeiroContatoNaoVoltaParaVideosAEnviar() {
        String withImage = contacted("Padaria da Vila", "(44) 99999-0001");
        jdbc.update("update app_settings set first_contact_mode = 'VIDEO'");
        String withVideo = client("Padaria Nova", "BR", "(44) 99999-0002", "Maringá");
        String itemId = JsonPath.read(api.post("/api/queue/pin/" + withVideo, "").body(), "$.id");
        videoReady(withVideo);
        HttpResponse<String> opened = api.post("/api/queue/items/" + itemId + "/open", "");
        assertThat(opened.statusCode()).as(opened.body()).isEqualTo(200);

        outcome(withImage, "{\"result\":\"AMOSTRA_ACEITA\"}");
        outcome(withVideo, "{\"result\":\"AMOSTRA_ACEITA\"}");

        List<String> pending = JsonPath.read(api.get("/api/videos/pending").body(), "$[*].businessName");
        assertThat(pending).containsExactly("Padaria da Vila");
        assertThat(status(withVideo)).isEqualTo("AMOSTRA_ACEITA");
    }

    @Test
    void depoisDoVideoAFraseDeBeneficiosCompletaFicaProntaParaCopiar() {
        String id = contacted("Padaria da Vila", "(44) 99999-0001");
        outcome(id, "{\"result\":\"AMOSTRA_ACEITA\"}");
        chooseVideo(id);
        videoReady(id);

        String preview = api.get("/api/clients/" + id + "/contact-preview?kind=VIDEO").body();
        HttpResponse<String> sent = api.post("/api/clients/" + id + "/send-video", "");

        String followUp = JsonPath.read(preview, "$.followUp");
        assertThat(followUp).startsWith("O que o site traz para Padaria da Vila:")
                .contains("\n• Contato direto pelo WhatsApp com um clique, a qualquer hora")
                .endsWith("Posso seguir?");
        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(201);
        assertThat((String) JsonPath.read(sent.body(), "$.followUp")).isEqualTo(followUp);
        // O texto do link continua o curto do vídeo: a frase vai depois, em outra mensagem.
        String url = JsonPath.read(sent.body(), "$.waUrl");
        String text = textParam(url);
        assertThat(text).doesNotContain("O que o site traz");
        assertThat(jdbc.queryForObject("select follow_up_message from contact_attempt "
                + "where client_id = ?::uuid and kind = 'VIDEO'", String.class, id)).isEqualTo(followUp);
    }

    // ── Timeline ──────────────────────────────────────────────────────────────

    @Test
    void timelineMostraTudoDoCadastroAoResultado() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        clock.advance(Duration.ofHours(1));
        api.post("/api/clients/" + id + "/responded", "{\"note\":\"Gostou\"}");
        clock.advance(Duration.ofMinutes(5));
        api.post("/api/clients/" + id + "/notes", "{\"note\":\"Ligar sexta\"}");
        clock.advance(Duration.ofMinutes(5));
        outcome(id, "{\"result\":\"AMOSTRA_ACEITA\"}");
        chooseVideo(id);
        videoReady(id);
        clock.advance(Duration.ofMinutes(5));
        api.post("/api/clients/" + id + "/send-video", "");
        clock.advance(Duration.ofMinutes(5));
        outcome(id, "{\"result\":\"FECHADO\",\"dealValue\":1200}");

        String timeline = api.get("/api/clients/" + id + "/timeline").body();

        assertThat((String) JsonPath.read(timeline, "$.status")).isEqualTo("FECHADO");
        assertThat((List<String>) JsonPath.read(timeline, "$.events[*].type")).containsExactly(
                "RESULTADO", "CONTATO", "RESULTADO", "NOTA", "RESPOSTA", "CONTATO", "VITRINE", "CADASTRO");
        assertThat((List<String>) JsonPath.read(timeline, "$.events[*].title")).contains(
                "Fechou: R$ 1.200,00", "Vídeo enviado", "Amostra aceita", "Nota", "Cliente respondeu",
                "Primeiro contato enviado (amostra)", "Cadastro manual", "Vitrines geradas (v1)");
        assertThat((Object) JsonPath.read(timeline, "$.noResponseAt")).as("fechado não espera resposta").isNull();
    }

    @Test
    void timelineMostraAPropostaEONivelFechado() {
        String id = contacted("Padaria A", "(44) 99999-0001");
        clock.advance(Duration.ofHours(1));
        api.post("/api/clients/" + id + "/responded", "");
        clock.advance(Duration.ofMinutes(5));
        HttpResponse<String> proposal = api.post("/api/clients/" + id + "/proposals",
                "{\"tier\":1,\"setup\":497,\"monthly\":69}");
        clock.advance(Duration.ofMinutes(5));
        outcome(id, "{\"result\":\"FECHADO\",\"dealValue\":450,\"tier\":1,\"monthlyValue\":69,\"notes\":\"Pix\"}");

        String timeline = api.get("/api/clients/" + id + "/timeline").body();

        assertThat(proposal.statusCode()).as(proposal.body()).isEqualTo(201);
        assertThat((String) JsonPath.read(timeline, "$.events[0].title")).isEqualTo("Fechou: R$ 450,00 + R$ 69,00/mês");
        assertThat((String) JsonPath.read(timeline, "$.events[0].detail")).isEqualTo("Nível 1: Site Vitrine · Pix");
        assertThat((String) JsonPath.read(timeline, "$.events[1].title"))
                .isEqualTo("Proposta enviada: nível 1, R$ 497,00 + R$ 69,00/mês");
        assertThat((String) JsonPath.read(timeline, "$.events[1].detail")).startsWith("Segue a proposta para Padaria A");
    }

    /** O parâmetro "text" do link da conversa, decodificado. */
    private static String textParam(String url) {
        for (String param : URI.create(url).getRawQuery().split("&")) {
            if (param.startsWith("text=")) {
                return URLDecoder.decode(param.substring("text=".length()), StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("sem text= em " + url);
    }
}
