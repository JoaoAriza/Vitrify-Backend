package com.joao.vitrify.showcase;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.ApiClient;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.shared.storage.Storage;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Fase 3 (HANDOFF §10): "gera os 3 para um cliente com e sem foto; PNGs desktop/mobile
 * corretos". Usa o Chromium de verdade (instalado pela CLI do Playwright).
 */
class ShowcaseIntegrationTests extends LoggedInIntegrationTest {

    @Autowired
    private Storage storage;

    @Autowired
    private ShowcaseService showcases;

    @BeforeEach
    void cleanClients() {
        jdbc.update("delete from client");
    }

    private String createClient(String name, String preferredTemplate) {
        Map<String, Object> theme = Map.of("primary", "#1f2937", "accent", "#d4a017", "mode", "light",
                "fontPair", "forte");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("businessName", name);
        body.put("category", "Barbearia");
        body.put("countryCode", "BR");
        body.put("city", "Maringá");
        body.put("phone", "(44) 99999-8888");
        body.put("tagline", "Corte e barba desde 2010");
        body.put("services", List.of(Map.of("name", "Corte", "price", "R$ 45")));
        body.put("theme", theme);
        if (preferredTemplate != null) {
            body.put("preferredTemplate", preferredTemplate);
        }
        HttpResponse<String> created = api.post("/api/clients",
                tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(body));
        assertThat(created.statusCode()).isEqualTo(201);
        return JsonPath.read(created.body(), "$.id");
    }

    private HttpResponse<String> generate(String clientId) {
        return api.post("/api/clients/" + clientId + "/showcases", "");
    }

    @Test
    void gera3ModelosSemFotoComPngEZipESemVideoAteODonoEscolher() {
        String clientId = createClient("Barbearia Navalha", null);

        HttpResponse<String> response = generate(clientId);

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat((Integer) JsonPath.read(response.body(), "$.version")).isEqualTo(1);
        assertThat((List<String>) JsonPath.read(response.body(), "$.showcases[*].templateCode"))
                .containsExactly("classico", "moderno", "minimal");
        assertThat((List<Boolean>) JsonPath.read(response.body(), "$.showcases[*].pngReady")).containsOnly(true);
        assertThat((List<Boolean>) JsonPath.read(response.body(), "$.showcases[*].zipReady")).containsOnly(true);
        assertThat((List<String>) JsonPath.read(response.body(), "$.problems")).isEmpty();
        assertThat((List<String>) JsonPath.read(response.body(), "$.showcases[*].videoStatus")).containsOnlyNulls();
        assertThat((String) JsonPath.read(api.get("/api/clients/" + clientId).body(), "$.status"))
                .isEqualTo("VITRINE_GERADA");
    }

    @Test
    void pngsDesktop1440EMobile390Em2x() throws IOException {
        String clientId = createClient("Barbearia Navalha", null);
        String id = JsonPath.read(generate(clientId).body(), "$.showcases[0].id");

        HttpResponse<byte[]> desktop = api.getBytes("/api/showcases/" + id + "/png?device=desktop");
        HttpResponse<byte[]> mobile = api.getBytes("/api/showcases/" + id + "/png?device=mobile");

        assertThat(desktop.statusCode()).isEqualTo(200);
        assertThat(desktop.headers().firstValue("Content-Type")).hasValue("image/png");
        assertThat(pngWidth(desktop.body())).isEqualTo(1440);
        assertThat(pngHeight(desktop.body())).isGreaterThan(900); // página inteira, não só a primeira tela
        assertThat(pngWidth(mobile.body())).isEqualTo(780);
        // A captura não é uma tela vazia: tem as cores do tema.
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(desktop.body()));
        assertThat(distinctColors(image)).isGreaterThan(50);
    }

    @Test
    void aFotoDaVersaoFicaCopiada() throws IOException {
        String clientId = createClient("Barbearia Navalha", null);
        api.upload("/api/clients/" + clientId + "/photo", "photo", "foto.jpg", "image/jpeg", jpeg());

        HttpResponse<String> v1 = generate(clientId);
        Path photoV1 = storage.resolve("showcases/" + folder(clientId) + "/v1/photo.jpg");
        assertThat(photoV1).exists();
        String previewV1 = JsonPath.read(v1.body(), "$.showcases[0].previewUrl");
        assertThat(api.get(previewV1).body()).contains("data:image/jpeg;base64,");

        // Trocar a foto do cliente não mexe na versão já gerada.
        api.upload("/api/clients/" + clientId + "/photo", "photo", "outra.jpg", "image/jpeg", jpeg());
        assertThat(photoV1).exists();
    }

    @Test
    void noPrimeiroContatoVaiAEscolhidaParaOVideoDepoisOPreferidoDepoisASugestao() throws IOException {
        String semNada = createClient("Barbearia Navalha", null);
        String comFoto = createClient("Padaria da Vila", null);
        String comPreferido = createClient("Studio Aurora", "moderno");
        api.upload("/api/clients/" + comFoto + "/photo", "photo", "foto.jpg", "image/jpeg", jpeg());
        List.of(semNada, comFoto, comPreferido).forEach(id -> showcases.createVersion(UUID.fromString(id)));

        assertThat(defaultTemplate(semNada)).isEqualTo(TemplateCode.MINIMAL);
        assertThat(defaultTemplate(comFoto)).isEqualTo(TemplateCode.CLASSICO);
        assertThat(defaultTemplate(comPreferido)).isEqualTo(TemplateCode.MODERNO);

        String minimal = jdbc.queryForObject("select id::text from showcase where client_id = ?::uuid "
                + "and template_code = 'minimal'", String.class, comPreferido);
        assertThat(api.post("/api/showcases/" + minimal + "/video", "").statusCode()).isEqualTo(202);
        assertThat(defaultTemplate(comPreferido)).isEqualTo(TemplateCode.MINIMAL);

        // Versão nova: a escolha do vídeo era da anterior, volta para o preferido.
        showcases.createVersion(UUID.fromString(comPreferido));
        assertThat(defaultTemplate(comPreferido)).isEqualTo(TemplateCode.MODERNO);
    }

    private TemplateCode defaultTemplate(String clientId) {
        return showcases.defaultForContact(UUID.fromString(clientId)).orElseThrow().getTemplateCode();
    }

    @Test
    void depoimentosEntramNaVersaoETirarDoCadastroNaoMexeNaVersaoJaGerada() {
        String clientId = createClient("Barbearia Navalha", null);
        jdbc.update("update client set testimonials = ?::jsonb where id = ?::uuid",
                "[{\"text\":\"Melhor corte da cidade.\",\"author\":\"Maria S.\",\"rating\":5}]", clientId);

        String previewV1 = JsonPath.read(generate(clientId).body(), "$.showcases[0].previewUrl");
        assertThat(api.get(previewV1).body()).contains("id=\"depoimentos\"", "Melhor corte da cidade.", "— Maria S.");

        jdbc.update("update client set testimonials = '[]'::jsonb where id = ?::uuid", clientId);
        String previewV2 = JsonPath.read(generate(clientId).body(), "$.showcases[0].previewUrl");

        assertThat(api.get(previewV2).body()).doesNotContain("id=\"depoimentos\"", "Melhor corte da cidade.");
        assertThat(api.get(previewV1).body()).contains("Melhor corte da cidade.");
        assertThat(jdbc.queryForObject("""
                select data_snapshot -> 'testimonials' -> 0 ->> 'author' from showcase
                where client_id = ?::uuid and version = 1 limit 1""", String.class, clientId)).isEqualTo("Maria S.");
    }

    @Test
    void composicaoEInformacoesLegaisEntramNaVersao() {
        String clientId = createClient("Barbearia Navalha", null);
        jdbc.update("update client set services = ?::jsonb, legal_info = 'Navalha Lda · NIF 501234567' where id = ?::uuid",
                "[{\"name\":\"Gold\",\"price\":\"P R$ 80 | G R$ 120\",\"includes\":[\"Corte\",\"Barba\"]}]", clientId);

        String preview = JsonPath.read(generate(clientId).body(), "$.showcases[0].previewUrl");

        assertThat(api.get(preview).body()).contains("<span>Corte</span>", "<span>Barba</span>", ">P R$ 80<",
                ">G R$ 120<", "class=\"footer-legal\">Navalha Lda · NIF 501234567<", "class=\"privacy\"");
    }

    @Test
    void regerarCriaVersaoNovaSemApagarAAnterior() {
        String clientId = createClient("Barbearia Navalha", null);
        generate(clientId);

        HttpResponse<String> v2 = generate(clientId);

        assertThat((Integer) JsonPath.read(v2.body(), "$.version")).isEqualTo(2);
        HttpResponse<String> list = api.get("/api/clients/" + clientId + "/showcases");
        assertThat((List<Integer>) JsonPath.read(list.body(), "$[*].version")).containsExactly(2, 2, 2, 1, 1, 1);
        assertThat((List<String>) JsonPath.read(list.body(), "$[*].slug")).doesNotHaveDuplicates();
    }

    @Test
    void previewServeOHtmlComCspEFrameSoDaMesmaOrigem() {
        String clientId = createClient("<script>alert(1)</script> Navalha", null);
        String preview = JsonPath.read(generate(clientId).body(), "$.showcases[0].previewUrl");

        HttpResponse<String> response = api.get(preview);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("text/html"));
        assertThat(response.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(
                csp -> assertThat(csp).contains("default-src 'none'", "frame-ancestors 'self'"));
        assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("SAMEORIGIN");
        assertThat(response.body()).contains("&lt;script&gt;alert(1)&lt;/script&gt; Navalha")
                .doesNotContainIgnoringCase("<script");
    }

    @Test
    void previewExigeLoginESlugInexistenteEh404() {
        String clientId = createClient("Barbearia Navalha", null);
        String preview = JsonPath.read(generate(clientId).body(), "$.showcases[0].previewUrl");

        assertThat(new ApiClient(port).get(preview).statusCode()).isEqualTo(401);
        assertThat(api.get("/preview/nao-existe-abc123").statusCode()).isEqualTo(404);
    }

    @Test
    void zipTemIndexAssetsFontesComLicencaEFoto() throws IOException {
        String clientId = createClient("Barbearia Navalha", null);
        api.upload("/api/clients/" + clientId + "/photo", "photo", "foto.jpg", "image/jpeg", jpeg());
        String id = JsonPath.read(generate(clientId).body(), "$.showcases[0].id");

        HttpResponse<byte[]> response = api.getBytes("/api/showcases/" + id + "/zip");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Disposition")).hasValueSatisfying(
                cd -> assertThat(cd).startsWith("attachment").contains(".zip"));
        Map<String, byte[]> entries = unzip(response.body());
        assertThat(entries).containsKeys("index.html", "assets/style.css", "assets/photo.jpg", "LEIAME.txt",
                "assets/fonts/montserrat-latin-700-normal.woff2", "assets/fonts/montserrat-OFL.txt",
                "assets/fonts/open-sans-latin-400-normal.woff2", "assets/fonts/montserrat-latin-ext-700-normal.woff2",
                "assets/fonts/open-sans-latin-ext-400-normal.woff2");
        String index = new String(entries.get("index.html"), StandardCharsets.UTF_8);
        assertThat(index).contains("href=\"assets/style.css\"", "src=\"assets/photo.jpg\"")
                .doesNotContain("data:font", "data:image");
    }

    @Test
    void pngApagadoDoDiscoEhGeradoDeNovoNoPedido() throws IOException {
        String clientId = createClient("Barbearia Navalha", null);
        String id = JsonPath.read(generate(clientId).body(), "$.showcases[1].id");
        Path png = storage.resolve(jdbc.queryForObject(
                "select png_mobile_path from showcase where id = ?::uuid", String.class, id));
        Files.delete(png);

        HttpResponse<byte[]> response = api.getBytes("/api/showcases/" + id + "/png?device=mobile");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(png).exists();
    }

    @Test
    void excluirOClienteApagaAsVitrinesDoDisco() {
        String clientId = createClient("Barbearia Navalha", null);
        generate(clientId);
        Path dir = storage.resolve("showcases/" + folder(clientId));
        assertThat(dir).isDirectory();

        assertThat(api.delete("/api/clients/" + clientId).statusCode()).isEqualTo(204);

        assertThat(dir).doesNotExist();
    }

    @Test
    void dispositivoInvalidoEh400() {
        String clientId = createClient("Barbearia Navalha", null);
        String id = JsonPath.read(generate(clientId).body(), "$.showcases[0].id");

        assertThat(api.get("/api/showcases/" + id + "/png?device=tablet").statusCode()).isEqualTo(400);
    }

    // ── utilitários ──────────────────────────────────────────────────────────

    private static int pngWidth(byte[] png) {
        assertThat(png).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
        return ByteBuffer.wrap(png, 16, 4).getInt();
    }

    private static int pngHeight(byte[] png) {
        return ByteBuffer.wrap(png, 20, 4).getInt();
    }

    private static long distinctColors(BufferedImage image) {
        return java.util.stream.IntStream.range(0, 2000)
                .map(i -> image.getRGB((i * 37) % image.getWidth(), (i * 53) % image.getHeight()))
                .distinct()
                .count();
    }

    private static byte[] jpeg() throws IOException {
        BufferedImage image = new BufferedImage(1200, 800, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setPaint(new java.awt.GradientPaint(0, 0, new Color(60, 40, 30), 1200, 800, new Color(200, 160, 90)));
        g.fillRect(0, 0, 1200, 800);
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
