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
        Showcase showcase = ensurePngs(showcases.get(showcaseId));
        return storage.read(device == Device.DESKTOP ? showcase.getPngDesktopPath() : showcase.getPngMobilePath());
    }

    byte[] zip(UUID showcaseId) {
        return storage.read(ensureZip(showcases.get(showcaseId)).getZipPath());
    }

    /** Captura primeiro (segundos) e só depois grava: a pasta do cliente pode mudar de nome enquanto isso. */
    private Showcase ensurePngs(Showcase showcase) {
        if (storage.exists(showcase.getPngDesktopPath()) && storage.exists(showcase.getPngMobilePath())) {
            return showcase;
        }
        byte[] desktop = screenshotter.capture(showcase.getHtml(), Device.DESKTOP);
        byte[] mobile = screenshotter.capture(showcase.getHtml(), Device.MOBILE);
        return showcases.savePngs(showcase.getId(), desktop, mobile);
    }

    private Showcase ensureZip(Showcase showcase) {
        if (storage.exists(showcase.getZipPath())) {
            return showcase;
        }
        return showcases.saveZip(showcase.getId(),
                exporter.zip(showcase, showcases.photoOf(showcase), showcases.mediaOf(showcase)));
    }
}
