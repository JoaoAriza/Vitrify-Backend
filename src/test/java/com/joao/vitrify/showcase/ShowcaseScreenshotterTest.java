package com.joao.vitrify.showcase;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.showcase.ShowcaseScreenshotter.Device;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Vitrine comprida: o endereço fica no fim da página e não pode sumir da imagem. */
class ShowcaseScreenshotterTest {

    private static final ShowcaseScreenshotter SCREENSHOTTER = new ShowcaseScreenshotter();
    private static final int BLUE = 0xFF0000FF;

    @AfterAll
    static void close() throws InterruptedException {
        SCREENSHOTTER.destroy();
    }

    /** Uma página desta altura, com os últimos 100 px azuis. */
    private static BufferedImage capture(int height, Device device) throws IOException {
        String html = """
                <!doctype html><meta name="viewport" content="width=device-width">
                <body style="margin:0"><div style="height:%dpx"></div><div style="height:100px;background:#00f"></div>"""
                .formatted(height - 100);
        return ImageIO.read(new ByteArrayInputStream(SCREENSHOTTER.capture(html, device)));
    }

    private static int lastPixel(BufferedImage image) {
        return image.getRGB(image.getWidth() / 2, image.getHeight() - 10);
    }

    @Test
    void paginaNormalSaiEm2x() throws IOException {
        BufferedImage image = capture(6000, Device.MOBILE);

        assertThat(image.getWidth()).isEqualTo(780);
        assertThat(image.getHeight()).isEqualTo(12_000);
    }

    @Test
    void paginaCompridaSaiInteiraEmEscalaMenor() throws IOException {
        // O caso real: 18 serviços dão 7.900 px, e o corte era em 7.000.
        BufferedImage image = capture(7900, Device.MOBILE);

        assertThat(image.getHeight()).isBetween(13_500, ShowcaseScreenshotter.MAX_PIXEL_HEIGHT);
        assertThat(image.getWidth()).isBetween(680, 700);
        assertThat(lastPixel(image)).isEqualTo(BLUE);
    }

    @Test
    void noDesktopTambemVaiAteOFim() throws IOException {
        BufferedImage image = capture(9000, Device.DESKTOP);

        assertThat(image.getWidth()).isEqualTo(1440);
        assertThat(image.getHeight()).isEqualTo(9000);
        assertThat(lastPixel(image)).isEqualTo(BLUE);
    }

    @Test
    void soCortaOQueNaoCabeNemEm1x() throws IOException {
        BufferedImage image = capture(15_000, Device.MOBILE);

        assertThat(image.getWidth()).isEqualTo(390);
        assertThat(image.getHeight()).isEqualTo(ShowcaseScreenshotter.MAX_PIXEL_HEIGHT);
    }

    @ParameterizedTest
    @CsvSource({"844, 2, 2", "7000, 2, 2", "7001, 2, 1.99", "14000, 2, 1", "20000, 2, 1", "14000, 1, 1", "20000, 1, 1"})
    void aMaiorEscalaEmQueCabe(int pageHeight, double scale, double expected) {
        assertThat(ShowcaseScreenshotter.fittingScale(pageHeight, scale)).isEqualTo(expected);
    }
}
