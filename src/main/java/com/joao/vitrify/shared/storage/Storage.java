package com.joao.vitrify.shared.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Pasta dos arquivos gerados pelo app (uploads, PNGs, ZIPs, vídeos). Padrão: ../storage,
 * ao lado dos repositórios e fora deles (regra 9: storage/ nunca vai para o git).
 *
 * <p>No banco ficam caminhos RELATIVOS a esta raiz ("uploads/…jpg"); {@link #resolve}
 * recusa qualquer caminho que escape dela.
 *
 * <p>Arquivo e banco andam juntos: {@link #deleteOnRollback}, {@link #deleteAfterCommit} e
 * {@link #move} amarram o disco ao resultado da transação — sem isso, um erro no meio deixaria arquivo
 * órfão no disco ou registro apontando para arquivo apagado.
 */
@Component
public class Storage {

    public static final String UPLOADS = "uploads";
    public static final String SHOWCASES = "showcases";
    public static final String VIDEOS = "videos";
    private static final Set<String> BASE_DIRS = Set.of(UPLOADS, SHOWCASES, VIDEOS);

    private static final Logger log = LoggerFactory.getLogger(Storage.class);

    private final Path root;

    /**
     * Recebe String, não Path: o conversor de Path do Spring tenta o texto primeiro como
     * recurso do servlet context, e o Tomcat recusa "../storage" (sobe acima da raiz) com
     * IllegalArgumentException — com o padrão, o app nem subia. Relativo = ao diretório atual.
     */
    public Storage(@Value("${app.storage.root}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root.resolve(UPLOADS));
            Files.createDirectories(this.root.resolve(SHOWCASES));
            Files.createDirectories(this.root.resolve(VIDEOS));
        } catch (IOException e) {
            throw new UncheckedIOException("não foi possível criar a pasta de storage: " + this.root, e);
        }
    }

    public Path root() {
        return root;
    }

    public Path resolve(String relativePath) {
        Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("caminho fora do storage");
        }
        return resolved;
    }

    public String relativize(Path absolute) {
        return root.relativize(absolute).toString().replace('\\', '/');
    }

    /** Grava de forma atômica (arquivo temporário + move): quem lê nunca vê arquivo pela metade. */
    public void write(String relativePath, byte[] bytes) {
        Path target = resolve(relativePath);
        try {
            Files.createDirectories(target.getParent());
            Path temp = Files.createTempFile(target.getParent(), ".tmp-", ".part");
            Files.write(temp, bytes);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("falha ao gravar " + relativePath, e);
        }
    }

    /**
     * Grava a partir de um arquivo (vídeo: sem carregar tudo na memória), também atômico.
     * O de origem fica onde está.
     */
    public void copyFrom(Path source, String relativePath) {
        Path target = resolve(relativePath);
        try {
            Files.createDirectories(target.getParent());
            Path temp = Files.createTempFile(target.getParent(), ".tmp-", ".part");
            Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("falha ao gravar " + relativePath, e);
        }
    }

    /** Cópia dentro do storage (ex.: a mídia do cliente para a pasta de uma versão da vitrine). */
    public void copy(String fromRelative, String toRelative) {
        copyFrom(resolve(fromRelative), toRelative);
    }

    /**
     * Move arquivo ou pasta dentro do storage; se a transação atual desfizer, volta para onde estava.
     * Sem origem não há o que fazer (nada gerado ainda, ou já movida por um início interrompido).
     */
    public void move(String fromRelative, String toRelative) {
        Path from = resolve(fromRelative);
        Path to = resolve(toRelative);
        if (!Files.exists(from)) {
            return;
        }
        try {
            Files.createDirectories(to.getParent());
            Files.move(from, to);
        } catch (IOException e) {
            throw new UncheckedIOException("falha ao mover " + fromRelative + " para " + toRelative, e);
        }
        onRollback(() -> {
            try {
                Files.createDirectories(from.getParent());
                Files.move(to, from);
            } catch (IOException e) {
                log.error("Não foi possível desfazer a mudança de {} para {}: {}", fromRelative, toRelative,
                        e.getMessage());
            }
        });
    }

    public byte[] read(String relativePath) {
        try {
            return Files.readAllBytes(resolve(relativePath));
        } catch (IOException e) {
            throw new UncheckedIOException("arquivo não encontrado no storage: " + relativePath, e);
        }
    }

    public boolean exists(String relativePath) {
        return relativePath != null && Files.isRegularFile(resolve(relativePath));
    }

    /** Apaga arquivo ou pasta inteira, sem lançar erro (só registra no log). */
    public void deleteQuietly(String relativePath) {
        if (relativePath == null) {
            return;
        }
        Path path = resolve(relativePath);
        if (path.equals(root) || BASE_DIRS.contains(relativize(path))) {
            throw new IllegalArgumentException("não apaga a raiz nem uma pasta de base do storage");
        }
        try (Stream<Path> walk = Files.exists(path) ? Files.walk(path) : Stream.empty()) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Não foi possível apagar {}: {}", relativePath, e.getMessage());
        }
    }

    /** Apaga depois do commit (ou já, se não houver transação). */
    public void deleteAfterCommit(String relativePath) {
        if (relativePath != null) {
            afterCommit(() -> deleteQuietly(relativePath));
        }
    }

    /** Pasta que pode ter ficado vazia depois de mover o que havia nela: com qualquer arquivo dentro, fica. */
    public void deleteIfEmptyAfterCommit(String relativeDir) {
        afterCommit(() -> {
            try {
                Files.deleteIfExists(resolve(relativeDir));
            } catch (DirectoryNotEmptyException e) {
                log.info("{} não está vazia: fica como está.", relativeDir);
            } catch (IOException e) {
                log.warn("Não foi possível apagar {}: {}", relativeDir, e.getMessage());
            }
        });
    }

    /** Apaga se a transação atual desfizer (o que foi gravado nela não pode ficar órfão). */
    public void deleteOnRollback(String relativePath) {
        if (relativePath != null) {
            onRollback(() -> deleteQuietly(relativePath));
        }
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private static void onRollback(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        action.run();
                    }
                }
            });
        }
    }
}
