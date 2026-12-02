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
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * HANDOFF §8: "mesmo HTML gera vídeos iguais (hash dos quadros)". Compara os quadros
 * (o que entra no FFmpeg), não o MP4: o determinismo que importa é o da captura.
 * Usa o Chromium de verdade.
 */
class FrameDeterminismTest {

    private static final String HTML = new ShowcaseRenderer(new ShowcaseFonts()).render(TemplateCode.MODERNO, data(),
            RenderMode.INLINE, null);

    private static FrameCapturer capturer;
    private static Frames reference;

    /** Cada captura leva dezenas de segundos: a de referência serve aos dois testes. */
    @BeforeAll
    static void captureOnce() {
        capturer = new FrameCapturer();
        reference = capture(HTML);
    }

    @AfterAll
    static void closeBrowser() {
        capturer.close();
    }

    @Test
    void mesmoHtmlGeraOsMesmosQuadros() {
        assertThat(reference.hashes()).hasSizeGreaterThanOrEqualTo(480); // 8 s × 60 fps, no mínimo
        assertThat(capture(HTML).hashes()).isEqualTo(reference.hashes());
        // E o vídeo não é uma imagem parada: a rolagem muda os quadros.
        assertThat(reference.hashes().stream().distinct().count()).isGreaterThan(50);
    }

    /**
     * No modelo moderno os cartões aparecem conforme a rolagem, e o lead tem que ver isso no
     * vídeo. Compara com a mesma página sem o efeito: muda durante a rolagem, e no rodapé (a
     * parada final do vídeo) nada pode ter ficado escondido.
     */
    @Test
    void oVideoMostraOsCartoesAparecendoETerminaComTudoNaTela() throws IOException {
        String withoutReveal = HTML.replace("@keyframes reveal ", "@keyframes desligado ");
        assertThat(withoutReveal).isNotEqualTo(HTML);

        Frames still = capture(withoutReveal);

        assertThat(reference.hashes()).hasSameSizeAs(still.hashes());
        long changed = IntStream.range(0, still.hashes().size())
                .filter(i -> !reference.hashes().get(i).equals(still.hashes().get(i))).count();
        assertThat(changed).as("quadros com algum cartão aparecendo").isGreaterThan(50);
        // Bytes iguais não dá para exigir: a suavização do texto muda um pouco em quem foi animado.
        assertThat(differentPixels(reference.last(), still.last())).as("pixels diferentes no último quadro")
                .isLessThan(0.005);
    }

    private record Frames(List<String> hashes, byte[] last) {
    }

    private static Frames capture(String html) {
        List<String> hashes = new ArrayList<>();
        byte[][] last = new byte[1][];
        capturer.capture(html, png -> {
            hashes.add(sha256(png));
            last[0] = png;
        });
        return new Frames(hashes, last[0]);
    }

    /** Fração dos pixels com diferença visível (mais de 16, de 255, em algum canal). */
    private static double differentPixels(byte[] one, byte[] other) throws IOException {
        BufferedImage a = ImageIO.read(new ByteArrayInputStream(one));
        BufferedImage b = ImageIO.read(new ByteArrayInputStream(other));
        assertThat(a.getWidth()).isEqualTo(b.getWidth());
        assertThat(a.getHeight()).isEqualTo(b.getHeight());
        long different = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                Color p = new Color(a.getRGB(x, y));
                Color q = new Color(b.getRGB(x, y));
                if (Math.abs(p.getRed() - q.getRed()) > 16 || Math.abs(p.getGreen() - q.getGreen()) > 16
                        || Math.abs(p.getBlue() - q.getBlue()) > 16) {
                    different++;
                }
            }
        }
        return (double) different / ((long) a.getWidth() * a.getHeight());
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
