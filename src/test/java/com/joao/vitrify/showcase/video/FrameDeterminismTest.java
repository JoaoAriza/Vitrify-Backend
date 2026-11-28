package com.joao.vitrify.showcase.video;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.client.ServiceItem;
import com.joao.vitrify.client.theme.FontPair;
import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.client.theme.ThemeMode;
import com.joao.vitrify.showcase.TemplateCode;
import com.joao.vitrify.showcase.render.RenderMode;
import com.joao.vitrify.showcase.render.ShowcaseData;
import com.joao.vitrify.showcase.render.ShowcaseFonts;
import com.joao.vitrify.showcase.render.ShowcaseRenderer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * HANDOFF §8: "mesmo HTML gera vídeos iguais (hash dos quadros)". Compara os quadros
 * (o que entra no FFmpeg), não o MP4: o determinismo que importa é o da captura.
 * Usa o Chromium de verdade.
 */
class FrameDeterminismTest {

    @Test
    void mesmoHtmlGeraOsMesmosQuadros() {
        String html = new ShowcaseRenderer(new ShowcaseFonts()).render(TemplateCode.MODERNO, data(),
                RenderMode.INLINE, null);

        List<String> first;
        List<String> second;
        try (FrameCapturer capturer = new FrameCapturer()) {
            first = hashes(capturer, html);
            second = hashes(capturer, html);
        }

        assertThat(first).hasSizeGreaterThanOrEqualTo(480); // 8 s × 60 fps, no mínimo
        assertThat(second).isEqualTo(first);
        // E o vídeo não é uma imagem parada: a rolagem muda os quadros.
        assertThat(first.stream().distinct().count()).isGreaterThan(50);
    }

    private static List<String> hashes(FrameCapturer capturer, String html) {
        List<String> hashes = new ArrayList<>();
        capturer.capture(html, png -> hashes.add(sha256(png)));
        return hashes;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ShowcaseData data() {
        return new ShowcaseData("Barbearia Navalha", "Barbearia", "Maringá", "PR", "BR", "Av. Brasil, 1234",
                "+5544999998888", "+55 44 99999-8888", true, null, null, null, null, "Corte e barba desde 2010",
                "Atendimento sem pressa, com hora marcada.",
                List.of(new ServiceItem("Corte", "Tesoura ou máquina", "R$ 45"), new ServiceItem("Barba", null, "R$ 35")),
                null, "pt-BR", new Theme("#1f2937", null, "#d4a017", ThemeMode.LIGHT, FontPair.FORTE),
                false, 0, 0, 2026);
    }
}
