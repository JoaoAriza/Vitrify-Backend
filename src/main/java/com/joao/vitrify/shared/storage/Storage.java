package com.joao.vitrify.shared.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Pasta dos arquivos gerados pelo app (uploads, PNGs, ZIPs, vídeos). Padrão: ../storage,
 * ao lado dos repositórios e fora deles (regra 9: storage/ nunca vai para o git).
 *
 * <p>No banco ficam caminhos RELATIVOS a esta raiz ("uploads/…jpg"); {@link #resolve}
 * recusa qualquer caminho que escape dela.
 */
@Component
public class Storage {

    private final Path root;

    public Storage(@Value("${app.storage.root}") Path root) {
        this.root = root.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root.resolve(UPLOADS));
        } catch (IOException e) {
            throw new UncheckedIOException("não foi possível criar a pasta de storage: " + this.root, e);
        }
    }

    public static final String UPLOADS = "uploads";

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
}
