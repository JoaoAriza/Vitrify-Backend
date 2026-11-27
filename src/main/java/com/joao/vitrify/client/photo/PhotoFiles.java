package com.joao.vitrify.client.photo;

import com.joao.vitrify.shared.storage.Storage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Arquivos de foto em storage/uploads/{uuid}.jpg. Nome sempre gerado aqui (nunca o nome
 * enviado pelo navegador) e fora de qualquer pasta servida estaticamente.
 *
 * <p>Arquivo e banco andam juntos: o arquivo antigo só é apagado depois do commit; se a
 * transação desfizer, o arquivo novo é que some. Sem isso, um erro no meio deixaria foto
 * órfã no disco ou cadastro apontando para arquivo apagado.
 */
@Component
public class PhotoFiles {

    private static final Logger log = LoggerFactory.getLogger(PhotoFiles.class);

    private final Storage storage;

    PhotoFiles(Storage storage) {
        this.storage = storage;
    }

    /** Grava o JPEG e devolve o caminho relativo ("uploads/…jpg"). Apaga se a transação desfizer. */
    public String save(byte[] jpeg) {
        Path dir = storage.resolve(Storage.UPLOADS);
        Path target = dir.resolve(UUID.randomUUID() + ".jpg");
        try {
            Path temp = Files.createTempFile(dir, "upload-", ".tmp");
            Files.write(temp, jpeg);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("falha ao gravar a foto", e);
        }
        String relative = storage.relativize(target);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        deleteQuietly(relative);
                    }
                }
            });
        }
        return relative;
    }

    /** Apaga o arquivo depois do commit (ou já, se não houver transação). */
    public void deleteAfterCommit(String relativePath) {
        if (relativePath == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteQuietly(relativePath);
                }
            });
        } else {
            deleteQuietly(relativePath);
        }
    }

    public byte[] read(String relativePath) {
        try {
            return Files.readAllBytes(storage.resolve(relativePath));
        } catch (IOException e) {
            throw new UncheckedIOException("foto não encontrada no storage", e);
        }
    }

    private void deleteQuietly(String relativePath) {
        try {
            Files.deleteIfExists(storage.resolve(relativePath));
        } catch (IOException | RuntimeException e) {
            log.warn("Não foi possível apagar a foto {}: {}", relativePath, e.getMessage());
        }
    }
}
