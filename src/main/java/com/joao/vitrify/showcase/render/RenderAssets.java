package com.joao.vitrify.showcase.render;

import java.util.Map;

/**
 * O que o render precisa além do snapshot.
 *
 * @param photo     bytes da foto principal (só no INLINE; no EXPORT é assets/photo.jpg)
 * @param media     INLINE: bytes das fotos e das capas da mídia, por nome de arquivo — viram
 *                  data URI (o HTML continua sem rede). Os vídeos nunca entram aqui.
 * @param mediaBase INLINE: prefixo relativo dos vídeos ("{slug}/media/" → /preview/{slug}/media/…).
 *                  No PNG e no vídeo de rolagem nada carrega da rede: aparece a capa.
 */
public record RenderAssets(byte[] photo, Map<String, byte[]> media, String mediaBase) {

    /** Só a foto principal (versões sem mídia, testes). */
    public static RenderAssets photoOnly(byte[] photo) {
        return new RenderAssets(photo, Map.of(), "");
    }

    byte[] mediaBytes(String file) {
        return media == null || file == null ? null : media.get(file);
    }
}
