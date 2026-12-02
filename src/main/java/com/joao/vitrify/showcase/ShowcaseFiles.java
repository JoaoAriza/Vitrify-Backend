package com.joao.vitrify.showcase;

import com.joao.vitrify.shared.storage.Storage;
import java.util.UUID;

/**
 * Onde ficam os arquivos de cada versão (HANDOFF §4.4.1 usa a mesma raiz para o vídeo):
 * <pre>
 * storage/showcases/{clientId}/v{versão}/photo.jpg            cópia da foto daquela versão
 *                                      /{modelo}-desktop.png
 *                                      /{modelo}-mobile.png
 *                                      /{modelo}.zip
 *                                      /media/hero.jpg | hero.mp4 + hero-poster.jpg
 *                                      /media/gallery-{n}.jpg | gallery-{n}.mp4 + gallery-{n}-poster.jpg
 * </pre>
 * A foto e a mídia são copiadas: trocar a mídia do cliente depois não pode mudar uma versão
 * já gerada (nem quebrá-la, já que o arquivo antigo é apagado).
 */
final class ShowcaseFiles {

    private ShowcaseFiles() {
    }

    static String clientDir(UUID clientId) {
        return Storage.SHOWCASES + "/" + clientId;
    }

    static String versionDir(UUID clientId, int version) {
        return clientDir(clientId) + "/v" + version;
    }

    static String photo(UUID clientId, int version) {
        return versionDir(clientId, version) + "/photo.jpg";
    }

    /** @param file só nomes do snapshot (ShowcaseMedia.files()), nunca um vindo de fora sem checar */
    static String media(UUID clientId, int version, String file) {
        return versionDir(clientId, version) + "/media/" + file;
    }

    static String png(Showcase showcase, ShowcaseScreenshotter.Device device) {
        return versionDir(showcase.getClientId(), showcase.getVersion()) + "/" + showcase.getTemplateCode().code()
                + "-" + device.code() + ".png";
    }

    static String zip(Showcase showcase) {
        return versionDir(showcase.getClientId(), showcase.getVersion()) + "/" + showcase.getTemplateCode().code()
                + ".zip";
    }
}
