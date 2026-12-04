package com.joao.vitrify.search.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.joao.vitrify.search.web.WebPresence.Page;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Do HTML de um desconhecido, o que serve para reconhecer o dono. */
class HtmlPageTest {

    private static Page parse(String html) {
        return HtmlPage.parse("https://save-h2o.com", html);
    }

    @Test
    void ficaOQueSeLeOsLinksEOQueOSiteDeclara() {
        Page page = parse("""
                <!doctype html><html><head><title>Save&nbsp;H2O
                 &amp; Co</title><style>.dublin{}</style>
                <meta name="viewport" content="width=device-width">
                <meta property='og:description' content='Waterless car cleaning'>
                <script>var city = "Cork";</script>
                <script type="application/ld+json">{"telephone":"+353871234567","sameAs":"https:\\/\\/instagram.com\\/saveh2o"}</script>
                </head><body><!-- <p>Galway</p> --><h1>We come <b>to you</b></h1>
                <svg><title>logo</title></svg><a class=x href="tel:+353 87 123 4567">Call</a>
                <a href='https://www.facebook.com/saveh2o'>f</a></body></html>""");

        assertThat(page.url()).isEqualTo("https://save-h2o.com");
        assertThat(page.title()).isEqualTo("Save H2O & Co");
        assertThat(page.text()).contains("Waterless car cleaning", "We come to you", "tel:+353 87 123 4567",
                        "https://www.facebook.com/saveh2o", "\"telephone\":\"+353871234567\"", "https://instagram.com/saveh2o")
                .doesNotContain("Cork", "Galway", "dublin", "logo", "device-width");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<", "<title", "<title>sem fim", "<script>sem fim", "<!-- sem fim", "a < b > c", "</", "<a href='",
            "texto puro"})
    void htmlTortoNaoQuebra(String html) {
        assertThatCode(() -> parse(html)).doesNotThrowAnyException();
    }

    /** Milhares de tags que nunca fecham: uma passada só, sem voltar ao começo. */
    @Test
    void htmlFeitoParaTravarNaoTrava() {
        long start = System.nanoTime();

        parse("<script ".repeat(250_000));
        parse("<script></".repeat(200_000));
        parse("<a href=\"".repeat(200_000));

        assertThat(System.nanoTime() - start).isLessThan(5_000_000_000L);
        assertThat(parse("x ".repeat(500_000)).text().length()).isLessThanOrEqualTo(HtmlPage.MAX_CHARS);
    }
}
