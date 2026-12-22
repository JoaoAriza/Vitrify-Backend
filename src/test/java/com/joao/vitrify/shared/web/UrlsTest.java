package com.joao.vitrify.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UrlsTest {

    @ParameterizedTest
    @CsvSource({
        "padaria.com.br, https://padaria.com.br",
        "https://padaria.com.br/cardapio, https://padaria.com.br/cardapio",
        "http://padaria.com.br, http://padaria.com.br",
        "padaria.com.br:8080/x, https://padaria.com.br:8080/x",
    })
    void siteValidoViraLinkHttp(String raw, String expected) {
        assertThat(Urls.website(raw)).hasValue(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "JaVaScRiPt:alert(1)", "data:text/html,x", "mailto:a@b.c",
        "ftp://padaria.com.br", "localhost:8080", "padaria", "https://"})
    void esquemaPerigosoOuLinkSemDominioEhRecusado(String raw) {
        assertThat(Urls.website(raw)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "https://www.Padaria.com.br/loja?x=1, padaria.com.br",
        "http://padaria.com.br:8080, padaria.com.br",
        "padaria.com.br/cardapio, padaria.com.br",
        "https://loja.padaria.com.br/a?utm=a|b, loja.padaria.com.br",
        "https://minha_loja.wixsite.com/x, minha_loja.wixsite.com",
        "https://eu@padaria.pt/, padaria.pt",
        "https://müller-bau.de/, xn--mller-bau-q9a.de",
    })
    void dominioDoLink(String url, String expected) {
        assertThat(Urls.host(url)).hasValue(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "https://", "http://[::1]/"})
    void linkSemDominioLegivelNaoTemDominio(String url) {
        assertThat(Urls.host(url)).isEmpty();
    }

    @Test
    void dominioParaMostrarEhODigitadoPelaPessoa() {
        assertThat(Urls.displayHost("https://xn--mller-bau-q9a.de/")).hasValue("müller-bau.de");
        assertThat(Urls.sameHost("http://www.padaria.pt/x", "https://padaria.pt")).isTrue();
        assertThat(Urls.sameHost("https://padaria.pt", "https://outra.pt")).isFalse();
        assertThat(Urls.sameHost(null, null)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "@padaria.da.vila, https://www.instagram.com/padaria.da.vila",
        "padaria_da_vila, https://www.instagram.com/padaria_da_vila",
        "https://instagram.com/padaria, https://instagram.com/padaria",
        "www.instagram.com/padaria, https://www.instagram.com/padaria",
    })
    void instagramAceitaArrobaOuLinkDoPerfil(String raw, String expected) {
        assertThat(Urls.instagram(raw)).hasValue(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example/padaria", "javascript:alert(1)", "https://instagram.com.evil.example/x"})
    void instagramRecusaOutroDominio(String raw) {
        assertThat(Urls.instagram(raw)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "padariadavila, https://www.facebook.com/padariadavila",
        "https://m.facebook.com/padariadavila, https://m.facebook.com/padariadavila",
        "fb.com/padariadavila, https://fb.com/padariadavila",
    })
    void facebookAceitaNomeOuLink(String raw, String expected) {
        assertThat(Urls.facebook(raw)).hasValue(expected);
    }
}
