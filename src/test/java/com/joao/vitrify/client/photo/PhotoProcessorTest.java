package com.joao.vitrify.client.photo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** O ImageIO do JDK não lê WebP: quem lê é o plugin TwelveMonkeys (imageio-webp). */
class PhotoProcessorTest {

    private final PhotoProcessor processor = new PhotoProcessor();

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        // WebP 1×1 com perdas (VP8)
        "UklGRiQAAABXRUJQVlA4IBgAAAAwAQCdASoBAAEAAwA0JaQAA3AA/vuUAAA=",
        // WebP 1×1 sem perdas (VP8L)
        "UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==",
    })
    void webpViraJpeg(String base64) {
        byte[] webp = Base64.getDecoder().decode(base64);
        assertThat(ImageFormat.detect(webp)).hasValue(ImageFormat.WEBP);

        PhotoProcessor.Processed processed = processor.process(webp);

        assertThat(ImageFormat.detect(processed.jpeg())).hasValue(ImageFormat.JPEG);
        assertThat(processed.width()).isEqualTo(1);
        assertThat(processed.height()).isEqualTo(1);
    }

    @Test
    void cabecalhoRiffQueNaoEhWebpNaoPassa() {
        byte[] wav = "RIFF\u0000\u0000\u0000\u0000WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1);
        assertThat(ImageFormat.detect(wav)).isEmpty();
    }
}
