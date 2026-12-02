package com.joao.vitrify.outreach.contact;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

/** HANDOFF §8: montagem do link da conversa (encoding) — direto no WhatsApp Web. */
class WhatsAppLinksTest {

    /** O texto do parâmetro "text", decodificado, como o WhatsApp Web vai preencher. */
    static String textParam(String url) {
        return Arrays.stream(URI.create(url).getRawQuery().split("&"))
                .filter(p -> p.startsWith("text="))
                .map(p -> URLDecoder.decode(p.substring("text=".length()), StandardCharsets.UTF_8))
                .findFirst()
                .orElseThrow(() -> new AssertionError("sem text= em " + url));
    }

    @Test
    void abreDiretoNoWhatsappWebSemAPaginaDoWaMe() {
        String url = WhatsAppLinks.chat("+5544999998888", "Olá! Tudo bem?");

        assertThat(url).isEqualTo("https://web.whatsapp.com/send?phone=5544999998888&text=Ol%C3%A1%21%20Tudo%20bem%3F");
        assertThat(url).doesNotContain("wa.me", "+");
    }

    @Test
    void maisDeVerdadeVira2BEQuebraDeLinha0A() {
        String url = WhatsAppLinks.chat("+5544999998888", "1+1\nfim");

        assertThat(url).endsWith("&text=1%2B1%0Afim");
    }

    @Test
    void semMensagemSoAbreAConversa() {
        assertThat(WhatsAppLinks.chat("+351912345678", "")).isEqualTo("https://web.whatsapp.com/send?phone=351912345678");
        assertThat(WhatsAppLinks.chat("+351912345678", null)).isEqualTo("https://web.whatsapp.com/send?phone=351912345678");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // os textos de V3 em pt-BR, es e en (com {{meuNome}} e {{estabelecimento}} já trocados)
        "Olá! Tudo bem? Meu nome é João e desenvolvo sites para negócios locais. Vi o perfil de Padaria da Vila no Google Maps e preparei, sem compromisso, uma prévia de como poderia ficar o site de vocês — segue a imagem.",
        "¡Hola! ¿Qué tal? Me llamo João y hago sitios web para negocios locales. Vi el perfil de Panadería Sol en Google Maps — les envío la imagen.",
        "Hi! I'm João and I build websites for local businesses. I came across Joe's Diner on Google Maps — here's the image. Would you like to see more?",
        "Bonjour ! J'ai vu la fiche de L'Épi d'Or — voici l'image. Voulez-vous en voir plus ?",
        "Cześć! Tworzę strony dla lokalnych firm. Oto podgląd strony dla Piekarnia Złoty Kłos — ą ć ę ł ń ó ś ź ż.",
        "Emoji 🍞 & símbolos: 100% #1 ?=&",
    })
    void oTextoQueChegaNoWhatsappEhExatamenteOEnviado(String message) {
        String url = WhatsAppLinks.chat("+5544999998888", message);

        assertThat(textParam(url)).isEqualTo(message);
        // URI válida, sem caractere que o navegador precise "consertar"; o & e o = do texto viram %26 e %3D
        assertThat(url).matches("https://web\\.whatsapp\\.com/send\\?phone=\\d+&text=[A-Za-z0-9%._~*\\-]+");
    }
}
