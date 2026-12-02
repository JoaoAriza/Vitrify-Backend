package com.joao.vitrify.client.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.ApiClient;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.TestVideos;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.video.VideoSettings;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

/** Fotos e vídeos da vitrine no cadastro: fundo do topo e galeria (upload, limites, remoção). */
class ClientMediaIntegrationTests extends LoggedInIntegrationTest {

    @Autowired
    private Storage storage;

    @Autowired
    private VideoSettings videoSettings;

    @TempDir
    Path temp;

    private String clientId;

    @BeforeEach
    void createClient() {
        jdbc.update("delete from client");
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"Barbearia Navalha","category":"Barbearia","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-8888","theme":{"primary":"#1f2937","mode":"light","fontPair":"forte"}}""");
        assertThat(created.statusCode()).isEqualTo(201);
        clientId = JsonPath.read(created.body(), "$.id");
    }

    private HttpResponse<String> upload(String slot, String filename, String contentType, byte[] bytes) {
        return api.upload("/api/clients/" + clientId + "/media?slot=" + slot, "file", filename, contentType, bytes);
    }

    private Path stored(String mediaId, String column) {
        return storage.resolve(jdbc.queryForObject("select " + column + " from client_media where id = ?::uuid",
                String.class, mediaId));
    }

    @Test
    void fotoNaGaleriaEhReencodadaE1200pxNoMaximo() throws IOException {
        HttpResponse<String> response = upload("GALLERY", "foto.png", "image/png", image(3000, 2000, "png"));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(response.body(), "$.media[*].slot")).containsExactly("GALLERY");
        assertThat((String) JsonPath.read(response.body(), "$.media[0].kind")).isEqualTo("PHOTO");
        assertThat((Integer) JsonPath.read(response.body(), "$.media[0].width")).isEqualTo(1200);
        assertThat((Integer) JsonPath.read(response.body(), "$.media[0].height")).isEqualTo(800);
        assertThat((Object) JsonPath.read(response.body(), "$.media[0].posterUrl")).isNull();

        String url = JsonPath.read(response.body(), "$.media[0].url");
        HttpResponse<byte[]> file = api.getBytes(url);
        assertThat(file.statusCode()).isEqualTo(200);
        assertThat(file.headers().firstValue("Content-Type")).hasValue("image/jpeg");
        assertThat(file.body()).startsWith((byte) 0xFF, (byte) 0xD8); // JPEG, não o PNG enviado
    }

    @Test
    void videoNoFundoSaiSemSomComCapaEDuracaoEServeEmPedacos() {
        assumeTrue(TestVideos.ffmpegInstalled(videoSettings), "FFmpeg não instalado — teste pulado");

        HttpResponse<String> response = upload("HERO", "loja.mov", "video/quicktime",
                TestVideos.mp4(videoSettings, temp, 2));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.media[0].slot")).isEqualTo("HERO");
        assertThat((String) JsonPath.read(response.body(), "$.media[0].kind")).isEqualTo("VIDEO");
        assertThat((Integer) JsonPath.read(response.body(), "$.media[0].width")).isEqualTo(640);
        assertThat((Integer) JsonPath.read(response.body(), "$.media[0].durationMs")).isBetween(1500, 2500);
        String mediaId = JsonPath.read(response.body(), "$.media[0].id");
        assertThat(TestVideos.streamTypes(videoSettings, stored(mediaId, "file_path"))).containsExactly("video");

        String url = JsonPath.read(response.body(), "$.media[0].url");
        HttpResponse<byte[]> part = api.getBytes(url, "bytes=0-99");
        assertThat(part.statusCode()).isEqualTo(206);
        assertThat(part.headers().firstValue("Content-Type")).hasValue("video/mp4");
        assertThat(part.headers().firstValue("Content-Range")).hasValueSatisfying(
                range -> assertThat(range).startsWith("bytes 0-99/"));
        assertThat(part.body()).hasSize(100);

        HttpResponse<byte[]> poster = api.getBytes(JsonPath.read(response.body(), "$.media[0].posterUrl"));
        assertThat(poster.statusCode()).isEqualTo(200);
        assertThat(poster.headers().firstValue("Content-Type")).hasValue("image/jpeg");
    }

    @Test
    void videoDoFundoFicaComOs20PrimeirosSegundos() {
        assumeTrue(TestVideos.ffmpegInstalled(videoSettings), "FFmpeg não instalado — teste pulado");

        HttpResponse<String> response = upload("HERO", "longo.mp4", "video/mp4", TestVideos.mp4(videoSettings, temp, 23));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(response.body(), "$.media[0].durationMs")).isBetween(19_500, 20_500);
    }

    @Test
    void fundoNovoTrocaOAnteriorEApagaOArquivoDele() throws IOException {
        String first = JsonPath.read(upload("HERO", "a.jpg", "image/jpeg", image(800, 600, "jpeg")).body(),
                "$.media[0].id");
        Path firstFile = stored(first, "file_path");

        HttpResponse<String> second = upload("HERO", "b.jpg", "image/jpeg", image(1000, 600, "jpeg"));

        assertThat(second.statusCode()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(second.body(), "$.media[*].slot")).containsExactly("HERO");
        assertThat((String) JsonPath.read(second.body(), "$.media[0].id")).isNotEqualTo(first);
        assertThat(firstFile).doesNotExist();
    }

    @Test
    void galeriaAceitaAte8FotosENaNonaDiz409() throws IOException {
        byte[] photo = image(300, 200, "jpeg");
        for (int i = 0; i < 8; i++) {
            assertThat(upload("GALLERY", "f" + i + ".jpg", "image/jpeg", photo).statusCode()).isEqualTo(200);
        }

        HttpResponse<String> ninth = upload("GALLERY", "nona.jpg", "image/jpeg", photo);

        assertThat(ninth.statusCode()).isEqualTo(409);
        assertThat((String) JsonPath.read(ninth.body(), "$.detail")).contains("8 fotos");
        // O fundo do topo não conta na galeria.
        assertThat(upload("HERO", "fundo.jpg", "image/jpeg", photo).statusCode()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(api.get("/api/clients/" + clientId).body(), "$.media[*].slot"))
                .hasSize(9).startsWith("HERO");
    }

    @Test
    void formatoDesconhecidoEh400MesmoComTipoDeVideo() {
        byte[] gif = "GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);

        HttpResponse<String> response = upload("GALLERY", "anim.mp4", "video/mp4", gif);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.errors.file")).contains("Formato não suportado");
        assertThat(jdbc.queryForObject("select count(*) from client_media", Integer.class)).isZero();
    }

    @Test
    void arquivoQueSoFingeSerMp4Eh400() {
        assumeTrue(TestVideos.ffmpegInstalled(videoSettings), "FFmpeg não instalado — teste pulado");
        byte[] fake = new byte[4096];
        System.arraycopy("\u0000\u0000\u0000\u0018ftypisom".getBytes(StandardCharsets.ISO_8859_1), 0, fake, 0, 12);

        HttpResponse<String> response = upload("GALLERY", "falso.mp4", "video/mp4", fake);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).contains("Não foi possível ler o vídeo");
        assertThat(jdbc.queryForObject("select count(*) from client_media", Integer.class)).isZero();
    }

    @Test
    void fotoAcimaDe5MbEh413() throws IOException {
        byte[] big = new byte[5 * 1024 * 1024 + 1];
        byte[] jpeg = image(10, 10, "jpeg");
        System.arraycopy(jpeg, 0, big, 0, jpeg.length);

        HttpResponse<String> response = upload("GALLERY", "grande.jpg", "image/jpeg", big);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat((String) JsonPath.read(response.body(), "$.errors.file")).isEqualTo("A foto pode ter no máximo 5 MB.");
    }

    @Test
    void lugarInvalidoEh400() throws IOException {
        assertThat(upload("RODAPE", "f.jpg", "image/jpeg", image(10, 10, "jpeg")).statusCode()).isEqualTo(400);
    }

    @Test
    void removerApagaOArquivoESoValeParaOProprioCliente() throws IOException {
        String mediaId = JsonPath.read(upload("GALLERY", "f.jpg", "image/jpeg", image(300, 200, "jpeg")).body(),
                "$.media[0].id");
        Path file = stored(mediaId, "file_path");
        HttpResponse<String> other = api.post("/api/clients", """
                {"businessName":"Outro","category":"Padaria","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-7777","theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}""");
        String otherId = JsonPath.read(other.body(), "$.id");

        assertThat(api.delete("/api/clients/" + otherId + "/media/" + mediaId).statusCode()).isEqualTo(404);
        assertThat(api.getBytes("/api/clients/" + otherId + "/media/" + mediaId).statusCode()).isEqualTo(404);

        HttpResponse<String> removed = api.delete("/api/clients/" + clientId + "/media/" + mediaId);

        assertThat(removed.statusCode()).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(removed.body(), "$.media")).isEmpty();
        assertThat(file).doesNotExist();
    }

    @Test
    void midiaExigeLogin() throws IOException {
        String url = JsonPath.read(upload("GALLERY", "f.jpg", "image/jpeg", image(300, 200, "jpeg")).body(),
                "$.media[0].url");

        assertThat(new ApiClient(port).getBytes(url).statusCode()).isEqualTo(401);
    }

    @Test
    void excluirOClienteApagaAPastaDeMidia() throws IOException {
        upload("GALLERY", "f.jpg", "image/jpeg", image(300, 200, "jpeg"));
        Path dir = storage.resolve(ClientMediaService.clientDir(java.util.UUID.fromString(clientId)));
        assertThat(dir).isDirectory();

        assertThat(api.delete("/api/clients/" + clientId).statusCode()).isEqualTo(204);

        assertThat(dir).doesNotExist();
    }

    @Test
    void caixasDeMidiaVaoEVoltamNoCadastro() {
        HttpResponse<String> saved = api.put("/api/clients/" + clientId, """
                {"businessName":"Barbearia Navalha","category":"Barbearia","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-8888","theme":{"primary":"#1f2937","mode":"light","fontPair":"forte"},
                 "heroMediaEnabled":true,"galleryPhotosEnabled":false,"galleryVideosEnabled":true}""");

        assertThat(saved.statusCode()).isEqualTo(200);
        String body = api.get("/api/clients/" + clientId).body();
        assertThat((Boolean) JsonPath.read(body, "$.heroMediaEnabled")).isTrue();
        assertThat((Boolean) JsonPath.read(body, "$.galleryPhotosEnabled")).isFalse();
        assertThat((Boolean) JsonPath.read(body, "$.galleryVideosEnabled")).isTrue();

        // Sem os campos (cliente antigo da API): desligado.
        api.put("/api/clients/" + clientId, """
                {"businessName":"Barbearia Navalha","category":"Barbearia","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-8888","theme":{"primary":"#1f2937","mode":"light","fontPair":"forte"}}""");
        assertThat((Boolean) JsonPath.read(api.get("/api/clients/" + clientId).body(), "$.heroMediaEnabled")).isFalse();
    }

    static byte[] image(int width, int height, String format) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setPaint(new java.awt.GradientPaint(0, 0, new Color(60, 40, 30), width, height, new Color(200, 160, 90)));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }
}
