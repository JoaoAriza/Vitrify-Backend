package com.joao.vitrify.showcase;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class ShowcaseDtos {

    private ShowcaseDtos() {
    }

    /**
     * @param previewUrl  HTML completo (só neste PC, logado)
     * @param pngReady    PNGs já gerados; se false, o primeiro pedido gera
     * @param videoStatus nulo nos modelos sem vídeo (só o preferido tem)
     */
    record ShowcaseResponse(
            UUID id,
            UUID clientId,
            TemplateCode templateCode,
            int version,
            String slug,
            String previewUrl,
            String pngDesktopUrl,
            String pngMobileUrl,
            String zipUrl,
            boolean pngReady,
            boolean zipReady,
            VideoStatus videoStatus,
            Instant createdAt) {
    }

    /**
     * Resposta de "Gerar vitrines". As vitrines existem mesmo se o PNG falhou (ex.: Chromium
     * não instalado) — {@code problems} diz o que faltou, e o PNG é gerado de novo quando
     * for pedido.
     */
    record GenerationResponse(int version, List<ShowcaseResponse> showcases, List<String> problems) {
    }
}
