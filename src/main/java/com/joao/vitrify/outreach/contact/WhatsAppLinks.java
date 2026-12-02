package com.joao.vitrify.outreach.contact;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Link que abre a conversa com o lead: https://web.whatsapp.com/send?phone={e164 sem o +}&text={mensagem}.
 *
 * <p>Direto no WhatsApp Web (decisão de 2026-12-02): o wa.me, no computador, para numa página
 * intermediária ("Continuar para a conversa" → "usar o WhatsApp Web") — dois cliques e uma página
 * a mais em cada envio. O envio continua assistido: o link só preenche o texto, quem envia é o dono.
 * O botão de WhatsApp da vitrine é outro link (ShowcaseRenderer) e continua wa.me, porque quem
 * abre o site está no celular.
 */
public final class WhatsAppLinks {

    static final String WEB_SEND = "https://web.whatsapp.com/send?phone=";

    private WhatsAppLinks() {
    }

    public static String chat(String phoneE164, String message) {
        String digits = phoneE164.replaceAll("\\D", "");
        if (message == null || message.isBlank()) {
            return WEB_SEND + digits;
        }
        return WEB_SEND + digits + "&text=" + encode(message);
    }

    /**
     * URLEncoder é para formulário: troca espaço por "+", e o WhatsApp mostraria os "+" no
     * texto. Em query de URL o espaço é %20 — e um "+" de verdade já saiu como %2B.
     */
    static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
