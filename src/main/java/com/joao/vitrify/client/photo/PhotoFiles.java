package com.joao.vitrify.client.photo;

import com.joao.vitrify.shared.storage.Storage;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Arquivos de foto em storage/uploads/{pasta do cliente}/foto-{uuid}.jpg. Nome sempre gerado aqui (nunca o nome
 * enviado pelo navegador) e fora de qualquer pasta servida estaticamente.
 *
 * <p>Arquivo e banco andam juntos: o arquivo antigo só é apagado depois do commit; se a
 * transação desfizer, o arquivo novo é que some.
 */
@Component
public class PhotoFiles {

    /** Separa a foto principal dos arquivos do fundo e da galeria, que ficam na mesma pasta. */
    public static final String PREFIX = "foto-";

    private final Storage storage;

    PhotoFiles(Storage storage) {
        this.storage = storage;
    }

    /** Grava o JPEG e devolve o caminho relativo ("uploads/…jpg"). Apaga se a transação desfizer. */
    public String save(String clientFolder, byte[] jpeg) {
        String relative = Storage.UPLOADS + "/" + clientFolder + "/" + PREFIX + UUID.randomUUID() + ".jpg";
        storage.write(relative, jpeg);
        storage.deleteOnRollback(relative);
        return relative;
    }

    public void deleteAfterCommit(String relativePath) {
        storage.deleteAfterCommit(relativePath);
    }

    public byte[] read(String relativePath) {
        return storage.read(relativePath);
    }
}
