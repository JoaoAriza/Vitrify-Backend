package com.joao.vitrify.showcase.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.shared.storage.Storage;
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

    /** Cliente sem foto e sem preferência → o vídeo é do modelo minimal. */
    private String createClientAndGenerate() {
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"Barbearia Navalha","category":"Barbearia","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-8888","tagline":"Corte e barba desde 2010",
                 "services":[{"name":"Corte","price":"R$ 45"},{"name":"Barba","price":"R$ 35"}],
                 "theme":{"primary":"#1f2937","accent":"#d4a017","mode":"light","fontPair":"forte"}}""");
        String clientId = JsonPath.read(created.body(), "$.id");
        HttpResponse<String> generated = api.post("/api/clients/" + clientId + "/showcases", "");
        List<String> withVideo = JsonPath.read(generated.body(), "$.showcases[?(@.videoStatus == 'PENDENTE')].id");
        assertThat(withVideo).hasSize(1);
        return withVideo.getFirst();
    }

    private Map<String, Object> row(String showcaseId) {
        return jdbc.queryForMap("""
                select video_status, video_attempts, video_error, video_master_path, video_send_path,
                       video_poster_path, video_duration_ms from showcase where id = ?::uuid""", showcaseId);
    }

    @Test
    void geraMasterEnvioEPosterDentroDoPadraoDoWhatsapp() throws Exception {
        assumeTrue(ffmpegInstalled(), "FFmpeg não instalado (winget install Gyan.FFmpeg) — teste pulado");
        String id = createClientAndGenerate();

        queue.process(UUID.fromString(id));

        Map<String, Object> row = row(id);
        assertThat(row.get("video_error")).as("erro do vídeo").isNull();
        assertThat(row.get("video_status")).isEqualTo("PRONTO");
        assertThat(row.get("video_attempts")).isEqualTo(1);
        assertThat((Integer) row.get("video_duration_ms")).isBetween(8000, 20_000);

        Path master = storage.resolve((String) row.get("video_master_path"));
        Path send = storage.resolve((String) row.get("video_send_path"));
        Path poster = storage.resolve((String) row.get("video_poster_path"));
        assertThat(master).exists().hasFileName("master.mp4");
        assertThat(send).exists().hasFileName("envio.mp4");
        assertThat(poster).exists().hasFileName("poster.jpg");
        assertThat(master.toString().replace('\\', '/')).contains("/videos/");

        // A mesma checagem do HANDOFF, aqui pelo lado do teste.
        Ffmpeg.Probe sendProbe = ffmpeg.probe(send);
        Ffmpeg.Probe.Stream video = sendProbe.video().getFirst();
        assertThat(video.codecName()).isEqualTo("h264");
        assertThat(video.profile()).isEqualToIgnoringCase("Main");
        assertThat(video.hasBFrames()).isZero();
        assertThat(video.width()).isEqualTo(1080);
        assertThat(sendProbe.hasAudio()).isFalse();
        assertThat(Files.size(send)).isLessThanOrEqualTo(Ffmpeg.MAX_SEND_BYTES);
        assertThat(sendProbe.durationSeconds()).isBetween(7.5, 20.5);

        Ffmpeg.Probe masterProbe = ffmpeg.probe(master);
        assertThat(masterProbe.video().getFirst().width()).isEqualTo(1080);
        assertThat(masterProbe.hasAudio()).isFalse();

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
    }

    @Test
    void videoNaoProntoEh409EModeloSemVideoEh404() {
        String id = createClientAndGenerate();

        assertThat(api.get("/api/showcases/" + id + "/video?variant=envio").statusCode()).isEqualTo(409);

        String other = jdbc.queryForObject(
                "select id::text from showcase where video_status is null limit 1", String.class);
        assertThat(api.get("/api/showcases/" + other + "/video").statusCode()).isEqualTo(404);
        assertThat(api.post("/api/showcases/" + other + "/video/regenerate", "").statusCode()).isEqualTo(409);
    }

    @Test
    void regerarZeraAsTentativasEVoltaParaAFila() {
        String id = createClientAndGenerate();
        jdbc.update("update showcase set video_status = 'ERRO', video_attempts = 3, video_error = 'x' where id = ?::uuid",
                id);

        HttpResponse<String> response = api.post("/api/showcases/" + id + "/video/regenerate", "");

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat((String) JsonPath.read(response.body(), "$.videoStatus")).isEqualTo("PENDENTE");
        assertThat(row(id)).containsEntry("video_attempts", 0).containsEntry("video_error", null);
    }

    @Test
    void noBootInterrompidoViraErroEVoltaComPendentesSoDaVersaoMaisNova() {
        String v1 = createClientAndGenerate();
        String clientId = jdbc.queryForObject("select client_id::text from showcase where id = ?::uuid", String.class, v1);
        String v2 = JsonPath.<List<String>>read(api.post("/api/clients/" + clientId + "/showcases", "").body(),
                "$.showcases[?(@.videoStatus == 'PENDENTE')].id").getFirst();
        // v2 estava gerando quando o app caiu; v1 ficou pendente, mas é de uma versão antiga.
        jdbc.update("update showcase set video_status = 'GERANDO', video_attempts = 1 where id = ?::uuid", v2);

        List<UUID> resumable = jobs.resumable();

        assertThat(row(v2)).containsEntry("video_status", "ERRO");
        assertThat((String) row(v2).get("video_error")).contains("Interrompido");
        assertThat(resumable).contains(UUID.fromString(v2)).doesNotContain(UUID.fromString(v1));
    }

    @Test
    void esgotou3TentativasNaoVoltaSozinho() {
        String id = createClientAndGenerate();
        jdbc.update("update showcase set video_status = 'ERRO', video_attempts = 3 where id = ?::uuid", id);

        assertThat(jobs.resumable()).doesNotContain(UUID.fromString(id));
    }

    @Test
    void versaoAntigaNaoEhProcessada() {
        String v1 = createClientAndGenerate();
        String clientId = jdbc.queryForObject("select client_id::text from showcase where id = ?::uuid", String.class, v1);
        api.post("/api/clients/" + clientId + "/showcases", "");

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
