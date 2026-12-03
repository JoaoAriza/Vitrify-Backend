package com.joao.vitrify.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joao.vitrify.LoggedInIntegrationTest;
import com.joao.vitrify.shared.storage.Storage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Cada cliente numa pasta com o nome dele, em showcases/, videos/ e uploads/ — e ela acompanha o cadastro. */
class ClientFoldersIntegrationTests extends LoggedInIntegrationTest {

    @Autowired
    private Storage storage;

    @Autowired
    private ClientFolders folders;

    @BeforeEach
    void cleanClients() {
        jdbc.update("delete from client");
    }

    @Test
    void clienteNovoGanhaPastaComONomeDeleEUmFinalProprio() {
        String first = folder(create("Delícias da Mari"));
        String second = folder(create("Delícias da Mari"));

        assertThat(first).matches("delicias-da-mari-[0-9a-f]{6}");
        assertThat(second).matches("delicias-da-mari-[0-9a-f]{6}").isNotEqualTo(first);
        assertThat(folder(create("寿司"))).matches("cliente-[0-9a-f]{6}");
        assertThat(folder(create("Nome muito comprido ".repeat(6).trim()))).hasSizeLessThanOrEqualTo(47);
    }

    @Test
    void renomearOClienteMoveOsArquivosETudoContinuaAbrindo() throws IOException {
        String id = create("Delícias da Mari");
        fill(id);
        String before = folder(id);

        assertThat(rename(id, "Mari Confeitaria").statusCode()).isEqualTo(200);

        String after = folder(id);
        assertThat(after).isEqualTo("mari-confeitaria-" + before.substring(before.length() - 6));
        assertMoved(id, before, after);
    }

    @Test
    void salvarSemMudarONomeNaoMexeNaPasta() throws IOException {
        String id = create("Delícias da Mari");
        fill(id);
        String before = folder(id);

        assertThat(rename(id, "Delícias da Mari").statusCode()).isEqualTo(200);

        assertThat(folder(id)).isEqualTo(before);
        assertOpens(id);
    }

    @Test
    void clienteDeAntesDaV19GanhaAPastaComONomeAoSubirOApp() throws IOException {
        String id = create("Delícias da Mari");
        fill(id);
        toLayoutBeforeV19(id);

        folders.run(null);

        String after = folder(id);
        assertThat(after).isEqualTo("delicias-da-mari-" + id.substring(id.length() - 6));
        assertMoved(id, id, after);
        assertThat(storage.resolve("uploads/media/" + id)).doesNotExist();
        // De novo não faz nada: já está certo.
        folders.run(null);
        assertThat(folder(id)).isEqualTo(after);
    }

    /** Queda de energia depois de mover e antes do commit: os arquivos já estão na pasta nova, o banco não sabe. */
    @Test
    void mudancaInterrompidaNoMeioTerminaNoProximoInicio() throws IOException {
        String id = create("Delícias da Mari");
        fill(id);
        toLayoutBeforeV19(id);
        String target = "delicias-da-mari-" + id.substring(id.length() - 6);
        Files.move(storage.resolve("showcases/" + id), storage.resolve("showcases/" + target));

        folders.run(null);

        assertThat(folder(id)).isEqualTo(target);
        assertMoved(id, id, target);
    }

    @Test
    void seUmaPastaNaoMoveNadaMudaETudoContinuaAbrindo() throws IOException {
        String id = create("Delícias da Mari");
        fill(id);
        String before = folder(id);
        String target = "mari-confeitaria-" + before.substring(before.length() - 6);
        // Destino ocupado: a mudança dos vídeos falha depois de a das vitrines já ter sido feita.
        storage.write("videos/" + target + "/ocupado.txt", new byte[] {1});

        assertThat(rename(id, "Mari Confeitaria").statusCode()).isEqualTo(200);

        assertThat(folder(id)).isEqualTo(before);
        assertThat(storage.resolve("showcases/" + before)).isDirectory();
        assertThat(storage.resolve("showcases/" + target)).doesNotExist();
        assertOpens(id);

        // Destravou: o próximo início do app termina o serviço.
        storage.deleteQuietly("videos/" + target);
        folders.run(null);
        assertMoved(id, before, target);
    }

    @Test
    void comVideoSendoGeradoAPastaSoMudaDepois() throws IOException {
        String id = create("Delícias da Mari");
        fill(id);
        String before = folder(id);
        jdbc.update("update showcase set video_status = 'GERANDO' where client_id = ?::uuid and video_status = 'PRONTO'",
                id);

        rename(id, "Mari Confeitaria");
        assertThat(folder(id)).isEqualTo(before);

        jdbc.update("update showcase set video_status = 'PRONTO' where client_id = ?::uuid and video_status = 'GERANDO'",
                id);
        folders.run(null);
        assertThat(folder(id)).startsWith("mari-confeitaria-");
        assertOpens(id);
    }

    @Test
    void excluirOClienteApagaAsTresPastasESoAsDele() throws IOException {
        String id = create("Delícias da Mari");
        String other = create("Delícias da Mari");
        fill(id);
        fill(other);
        String folder = folder(id);

        assertThat(api.delete("/api/clients/" + id).statusCode()).isEqualTo(204);

        for (String base : List.of("showcases/", "videos/", "uploads/")) {
            assertThat(storage.resolve(base + folder)).doesNotExist();
            assertThat(storage.resolve(base + folder(other))).isDirectory();
        }
        assertOpens(other);
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private static String body(String name) {
        return """
                {"businessName":"%s","category":"Confeitaria","countryCode":"BR","city":"Maringá",
                 "phone":"(44) 99999-8888","theme":{"primary":"#0f766e","mode":"light","fontPair":"moderna"}}"""
                .formatted(name);
    }

    private String create(String name) {
        HttpResponse<String> created = api.post("/api/clients", body(name));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return JsonPath.read(created.body(), "$.id");
    }

    private HttpResponse<String> rename(String id, String name) {
        return api.put("/api/clients/" + id, body(name));
    }

    /** Foto, uma foto na galeria, vitrines com PNG e ZIP e um vídeo pronto (arquivo de mentira). */
    private void fill(String id) throws IOException {
        assertThat(api.upload("/api/clients/" + id + "/photo", "photo", "f.jpg", "image/jpeg", jpeg()).statusCode())
                .isEqualTo(200);
        assertThat(api.upload("/api/clients/" + id + "/media?slot=GALLERY", "file", "g.jpg", "image/jpeg", jpeg())
                .statusCode()).isEqualTo(200);
        assertThat(api.post("/api/clients/" + id + "/showcases", "").statusCode()).isEqualTo(201);
        String video = "videos/" + folder(id) + "/v1/envio.mp4";
        storage.write(video, new byte[] {1, 2, 3});
        jdbc.update("update showcase set video_status = 'PRONTO', video_send_path = ?, video_master_path = ?, "
                + "video_poster_path = ? where client_id = ?::uuid and template_code = 'classico'", video, video, video, id);
    }

    /** Como era: pasta com o id, foto solta em uploads/ e mídia em uploads/media/{id}/. */
    private void toLayoutBeforeV19(String id) throws IOException {
        String folder = folder(id);
        for (String base : List.of("showcases/", "videos/")) {
            Files.move(storage.resolve(base + folder), storage.resolve(base + id));
        }
        for (String column : List.of("png_desktop_path", "png_mobile_path", "zip_path", "video_master_path",
                "video_send_path", "video_poster_path")) {
            jdbc.update("update showcase set %1$s = replace(%1$s, ?, ?) where client_id = ?::uuid".formatted(column),
                    folder, id, id);
        }
        String photo = "uploads/" + UUID.randomUUID() + ".jpg";
        Files.move(storage.resolve(photoPath(id)), storage.resolve(photo));
        String media = "uploads/media/" + id + "/" + UUID.randomUUID() + ".jpg";
        Files.createDirectories(storage.resolve(media).getParent());
        Files.move(storage.resolve(mediaPath(id)), storage.resolve(media));
        Files.delete(storage.resolve("uploads/" + folder));
        jdbc.update("update client_media set file_path = ? where client_id = ?::uuid", media, id);
        jdbc.update("update client set folder = id::text, photo_path = ? where id = ?::uuid", photo, id);
        assertOpens(id);
    }

    private void assertMoved(String id, String before, String after) {
        for (String base : List.of("showcases/", "videos/", "uploads/")) {
            assertThat(storage.resolve(base + before)).doesNotExist();
            assertThat(storage.resolve(base + after)).isDirectory();
        }
        Path photo = storage.resolve(photoPath(id));
        assertThat(photo.getParent()).isEqualTo(storage.resolve("uploads/" + after));
        assertThat(photo.getFileName().toString()).startsWith("foto-");
        assertThat(mediaPath(id)).startsWith("uploads/" + after + "/");
        Map<String, Object> row = jdbc.queryForMap("select png_desktop_path, png_mobile_path, zip_path, "
                + "video_master_path, video_send_path, video_poster_path from showcase "
                + "where client_id = ?::uuid and template_code = 'classico'", id);
        assertThat(row.values()).allSatisfy(p -> assertThat(storage.exists((String) p)).as("%s", p).isTrue());
        assertOpens(id);
    }

    /** O que a tela pede continua saindo do disco, sem gerar nada de novo. */
    private void assertOpens(String id) {
        assertThat(api.getBytes("/api/clients/" + id + "/photo").statusCode()).isEqualTo(200);
        String media = JsonPath.read(api.get("/api/clients/" + id).body(), "$.media[0].url");
        assertThat(api.getBytes(media).statusCode()).isEqualTo(200);
        for (String stored : jdbc.queryForList("select unnest(array[png_desktop_path, png_mobile_path, zip_path]) "
                + "from showcase where client_id = ?::uuid", String.class, id)) {
            assertThat(storage.exists(stored)).as(stored).isTrue();
        }
        String classic = jdbc.queryForObject("select id::text from showcase where client_id = ?::uuid "
                + "and template_code = 'classico'", String.class, id);
        assertThat(api.getBytes("/api/showcases/" + classic + "/png?device=desktop").statusCode()).isEqualTo(200);
        assertThat(api.getBytes("/api/showcases/" + classic + "/zip").statusCode()).isEqualTo(200);
    }

    private String photoPath(String id) {
        return jdbc.queryForObject("select photo_path from client where id = ?::uuid", String.class, id);
    }

    private String mediaPath(String id) {
        return jdbc.queryForObject("select file_path from client_media where client_id = ?::uuid", String.class, id);
    }

    private static byte[] jpeg() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "jpeg", out);
        return out.toByteArray();
    }
}
