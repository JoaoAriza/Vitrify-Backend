package com.joao.vitrify.showcase;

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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

/** Fundo do topo e galeria na versão da vitrine: cópia dos arquivos, prévia, vídeo e ZIP. */
class ShowcaseMediaIntegrationTests extends LoggedInIntegrationTest {

    private static final String CLIENT = """
            {"businessName":"Barbearia Navalha","category":"Barbearia","countryCode":"BR","city":"Maringá",
             "phone":"(44) 99999-8888","tagline":"Corte e barba desde 2010",
             "theme":{"primary":"#1f2937","accent":"#d4a017","mode":"light","fontPair":"forte"},
             "heroMediaEnabled":%s,"galleryPhotosEnabled":%s,"galleryVideosEnabled":%s}""";

    @Autowired
    private Storage storage;

    @Autowired
    private ShowcaseService showcases;

    @Autowired
    private VideoSettings videoSettings;

    @TempDir
    Path temp;

    @BeforeEach
    void cleanClients() {
        jdbc.update("delete from client");
    }

    private String createClient(boolean hero, boolean photos, boolean videos) {
        HttpResponse<String> created = api.post("/api/clients", CLIENT.formatted(hero, photos, videos));
        assertThat(created.statusCode()).isEqualTo(201);
        return JsonPath.read(created.body(), "$.id");
    }

    private void upload(String clientId, String slot, String filename, String type, byte[] bytes) {
        HttpResponse<String> response = api.upload("/api/clients/" + clientId + "/media?slot=" + slot, "file",
                filename, type, bytes);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    }

    private HttpResponse<String> generate(String clientId) {
        HttpResponse<String> response = api.post("/api/clients/" + clientId + "/showcases", "");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return response;
    }

    @Test
    void versaoCopiaAMidiaEAPreviaServeOVideoEmPedacos() throws IOException {
        assumeTrue(TestVideos.ffmpegInstalled(videoSettings), "FFmpeg não instalado — teste pulado");
        String clientId = createClient(true, true, true);
        upload(clientId, "HERO", "loja.mp4", "video/mp4", TestVideos.mp4(videoSettings, temp, 2));
        upload(clientId, "GALLERY", "corte.jpg", "image/jpeg", jpeg(Color.RED));
        upload(clientId, "GALLERY", "clipe.mp4", "video/mp4", TestVideos.mp4(videoSettings, temp, 2));

        HttpResponse<String> v1 = generate(clientId);

        Path media = storage.resolve("showcases/" + folder(clientId) + "/v1/media");
        assertThat(media.resolve("hero.mp4")).isRegularFile();
        assertThat(media.resolve("hero-poster.jpg")).isRegularFile();
        assertThat(media.resolve("gallery-1.jpg")).isRegularFile();
        assertThat(media.resolve("gallery-2.mp4")).isRegularFile();
        assertThat(media.resolve("gallery-2-poster.jpg")).isRegularFile();
        // Sem foto principal, mas com fundo próprio: no primeiro contato vai o clássico (o topo dele é a imagem).
        assertThat(showcases.defaultForContact(UUID.fromString(clientId)).orElseThrow().getTemplateCode())
                .isEqualTo(TemplateCode.CLASSICO);

        String slug = JsonPath.read(v1.body(), "$.showcases[0].slug");
        HttpResponse<String> preview = api.get("/preview/" + slug);
        assertThat(preview.body()).contains("src=\"" + slug + "/media/hero.mp4\"",
                "src=\"" + slug + "/media/gallery-2.mp4\"", "id=\"galeria\"", "alt=\"Foto 1\"", "alt=\"Vídeo 1\"");
        assertThat(preview.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(
                csp -> assertThat(csp).contains("media-src 'self'", "img-src data:"));

        HttpResponse<byte[]> part = api.getBytes("/preview/" + slug + "/media/hero.mp4", "bytes=0-63");
        assertThat(part.statusCode()).isEqualTo(206);
        assertThat(part.headers().firstValue("Content-Type")).hasValue("video/mp4");
        assertThat(part.body()).hasSize(64);
        assertThat(new ApiClient(port).getBytes("/preview/" + slug + "/media/hero.mp4").statusCode()).isEqualTo(401);
        // Só os nomes da versão: nada de caminho vindo da URL.
        assertThat(api.getBytes("/preview/" + slug + "/media/gallery-9.jpg").statusCode()).isEqualTo(404);
        assertThat(api.getBytes("/preview/" + slug + "/media/..%2F..%2Fphoto.jpg").statusCode()).isIn(400, 404);

        // Remover a mídia do cliente depois não quebra a versão já gerada.
        String body = api.get("/api/clients/" + clientId).body();
        for (String id : (List<String>) JsonPath.read(body, "$.media[*].id")) {
            assertThat(api.delete("/api/clients/" + clientId + "/media/" + id).statusCode()).isEqualTo(200);
        }
        assertThat(api.getBytes("/preview/" + slug + "/media/hero.mp4").statusCode()).isEqualTo(200);
    }

    @Test
    void zipLevaAMidiaEmAssetsMedia() throws IOException {
        String clientId = createClient(true, true, false);
        upload(clientId, "HERO", "fundo.jpg", "image/jpeg", jpeg(Color.BLUE));
        upload(clientId, "GALLERY", "corte.jpg", "image/jpeg", jpeg(Color.RED));
        String id = JsonPath.read(generate(clientId).body(), "$.showcases[1].id");

        HttpResponse<byte[]> zip = api.getBytes("/api/showcases/" + id + "/zip");

        assertThat(zip.statusCode()).isEqualTo(200);
        Map<String, byte[]> entries = unzip(zip.body());
        assertThat(entries).containsKeys("assets/media/hero.jpg", "assets/media/gallery-1.jpg");
        String index = new String(entries.get("index.html"), StandardCharsets.UTF_8);
        assertThat(index).contains("src=\"assets/media/hero.jpg\"", "src=\"assets/media/gallery-1.jpg\"",
                "loading=\"lazy\"", "media-src 'self'").doesNotContain("data:image");
    }

    @Test
    void parteDesligadaNaoEntraNaVersaoMesmoComArquivoEnviado() throws IOException {
        String clientId = createClient(false, false, true);
        upload(clientId, "HERO", "fundo.jpg", "image/jpeg", jpeg(Color.BLUE));
        upload(clientId, "GALLERY", "corte.jpg", "image/jpeg", jpeg(Color.RED));

        HttpResponse<String> v1 = generate(clientId);

        assertThat(storage.resolve("showcases/" + folder(clientId) + "/v1/media")).doesNotExist();
        String html = api.get(JsonPath.read(v1.body(), "$.showcases[0].previewUrl")).body();
        assertThat(html).doesNotContain("class=\"hero-bg", "id=\"galeria\"");
    }

    @Test
    void fundoLigadoSemArquivoUsaAFotoPrincipal() throws IOException {
        String clientId = createClient(true, false, false);
        api.upload("/api/clients/" + clientId + "/photo", "photo", "foto.jpg", "image/jpeg", jpeg(Color.GREEN));

        HttpResponse<String> v1 = generate(clientId);

        String moderno = api.get(JsonPath.read(v1.body(), "$.showcases[1].previewUrl")).body();
        assertThat(moderno).contains("class=\"hero-bg\"").doesNotContain("class=\"media-photo\"");
        // O PNG sai com a foto de fundo (a página não busca nada na rede).
        String id = JsonPath.read(v1.body(), "$.showcases[1].id");
        HttpResponse<byte[]> png = api.getBytes("/api/showcases/" + id + "/png?device=desktop");
        assertThat(png.statusCode()).isEqualTo(200);
        assertThat(ImageIO.read(new ByteArrayInputStream(png.body()))).isNotNull();
    }

    private static byte[] jpeg(Color color) throws IOException {
        BufferedImage image = new BufferedImage(900, 600, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 900, 600);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }
}
