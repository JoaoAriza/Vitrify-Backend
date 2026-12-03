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

    /** Um nome de pasta vazio viraria "showcases/": nunca apagar as vitrines de todo mundo. */
    @Test
    void naoApagaARaizNemUmaPastaDeBase() {
        Storage storage = new Storage("target/storage-relativo");
        storage.write("showcases/alguem-1a2b3c/v1/x.txt", new byte[] {1});

        for (String base : new String[] {"", "showcases", "showcases/", "videos/", "uploads/"}) {
            assertThatThrownBy(() -> storage.deleteQuietly(base)).isInstanceOf(IllegalArgumentException.class);
        }

        assertThat(storage.exists("showcases/alguem-1a2b3c/v1/x.txt")).isTrue();
        storage.deleteQuietly("showcases/alguem-1a2b3c");
        assertThat(storage.resolve("showcases/alguem-1a2b3c")).doesNotExist();
    }
}
