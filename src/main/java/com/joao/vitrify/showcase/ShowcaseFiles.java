package com.joao.vitrify.showcase;

import com.joao.vitrify.shared.storage.Storage;

/**
 * Onde ficam os arquivos de cada versão (HANDOFF §4.4.1 usa a mesma raiz para o vídeo):
 * <pre>
 * storage/showcases/{pasta do cliente}/v{versão}/photo.jpg     cópia da foto daquela versão
 *                                               /{modelo}-desktop.png
 *                                               /{modelo}-mobile.png
 *                                               /{modelo}.zip
 *                                               /media/hero.jpg | hero.mp4 + hero-poster.jpg
 *                                               /media/gallery-{n}.jpg | gallery-{n}.mp4 + gallery-{n}-poster.jpg
 * </pre>
 * A pasta do cliente leva o nome dele e muda junto ({@code ClientFolders}): nunca guardar um
 * destes caminhos fora do banco.
 *
 * <p>A foto e a mídia são copiadas: trocar a mídia do cliente depois não pode mudar uma versão
 * já gerada (nem quebrá-la, já que o arquivo antigo é apagado).
 */
final class ShowcaseFiles {

    private ShowcaseFiles() {
    }

    static String versionDir(String clientFolder, int version) {
        return Storage.SHOWCASES + "/" + clientFolder + "/v" + version;
    }

    static String photo(String clientFolder, int version) {
        return versionDir(clientFolder, version) + "/photo.jpg";
    }

    /** @param file só nomes do snapshot (ShowcaseMedia.files()), nunca um vindo de fora sem checar */
    static String media(String clientFolder, int version, String file) {
        return versionDir(clientFolder, version) + "/media/" + file;
    }

    static String png(String clientFolder, Showcase showcase, ShowcaseScreenshotter.Device device) {
        return versionDir(clientFolder, showcase.getVersion()) + "/" + showcase.getTemplateCode().code()
                + "-" + device.code() + ".png";
    }

    static String zip(String clientFolder, Showcase showcase) {
        return versionDir(clientFolder, showcase.getVersion()) + "/" + showcase.getTemplateCode().code() + ".zip";
    }
}
