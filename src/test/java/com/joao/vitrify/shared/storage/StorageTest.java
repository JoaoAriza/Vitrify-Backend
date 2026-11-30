package com.joao.vitrify.shared.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** A raiz do storage, inclusive o padrão relativo "../storage" (fora do repositório). */
class StorageTest {

    private static final Path HERE = Path.of("").toAbsolutePath();

    @Test
    void caminhoRelativoQueSobeUmNivelResolveAPartirDoDiretorioAtual() {
        // Sobe um nível e volta para dentro de target/: o mesmo formato do padrão ../storage
        // (que antes derrubava o boot: o Tomcat recusava o caminho acima da raiz).
        String relative = "../" + HERE.getFileName() + "/target/storage-relativo";

        Storage storage = new Storage(relative);

        Path expected = HERE.resolve("target/storage-relativo").normalize();
        assertThat(storage.root()).isEqualTo(expected);
        assertThat(Files.isDirectory(expected.resolve(Storage.UPLOADS))).isTrue();
        assertThat(Files.isDirectory(expected.resolve(Storage.SHOWCASES))).isTrue();
        assertThat(Files.isDirectory(expected.resolve(Storage.VIDEOS))).isTrue();
    }

    @Test
    void naoDeixaResolverCaminhoForaDaRaiz() {
        Storage storage = new Storage("target/storage-relativo");

        assertThat(storage.resolve("uploads/foto.jpg")).isEqualTo(storage.root().resolve("uploads").resolve("foto.jpg"));
        assertThatThrownBy(() -> storage.resolve("../../.env")).isInstanceOf(IllegalArgumentException.class);
    }
}
