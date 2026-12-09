package com.joao.vitrify.showcase;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ShowcaseDtos {

    private ShowcaseDtos() {
    }

    /**
     * @param previewUrl   HTML completo (só neste PC, logado)
     * @param pngReady     PNGs já gerados; se false, o primeiro pedido gera
     * @param videoStatus  nulo sem vídeo (uma vitrine por versão tem, a que o dono escolher)
     * @param videoUrl     envio.mp4 (o que vai para o cliente) — quando PRONTO
     * @param videoMasterUrl o master.mp4, só nos vídeos antigos que ainda o têm (os novos não guardam)
     * @param videoDiscardedAt quando a limpeza apagou o vídeo porque o cliente saiu do funil
     */
    public record ShowcaseResponse(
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
            int videoAttempts,
            String videoError,
            Integer videoDurationMs,
            String videoUrl,
            String videoMasterUrl,
            String videoPosterUrl,
            Instant videoDiscardedAt,
            Instant createdAt) {
    }

    /**
     * Resposta de "Gerar vitrines". As vitrines existem mesmo se o PNG falhou (ex.: Chromium
     * não instalado) — {@code problems} diz o que faltou, e o PNG é gerado de novo quando
     * for pedido.
     */
    public record GenerationResponse(int version, List<ShowcaseResponse> showcases, List<String> problems) {
    }
}
