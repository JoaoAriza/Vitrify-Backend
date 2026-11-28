package com.joao.vitrify.outreach.contact;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** https://wa.me/{e164 sem o +}?text={mensagem} (HANDOFF §4.5). */
public final class WhatsAppLinks {

    private WhatsAppLinks() {
    }

    public static String chat(String phoneE164, String message) {
        String digits = phoneE164.replaceAll("\\D", "");
        if (message == null || message.isBlank()) {
            return "https://wa.me/" + digits;
        }
        return "https://wa.me/" + digits + "?text=" + encode(message);
    }

    /**
     * URLEncoder é para formulário: troca espaço por "+", e o WhatsApp mostraria os "+" no
     * texto. Em query de URL o espaço é %20 — e um "+" de verdade já saiu como %2B.
     */
    static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
