package com.joao.vitrify.showcase;

import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.ShowcaseScreenshotter.Device;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * PNG e ZIP de uma vitrine, fora de transação (o Chromium leva segundos; segurar a conexão
 * do banco esse tempo todo não faz sentido). Gerados logo depois de "Gerar vitrines" e,
 * se faltarem (falha antes, arquivo apagado), na primeira vez que forem pedidos.
 */
@Service
class ShowcaseArtifacts {

    private final ShowcaseService showcases;
    private final ShowcaseScreenshotter screenshotter;
    private final ShowcaseExporter exporter;
    private final Storage storage;

    ShowcaseArtifacts(ShowcaseService showcases, ShowcaseScreenshotter screenshotter, ShowcaseExporter exporter,
                      Storage storage) {
        this.showcases = showcases;
        this.screenshotter = screenshotter;
        this.exporter = exporter;
        this.storage = storage;
    }

    /** Gera tudo que estiver faltando para esta vitrine. */
    void ensureAll(UUID showcaseId) {
        Showcase showcase = showcases.get(showcaseId);
        ensurePngs(showcase);
        ensureZip(showcase);
    }

    byte[] png(UUID showcaseId, Device device) {
        Showcase showcase = showcases.get(showcaseId);
        ensurePngs(showcase);
        return storage.read(ShowcaseFiles.png(showcase, device));
    }

    byte[] zip(UUID showcaseId) {
        Showcase showcase = showcases.get(showcaseId);
        ensureZip(showcase);
        return storage.read(ShowcaseFiles.zip(showcase));
    }

    private void ensurePngs(Showcase showcase) {
        String desktop = ShowcaseFiles.png(showcase, Device.DESKTOP);
        String mobile = ShowcaseFiles.png(showcase, Device.MOBILE);
        if (storage.exists(showcase.getPngDesktopPath()) && storage.exists(showcase.getPngMobilePath())) {
            return;
        }
        storage.write(desktop, screenshotter.capture(showcase.getHtml(), Device.DESKTOP));
        storage.write(mobile, screenshotter.capture(showcase.getHtml(), Device.MOBILE));
        showcases.savePngPaths(showcase.getId(), desktop, mobile);
    }

    private void ensureZip(Showcase showcase) {
        if (storage.exists(showcase.getZipPath())) {
            return;
        }
        String path = ShowcaseFiles.zip(showcase);
        storage.write(path, exporter.zip(showcase, showcases.photoOf(showcase), showcases.mediaOf(showcase)));
        showcases.saveZipPath(showcase.getId(), path);
    }
}
