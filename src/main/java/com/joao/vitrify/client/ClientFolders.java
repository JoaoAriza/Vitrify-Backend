package com.joao.vitrify.client;

import com.joao.vitrify.client.photo.PhotoFiles;
import com.joao.vitrify.shared.i18n.PlainText;
import com.joao.vitrify.shared.storage.Storage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A pasta de cada cliente no storage leva o nome dele: {@code showcases/delicias-da-mari-279d27},
 * e a mesma em {@code videos/} e {@code uploads/}. O final separa dois clientes de mesmo nome e
 * não muda nunca.
 *
 * <p>O nome mudou no cadastro, ou o cliente é de antes da V19 (pasta = id): os arquivos são
 * movidos e os caminhos no banco acompanham, tudo na mesma transação. Se um arquivo estiver
 * aberto (o Windows não deixa mover), fica como estava e o próximo início do app tenta de novo —
 * nada quebra, porque os caminhos continuam os antigos.
 */
@Component
public class ClientFolders implements ApplicationRunner {

    /** Com o final ("-279d27") cabe na coluna e não estica demais o caminho no Windows. */
    private static final int MAX_NAME_LENGTH = 40;
    private static final int SUFFIX_LENGTH = 6;

    private static final Logger log = LoggerFactory.getLogger(ClientFolders.class);

    private record Row(UUID id, String businessName, String folder, String photoPath) {
    }

    private record Media(UUID id, String filePath, String posterPath) {
    }

    private final JdbcClient jdbc;
    private final Storage storage;
    private final TransactionTemplate tx;

    ClientFolders(JdbcClient jdbc, Storage storage, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Pasta de um cliente novo: o nome e um final aleatório. */
    static String newFolder(String businessName) {
        return named(businessName, UUID.randomUUID().toString());
    }

    /** O nome atual do cliente com o mesmo final da pasta que ele já tem. */
    private static String named(String businessName, String currentFolder) {
        String name = PlainText.slug(businessName, MAX_NAME_LENGTH);
        return (name.isEmpty() ? "cliente" : name) + "-"
                + currentFolder.substring(currentFolder.length() - SUFFIX_LENGTH);
    }

    /** Ao subir: as pastas que ainda não têm o nome certo (clientes de antes da V19, ou que falharam antes). */
    @Override
    public void run(ApplicationArguments args) {
        List<UUID> outdated = jdbc.sql("select id, business_name, folder, photo_path from client order by created_at")
                .query(Row.class).stream()
                .filter(c -> !c.folder().equals(named(c.businessName(), c.folder())))
                .map(Row::id).toList();
        long renamed = outdated.stream().filter(this::sync).count();
        if (!outdated.isEmpty()) {
            log.info("Pastas de clientes com o nome deles: {} de {} renomeada(s).", renamed, outdated.size());
        }
    }

    /**
     * Deixa a pasta com o nome atual do cliente. Chamar depois do commit do cadastro.
     *
     * @return true se renomeou
     */
    boolean sync(UUID clientId) {
        try {
            return Boolean.TRUE.equals(tx.execute(status -> relocate(clientId)));
        } catch (RuntimeException e) {
            log.warn("A pasta do cliente {} continua com o nome antigo (tenta de novo no próximo início): {}",
                    clientId, e.getMessage());
            return false;
        }
    }

    /** Cliente excluído: tudo dele sai do disco junto com o commit. */
    void deleteAfterCommit(Client client) {
        storage.deleteAfterCommit(Storage.SHOWCASES + "/" + client.getFolder());
        storage.deleteAfterCommit(Storage.VIDEOS + "/" + client.getFolder());
        storage.deleteAfterCommit(Storage.UPLOADS + "/" + client.getFolder());
        // De antes da V19, se a pasta ainda não pôde ser renomeada.
        storage.deleteAfterCommit(client.getPhotoPath());
        storage.deleteAfterCommit(legacyMediaDir(client.getId()));
    }

    private static String legacyMediaDir(UUID clientId) {
        return Storage.UPLOADS + "/media/" + clientId;
    }

    private boolean relocate(UUID clientId) {
        // A linha travada: gerar vitrine, pedir vídeo e enviar mídia também travam, então ninguém grava no meio.
        Optional<Row> found = jdbc.sql("""
                        select id, business_name, folder, photo_path from client where id = :id for update""")
                .param("id", clientId).query(Row.class).optional();
        if (found.isEmpty()) {
            return false;
        }
        Row client = found.get();
        String from = client.folder();
        String to = named(client.businessName(), from);
        if (to.equals(from)) {
            return false;
        }
        boolean videoRunning = jdbc.sql("""
                        select exists (select 1 from showcase where client_id = :id and video_status = 'GERANDO')""")
                .param("id", clientId).query(Boolean.class).single();
        if (videoRunning) {
            log.info("Vídeo do cliente {} sendo gerado: a pasta dele muda de nome no próximo início do app.", clientId);
            return false;
        }

        storage.move(Storage.SHOWCASES + "/" + from, Storage.SHOWCASES + "/" + to);
        storage.move(Storage.VIDEOS + "/" + from, Storage.VIDEOS + "/" + to);
        jdbc.sql("""
                        update showcase set png_desktop_path  = replace(png_desktop_path, :from, :to),
                                            png_mobile_path   = replace(png_mobile_path, :from, :to),
                                            zip_path          = replace(zip_path, :from, :to),
                                            video_master_path = replace(video_master_path, :from, :to),
                                            video_send_path   = replace(video_send_path, :from, :to),
                                            video_poster_path = replace(video_poster_path, :from, :to)
                        where client_id = :id""")
                .param("from", "/" + from + "/").param("to", "/" + to + "/").param("id", clientId).update();

        // Uploads um a um, pelo caminho do banco: antes da V19 a foto ficava solta em uploads/ e a
        // mídia em uploads/media/{id}/.
        for (Media m : jdbc.sql("select id, file_path, poster_path from client_media where client_id = :id")
                .param("id", clientId).query(Media.class).list()) {
            jdbc.sql("update client_media set file_path = :file, poster_path = :poster where id = :id")
                    .param("file", moveUpload(m.filePath(), to, "")).param("poster", moveUpload(m.posterPath(), to, ""))
                    .param("id", m.id()).update();
        }
        jdbc.sql("update client set folder = :to, photo_path = :photo where id = :id")
                .param("to", to).param("photo", moveUpload(client.photoPath(), to, PhotoFiles.PREFIX))
                .param("id", clientId).update();
        storage.deleteIfEmptyAfterCommit(Storage.UPLOADS + "/" + from);
        storage.deleteIfEmptyAfterCommit(legacyMediaDir(clientId));
        return true;
    }

    private String moveUpload(String path, String folder, String prefix) {
        if (path == null) {
            return null;
        }
        String file = path.substring(path.lastIndexOf('/') + 1);
        String target = Storage.UPLOADS + "/" + folder + "/" + (file.startsWith(prefix) ? file : prefix + file);
        storage.move(path, target);
        return target;
    }
}
