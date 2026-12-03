package com.joao.vitrify.client.photo;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.shared.storage.Storage;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Fase 2: "foto opcional validada e re-encodada" (HANDOFF §10) e checklist de upload (§7). */
class ClientPhotoIntegrationTests extends LoggedInIntegrationTest {

    @Autowired
    private Storage storage;

    private String clientId;

    @BeforeEach
    void createClient() {
        jdbc.update("delete from client");
        HttpResponse<String> created = api.post("/api/clients", """
                {"businessName":"Padaria da Vila","category":"Padaria","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-8888","theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}""");
        assertThat(created.statusCode()).isEqualTo(201);
        clientId = JsonPath.read(created.body(), "$.id");
    }

    private HttpResponse<String> upload(String filename, String contentType, byte[] bytes) {
        return api.upload("/api/clients/" + clientId + "/photo", "photo", filename, contentType, bytes);
    }

    private Path storedPhoto() {
        String relative = jdbc.queryForObject("select photo_path from client where id = ?::uuid", String.class, clientId);
        return relative == null ? null : storage.resolve(relative);
    }

    @Test
    void pngTransparenteGrandeViraJpegDe1920pxComFundoBranco() throws IOException {
        HttpResponse<String> response = upload("logo.png", "image/png", png(3000, 1000));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(response.body(), "$.hasPhoto")).isTrue();

        Path file = storedPhoto();
        assertThat(file.getFileName().toString()).matches("foto-[0-9a-f-]{36}\\.jpg");
        assertThat(file.getParent()).isEqualTo(storage.resolve(Storage.UPLOADS).resolve(folder(clientId)));

        byte[] stored = Files.readAllBytes(file);
        assertThat(ImageFormat.detect(stored)).hasValue(ImageFormat.JPEG);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(stored));
        assertThat(image.getWidth()).isEqualTo(1920);
        assertThat(image.getHeight()).isEqualTo(640);
        // Metade esquerda era transparente: virou branco, não preto.
        Color corner = new Color(image.getRGB(10, 10));
        assertThat(corner.getRed() + corner.getGreen() + corner.getBlue()).isGreaterThan(740);
    }

    @Test
    void reencodeDescartaExifComGpsEBytesAnexadosAoArquivo() throws IOException {
        byte[] original = withTrailingPayload(withExifSegment(jpeg(800, 600), "GPS-SEGREDO-23.4205S"),
                "<script>alert(1)</script>");

        assertThat(upload("foto.jpg", "image/jpeg", original).statusCode()).isEqualTo(200);

        String stored = new String(Files.readAllBytes(storedPhoto()), StandardCharsets.ISO_8859_1);
        assertThat(stored).doesNotContain("Exif").doesNotContain("GPS-SEGREDO").doesNotContain("<script>");
    }

    @Test
    void imagemPequenaNaoEhAmpliada() throws IOException {
        assertThat(upload("foto.jpg", "image/jpeg", jpeg(640, 480)).statusCode()).isEqualTo(200);

        BufferedImage image = ImageIO.read(storedPhoto().toFile());
        assertThat(image.getWidth()).isEqualTo(640);
        assertThat(image.getHeight()).isEqualTo(480);
    }

    @Test
    void arquivoComExtensaoEContentTypeFalsosEhRecusado() {
        byte[] notAnImage = "isto não é uma imagem, só tem cara de .jpg".getBytes(StandardCharsets.UTF_8);

        HttpResponse<String> response = upload("foto.jpg", "image/jpeg", notAnImage);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.errors.photo")).contains("JPEG, PNG ou WebP");
        assertThat(storedPhoto()).isNull();
    }

    @Test
    void bombaDeDescompressaoEhRecusadaAntesDeDecodificar() throws IOException {
        // 8000×6000 = 48 MP em ~10 KB de PNG: decodificado ocuparia ~190 MB de memória.
        BufferedImage huge = new BufferedImage(8000, 6000, BufferedImage.TYPE_BYTE_BINARY);
        byte[] bomb = encode(huge, "png");
        assertThat(bomb.length).isLessThan(200_000);

        HttpResponse<String> response = upload("bomba.png", "image/png", bomb);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.errors.photo")).contains("megapixels");
    }

    @Test
    void arquivoAcimaDe5MbEh413() {
        byte[] big = new byte[6 * 1024 * 1024];
        big[0] = (byte) 0xFF;
        big[1] = (byte) 0xD8;
        big[2] = (byte) 0xFF;

        HttpResponse<String> response = upload("grande.jpg", "image/jpeg", big);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat((String) JsonPath.read(response.body(), "$.errors.photo")).contains("5 MB");
    }

    @Test
    void trocarAFotoApagaAAnteriorERemoverApagaODisco() throws IOException {
        upload("a.jpg", "image/jpeg", jpeg(400, 300));
        Path first = storedPhoto();

        upload("b.jpg", "image/jpeg", jpeg(500, 300));
        Path second = storedPhoto();

        assertThat(second).isNotEqualTo(first);
        assertThat(first).doesNotExist();
        assertThat(second).exists();

        HttpResponse<String> removed = api.delete("/api/clients/" + clientId + "/photo");
        assertThat(removed.statusCode()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(removed.body(), "$.hasPhoto")).isFalse();
        assertThat(second).doesNotExist();
    }

    @Test
    void servirAFotoDevolveOJpegReencodado() throws IOException {
        upload("foto.png", "image/png", png(300, 200));

        HttpResponse<byte[]> response = api.getBytes("/api/clients/" + clientId + "/photo");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("image/jpeg");
        assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(response.body()).isEqualTo(Files.readAllBytes(storedPhoto()));
    }

    @Test
    void excluirOClienteApagaAFotoDoDisco() throws IOException {
        upload("foto.jpg", "image/jpeg", jpeg(400, 300));
        Path file = storedPhoto();

        assertThat(api.delete("/api/clients/" + clientId).statusCode()).isEqualTo(204);

        assertThat(file).doesNotExist();
    }

    @Test
    void clienteSemFotoDa404AoBuscarAFoto() {
        HttpResponse<String> response = api.get("/api/clients/" + clientId + "/photo");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(Map.of("detail", (String) JsonPath.read(response.body(), "$.detail")))
                .containsEntry("detail", "Este cliente não tem foto.");
    }

    // ── Imagens de teste ─────────────────────────────────────────────────────

    private static byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(200, 30, 30, 255));
        g.fillRect(width / 2, 0, width / 2, height); // metade esquerda fica transparente
        g.dispose();
        return encode(image, "png");
    }

    private static byte[] jpeg(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(15, 118, 110));
        g.fillRect(0, 0, width, height);
        g.dispose();
        return encode(image, "jpeg");
    }

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, out)).isTrue();
        return out.toByteArray();
    }

    /** Insere um APP1 "Exif" válido (TIFF sem entradas) com um texto que não pode sobreviver. */
    private static byte[] withExifSegment(byte[] jpeg, String secret) {
        byte[] tiff = {'M', 'M', 0, 42, 0, 0, 0, 8, 0, 0, 0, 0, 0, 0};
        byte[] secretBytes = secret.getBytes(StandardCharsets.US_ASCII);
        byte[] header = {'E', 'x', 'i', 'f', 0, 0};
        int length = 2 + header.length + tiff.length + secretBytes.length;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2); // SOI
        out.write(0xFF);
        out.write(0xE1);
        out.write((length >> 8) & 0xFF);
        out.write(length & 0xFF);
        out.writeBytes(header);
        out.writeBytes(tiff);
        out.writeBytes(secretBytes);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private static byte[] withTrailingPayload(byte[] jpeg, String payload) {
        byte[] extra = payload.getBytes(StandardCharsets.UTF_8);
        byte[] result = Arrays.copyOf(jpeg, jpeg.length + extra.length);
        System.arraycopy(extra, 0, result, jpeg.length, extra.length);
        return result;
    }
}
