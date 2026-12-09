package com.joao.vitrify.showcase.video;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.ShowcaseService;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Limpeza dos vídeos (dez/2026): sai o vídeo de quem saiu do funil há mais de um dia, e o master dos
 * vídeos antigos. Os arquivos são escritos à mão (sem Chromium nem FFmpeg): o que se testa é quem
 * perde o quê, e o que a API mostra depois.
 */
class VideoCleanupIntegrationTests extends LoggedInIntegrationTest {

    @Autowired
    private ShowcaseService showcases;

    @Autowired
    private VideoCleanup cleanup;

    @Autowired
    private VideoQueue queue;

    @Autowired
    private Storage storage;

    private int phone;

    @BeforeEach
    void cleanClients() {
        // A limpeza olha o banco inteiro: só os clientes deste teste contam.
        jdbc.update("delete from client");
        jdbc.update("delete from do_not_contact");
    }

    /** Cliente com as 3 vitrines e o vídeo pronto no minimal, com os arquivos no disco. Devolve a vitrine. */
    private String clientWithVideo(String name, String status, boolean withMaster) {
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"%s","category":"Barbearia","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-%04d","theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}"""
                .formatted(name, ++phone));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String clientId = JsonPath.read(created.body(), "$.id");
        showcases.createVersion(UUID.fromString(clientId));
        String id = jdbc.queryForObject("select id::text from showcase where client_id = ?::uuid "
                + "and template_code = 'minimal'", String.class, clientId);
        String dir = dir(id);
        storage.write(dir + "/envio.mp4", new byte[] {1});
        storage.write(dir + "/poster.jpg", new byte[] {2});
        if (withMaster) {
            storage.write(dir + "/master.mp4", new byte[] {3});
        }
        jdbc.update("""
                        update showcase set video_status = 'PRONTO', video_attempts = 1, video_duration_ms = 9000,
                               video_send_path = ?, video_poster_path = ?, video_master_path = ?
                        where id = ?::uuid""",
                dir + "/envio.mp4", dir + "/poster.jpg", withMaster ? dir + "/master.mp4" : null, id);
        jdbc.update("update client set status = ? where id = ?::uuid", status, clientId);
        return id;
    }

    private String clientOf(String showcaseId) {
        return jdbc.queryForObject("select client_id::text from showcase where id = ?::uuid", String.class, showcaseId);
    }

    private String dir(String showcaseId) {
        return "videos/" + folder(clientOf(showcaseId)) + "/v1";
    }

    private Map<String, Object> row(String showcaseId) {
        return jdbc.queryForMap("""
                select video_status, video_master_path, video_send_path, video_poster_path, video_discarded_at
                from showcase where id = ?::uuid""", showcaseId);
    }

    private void assertDiscarded(String showcaseId) {
        Map<String, Object> row = row(showcaseId);
        assertThat(row).containsEntry("video_status", null).containsEntry("video_send_path", null)
                .containsEntry("video_poster_path", null);
        assertThat(row.get("video_discarded_at")).isNotNull();
        assertThat(storage.resolve(dir(showcaseId))).doesNotExist();
    }

    private void assertKept(String showcaseId) {
        assertThat(row(showcaseId)).containsEntry("video_status", "PRONTO").containsEntry("video_discarded_at", null);
        assertThat(storage.resolve(dir(showcaseId) + "/envio.mp4")).exists();
    }

    @Test
    void quemSaiuDoFunilHaMaisDeUmDiaPerdeOVideoEQuemEstaNaConversaFica() {
        String recusou = clientWithVideo("Barbearia Recusou", "RECUSOU", false);
        String semResposta = clientWithVideo("Barbearia Calada", "SEM_RESPOSTA", false);
        String semWhatsapp = clientWithVideo("Barbearia Fixo", "SEM_WHATSAPP", false);
        String respondeu = clientWithVideo("Barbearia Respondeu", "RESPONDEU", false);
        String aceitou = clientWithVideo("Barbearia Aceitou", "AMOSTRA_ACEITA", false);
        String esperando = clientWithVideo("Barbearia Esperando", "ENVIADO", false);
        String fechou = clientWithVideo("Barbearia Fechou", "FECHADO", false);
        clock.advance(Duration.ofDays(2));

        VideoCleanup.Result result = cleanup.run();

        assertThat(result.videos()).isEqualTo(3);
        assertThat(result.masters()).isZero();
        assertDiscarded(recusou);
        assertDiscarded(semResposta);
        assertDiscarded(semWhatsapp);
        assertKept(respondeu);
        assertKept(aceitou);
        assertKept(esperando);
        assertKept(fechou);
        // A tela recebe a data, para explicar por que o vídeo sumiu.
        List<String> discardedAt = JsonPath.read(api.get("/api/clients/" + clientOf(recusou) + "/showcases").body(),
                "$[?(@.id == '" + recusou + "')].videoDiscardedAt");
        assertThat(discardedAt).hasSize(1).doesNotContainNull();
        assertThat(cleanup.run()).as("a segunda rodada não tem o que apagar").isEqualTo(new VideoCleanup.Result(0, 0));
    }

    @Test
    void naoContatarTambemLimpaMesmoComOClienteAindaEsperando() {
        String id = clientWithVideo("Barbearia Parem", "ENVIADO", false);
        assertThat(api.post("/api/clients/" + clientOf(id) + "/do-not-contact", "{\"reason\":\"Pediu para parar\"}")
                .statusCode()).isBetween(200, 201);
        clock.advance(Duration.ofDays(2));

        assertThat(cleanup.run().videos()).isEqualTo(1);

        assertDiscarded(id);
    }

    @Test
    void comMenosDeUmDiaOuComOVideoSendoGeradoNaoApaga() {
        String recente = clientWithVideo("Barbearia Recente", "RECUSOU", false);

        assertThat(cleanup.run().videos()).as("recusou agora: um dia de folga").isZero();
        assertKept(recente);

        String gerando = clientWithVideo("Barbearia Gerando", "RECUSOU", false);
        jdbc.update("update showcase set video_status = 'GERANDO' where id = ?::uuid", gerando);
        clock.advance(Duration.ofDays(2));

        assertThat(cleanup.run().videos()).isEqualTo(1);
        assertDiscarded(recente);
        assertThat(row(gerando)).containsEntry("video_status", "GERANDO");
        assertThat(storage.resolve(dir(gerando) + "/envio.mp4")).exists();
    }

    @Test
    void videoPedidoDeQuemSaiuDoFunilNaoEhMaisGerado() {
        String id = clientWithVideo("Barbearia Pendente", "SEM_RESPOSTA", false);
        jdbc.update("update showcase set video_status = 'PENDENTE' where id = ?::uuid", id);
        clock.advance(Duration.ofDays(2));

        cleanup.run();
        queue.process(UUID.fromString(id)); // estava na fila de vídeo: quando chega a vez, não há o que gerar

        assertDiscarded(id);
    }

    @Test
    void depoisDaLimpezaGerarDeNovoVoltaParaAFilaSemOAviso() {
        String id = clientWithVideo("Barbearia Voltou", "RECUSOU", false);
        clock.advance(Duration.ofDays(2));
        cleanup.run();

        HttpResponse<String> requested = api.post("/api/showcases/" + id + "/video", "");

        assertThat(requested.statusCode()).isEqualTo(202);
        assertThat((String) JsonPath.read(requested.body(), "$.videoStatus")).isEqualTo("PENDENTE");
        assertThat((Object) JsonPath.read(requested.body(), "$.videoDiscardedAt")).isNull();
        assertThat(row(id)).containsEntry("video_discarded_at", null);
    }

    @Test
    void oMasterDosVideosAntigosSaiEOEnvioFica() {
        String id = clientWithVideo("Barbearia Antiga", "VITRINE_GERADA", true);

        VideoCleanup.Result result = cleanup.run();

        assertThat(result).isEqualTo(new VideoCleanup.Result(1, 0));
        assertThat(row(id)).containsEntry("video_status", "PRONTO").containsEntry("video_master_path", null);
        assertThat(storage.resolve(dir(id) + "/master.mp4")).doesNotExist();
        assertThat(storage.resolve(dir(id) + "/envio.mp4")).exists();
        HttpResponse<String> master = api.get("/api/showcases/" + id + "/video?variant=master");
        assertThat(master.statusCode()).isEqualTo(404);
        assertThat((String) JsonPath.read(master.body(), "$.detail")).contains("O master não fica guardado");
        assertThat(api.get("/api/showcases/" + id + "/video?variant=envio").statusCode()).isEqualTo(200);
        List<Object> masterUrls = JsonPath.read(api.get("/api/clients/" + clientOf(id) + "/showcases").body(),
                "$[?(@.id == '" + id + "')].videoMasterUrl");
        assertThat(masterUrls).containsExactly((Object) null);
    }

    @Test
    void comoOAgendadorChamaTambemApaga() {
        String id = clientWithVideo("Barbearia Agendada", "RECUSOU", true);
        clock.advance(Duration.ofDays(2));

        cleanup.scheduled();

        assertDiscarded(id);
    }
}
