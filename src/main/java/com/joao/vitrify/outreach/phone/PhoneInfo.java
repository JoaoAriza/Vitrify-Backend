package com.joao.vitrify.outreach.phone;

/**
 * Resultado da análise de um telefone (libphonenumber).
 *
 * @param e164           +5544999998888 — o formato gravado e usado nos links do WhatsApp
 * @param international  +55 44 99999-8888 — para exibir
 * @param type           MOBILE, FIXED_LINE, FIXED_LINE_OR_MOBILE, VOIP… (PhoneNumberType)
 * @param whatsappLikely celular (ou indistinguível de celular): provavelmente tem WhatsApp
 * @param region         país do número (pode diferir do país do cliente)
 * @param timeZone       fuso pelo prefixo, quando o número aponta para um fuso só
 */
public record PhoneInfo(
        boolean valid,
        String e164,
        String international,
        String type,
        boolean whatsappLikely,
        String region,
        String timeZone) {

    static PhoneInfo invalid() {
        return new PhoneInfo(false, null, null, null, false, null, null);
    }
}
