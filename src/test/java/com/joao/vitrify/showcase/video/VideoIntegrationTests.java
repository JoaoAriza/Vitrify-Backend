package com.joao.vitrify.showcase.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.ShowcaseService;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Fase 3b (HANDOFF §10): "vídeo gerado após a vitrine; envio.mp4 passa na validação;
 * reprocessa no boot". Chromium + FFmpeg de verdade — leva alguns minutos.
 * Sem FFmpeg instalado, o teste é pulado (não falha).
 */
class VideoIntegrationTests extends LoggedInIntegrationTest {

    @Autowired
    private ShowcaseService showcases;

    @Autowired
    private VideoQueue queue;

    @Autowired
    private VideoJobs jobs;

    @Autowired
    private Ffmpeg ffmpeg;

    @Autowired
    private VideoSettings settings;

    @Autowired
    private Storage storage;

    @BeforeEach
    void cleanClients() {
        jdbc.update("delete from client");
    }

    private boolean ffmpegInstalled() {
        try {
            Process p = new ProcessBuilder(settings.ffmpegCommand(), "-version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Gera as vitrines e escolhe o modelo minimal para o vídeo. */
    private String createClientAndChooseVideo() {
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"Barbearia Navalha","category":"Barbearia","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-8888","tagline":"Corte e barba desde 2010",
                 "services":[{"name":"Corte","price":"R$ 45"},{"name":"Barba","price":"R$ 35"}],
                 "theme":{"primary":"#1f2937","accent":"#d4a017","mode":"light","fontPair":"forte"}}""");
        String clientId = JsonPath.read(created.body(), "$.id");
        showcases.createVersion(UUID.fromString(clientId));
        String minimal = showcaseId(clientId, 1, "minimal");
        assertThat(request(minimal).statusCode()).isEqualTo(202);
        return minimal;
    }

    private HttpResponse<String> request(String showcaseId) {
        return api.post("/api/showcases/" + showcaseId + "/video", "");
    }

    private String showcaseId(String clientId, int version, String template) {
        return jdbc.queryForObject("select id::text from showcase where client_id = ?::uuid and version = ? "
                + "and template_code = ?", String.class, clientId, version, template);
    }

    private String clientOf(String showcaseId) {
        return jdbc.queryForObject("select client_id::text from showcase where id = ?::uuid", String.class, showcaseId);
    }

    private static String detail(HttpResponse<String> response) {
        return JsonPath.read(response.body(), "$.detail");
    }

    private Map<String, Object> row(String showcaseId) {
        return jdbc.queryForMap("""
                select video_status, video_attempts, video_error, video_master_path, video_send_path,
                       video_poster_path, video_duration_ms from showcase where id = ?::uuid""", showcaseId);
    }

    @Test
    void geraEnvioEPosterDentroDoPadraoDoWhatsappEApagaOMaster() throws Exception {
        assumeTrue(ffmpegInstalled(), "FFmpeg não instalado (winget install Gyan.FFmpeg) — teste pulado");
        String id = createClientAndChooseVideo();

        queue.process(UUID.fromString(id));

        Map<String, Object> row = row(id);
        assertThat(row.get("video_error")).as("erro do vídeo").isNull();
        assertThat(row.get("video_status")).isEqualTo("PRONTO");
        assertThat(row.get("video_attempts")).isEqualTo(1);
        assertThat((Integer) row.get("video_duration_ms")).isBetween(8000, 45_000);

        Path send = storage.resolve((String) row.get("video_send_path"));
        Path poster = storage.resolve((String) row.get("video_poster_path"));
        assertThat(send).exists().hasFileName("envio.mp4");
        assertThat(poster).exists().hasFileName("poster.jpg");
        assertThat(send.getParent()).isEqualTo(storage.resolve("videos/" + folder(clientOf(id)) + "/v1"));
        // O master é só o passo do meio (o gerador validou antes de apagar): não fica no disco.
        assertThat(row.get("video_master_path")).isNull();
        assertThat(send.resolveSibling("master.mp4")).doesNotExist();

        // A mesma checagem do HANDOFF, aqui pelo lado do teste.
        Ffmpeg.Probe sendProbe = ffmpeg.probe(send);
        Ffmpeg.Probe.Stream video = sendProbe.video().getFirst();
        assertThat(video.codecName()).isEqualTo("h264");
        assertThat(video.profile()).isEqualToIgnoringCase("Main");
        assertThat(video.hasBFrames()).isZero();
        assertThat(video.width()).isEqualTo(1080);
        assertThat(sendProbe.hasAudio()).isFalse();
        assertThat(Files.size(send)).isLessThanOrEqualTo(Ffmpeg.MAX_SEND_BYTES);
        assertThat(sendProbe.durationSeconds()).isBetween(7.5, 45.5);

        // API: envio com Range (o <video> do navegador pede pedaços), pôster em JPEG.
        HttpResponse<byte[]> partial = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/showcases/" + id
                                + "/video?variant=envio"))
                        .header("Cookie", "VITRIFY_SESSION=" + api.cookie("VITRIFY_SESSION").orElseThrow())
                        .header("Range", "bytes=0-1023").build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(partial.statusCode()).isEqualTo(206);
        assertThat(partial.body()).hasSize(1024);
        assertThat(partial.headers().firstValue("Content-Type")).hasValue("video/mp4");

        HttpResponse<byte[]> posterResponse = api.getBytes("/api/showcases/" + id + "/video?variant=poster");
        assertThat(posterResponse.statusCode()).isEqualTo(200);
        assertThat(posterResponse.headers().firstValue("Content-Type")).hasValue("image/jpeg");

        HttpResponse<String> master = api.get("/api/showcases/" + id + "/video?variant=master");
        assertThat(master.statusCode()).isEqualTo(404);
        assertThat(detail(master)).contains("O master não fica guardado");
        List<Object> masterUrls = JsonPath.read(api.get("/api/clients/" + clientOf(id) + "/showcases").body(),
                "$[?(@.id == '" + id + "')].videoMasterUrl");
        assertThat(masterUrls).containsExactly((Object) null);
    }

    @Test
    void videoNaoProntoEh409EModeloSemVideoEh404() {
        String id = createClientAndChooseVideo();

        assertThat(api.get("/api/showcases/" + id + "/video?variant=envio").statusCode()).isEqualTo(409);

        String other = jdbc.queryForObject(
                "select id::text from showcase where video_status is null limit 1", String.class);
        assertThat(api.get("/api/showcases/" + other + "/video").statusCode()).isEqualTo(404);
    }

    @Test
    void gerarVitrinesNaoPoeNenhumVideoNaFila() {
        String clientId = clientOf(createClientAndChooseVideo());

        showcases.createVersion(UUID.fromString(clientId));

        assertThat(jdbc.queryForObject("select count(*) from showcase where client_id = ?::uuid and version = 2 "
                + "and video_status is null", Integer.class, clientId)).isEqualTo(3);
    }

    @Test
    void escolherOutroModeloTrocaOVideoEApagaOAnterior() {
        String minimal = createClientAndChooseVideo();
        String clientId = clientOf(minimal);
        String dir = "videos/" + folder(clientId) + "/v1";
        storage.write(dir + "/envio.mp4", new byte[] {1});
        jdbc.update("update showcase set video_status = 'PRONTO', video_attempts = 1, video_duration_ms = 9000, "
                + "video_send_path = ? where id = ?::uuid", dir + "/envio.mp4", minimal);

        HttpResponse<String> response = request(showcaseId(clientId, 1, "classico"));

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat((String) JsonPath.read(response.body(), "$.templateCode")).isEqualTo("classico");
        assertThat((String) JsonPath.read(response.body(), "$.videoStatus")).isEqualTo("PENDENTE");
        assertThat(row(minimal)).containsEntry("video_status", null).containsEntry("video_send_path", null)
                .containsEntry("video_duration_ms", null).containsEntry("video_attempts", 0);
        assertThat(storage.resolve(dir)).doesNotExist();

        // O minimal ainda podia estar esperando na fila: quando chega a vez dele, não há o que gerar.
        queue.process(UUID.fromString(minimal));
        assertThat(row(minimal)).containsEntry("video_status", null);
    }

    @Test
    void enquantoUmVideoEhGeradoNaoRepeteNemTroca() {
        String minimal = createClientAndChooseVideo();
        assertThat(jobs.claim(UUID.fromString(minimal))).isPresent();

        HttpResponse<String> same = request(minimal);
        HttpResponse<String> other = request(showcaseId(clientOf(minimal), 1, "moderno"));

        assertThat(same.statusCode()).isEqualTo(409);
        assertThat(detail(same)).contains("já está sendo gerado");
        assertThat(other.statusCode()).isEqualTo(409);
        assertThat(detail(other)).contains("outro modelo");
        assertThat(row(minimal)).containsEntry("video_status", "GERANDO");
    }

    @Test
    void videoSoDaVersaoMaisNova() {
        String v1 = createClientAndChooseVideo();
        showcases.createVersion(UUID.fromString(clientOf(v1)));

        HttpResponse<String> response = request(v1);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(detail(response)).contains("versão mais nova");
        assertThat(request(UUID.randomUUID().toString()).statusCode()).isEqualTo(404);
    }

    @Test
    void clienteExcluidoDuranteAGeracaoNaoDeixaPastaComONomeDele() {
        String id = createClientAndChooseVideo();
        String clientId = clientOf(id);
        VideoJobs.Job job = jobs.claim(UUID.fromString(id)).orElseThrow();
        assertThat(api.delete("/api/clients/" + clientId).statusCode()).isEqualTo(204);
        storage.write(job.dir() + "/envio.mp4", new byte[] {1}); // o gerador ainda estava gravando

        jobs.succeed(job, 9000);

        assertThat(storage.resolve("videos/" + job.clientFolder())).doesNotExist();

        storage.write(job.dir() + "/master.mp4", new byte[] {1});
        jobs.fail(job, "FFmpeg parou");
        assertThat(storage.resolve("videos/" + job.clientFolder())).doesNotExist();
    }

    @Test
    void gerarDeNovoZeraAsTentativasEVoltaParaAFila() {
        String id = createClientAndChooseVideo();
        jdbc.update("update showcase set video_status = 'ERRO', video_attempts = 3, video_error = 'x' where id = ?::uuid",
                id);

        HttpResponse<String> response = request(id);

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat((String) JsonPath.read(response.body(), "$.videoStatus")).isEqualTo("PENDENTE");
        assertThat(row(id)).containsEntry("video_attempts", 0).containsEntry("video_error", null);
    }

    @Test
    void noBootInterrompidoViraErroEVoltaComPendentesSoDaVersaoMaisNova() {
        String v1 = createClientAndChooseVideo();
        String clientId = clientOf(v1);
        showcases.createVersion(UUID.fromString(clientId));
        String v2 = showcaseId(clientId, 2, "minimal");
        assertThat(request(v2).statusCode()).isEqualTo(202);
        // v2 estava gerando quando o app caiu; v1 ficou pendente, mas é de uma versão antiga.
        jdbc.update("update showcase set video_status = 'GERANDO', video_attempts = 1 where id = ?::uuid", v2);

        List<UUID> resumable = jobs.resumable();

        assertThat(row(v2)).containsEntry("video_status", "ERRO");
        assertThat((String) row(v2).get("video_error")).contains("Interrompido");
        assertThat(resumable).contains(UUID.fromString(v2)).doesNotContain(UUID.fromString(v1));
    }

    @Test
    void esgotou3TentativasNaoVoltaSozinho() {
        String id = createClientAndChooseVideo();
        jdbc.update("update showcase set video_status = 'ERRO', video_attempts = 3 where id = ?::uuid", id);

        assertThat(jobs.resumable()).doesNotContain(UUID.fromString(id));
    }

    @Test
    void versaoAntigaNaoEhProcessada() {
        String v1 = createClientAndChooseVideo();
        showcases.createVersion(UUID.fromString(clientOf(v1)));

        queue.process(UUID.fromString(v1));

        assertThat(row(v1)).containsEntry("video_status", "PENDENTE").containsEntry("video_attempts", 0);
    }

    @Test
    void ffmpegInexistenteViraMensagemClara() {
        Ffmpeg broken = new Ffmpeg(new VideoSettings("ffmpeg-que-nao-existe-123", "", false));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> broken.startMasterEncoder(Path.of("x.mp4")))
                .isInstanceOf(VideoException.class)
                .hasMessageContaining("winget install Gyan.FFmpeg")
                .hasMessageContaining("FFMPEG_PATH");
    }
}
