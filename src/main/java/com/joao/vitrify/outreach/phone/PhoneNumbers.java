package com.joao.vitrify.outreach.phone;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberToTimeZonesMapper;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberType;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Telefone → E.164 + tipo (HANDOFF §4.5). No Brasil muita ficha do Google tem fixo:
 * FIXED_LINE vira o aviso "provável fixo, sem WhatsApp" (o cadastro permite forçar).
 */
@Service
public class PhoneNumbers {

    private static final Set<PhoneNumberType> WHATSAPP_LIKELY =
            Set.of(PhoneNumberType.MOBILE, PhoneNumberType.FIXED_LINE_OR_MOBILE);

    private final PhoneNumberUtil util = PhoneNumberUtil.getInstance();
    private final PhoneNumberToTimeZonesMapper timeZones = PhoneNumberToTimeZonesMapper.getInstance();

    /**
     * @param raw         como foi digitado ("(44) 99999-8888", "+351 912 345 678"…)
     * @param countryCode país do cliente, usado quando o número não tem +DDI
     */
    public PhoneInfo inspect(String raw, String countryCode) {
        if (raw == null || raw.isBlank() || countryCode == null) {
            return PhoneInfo.invalid();
        }
        PhoneNumber number;
        try {
            number = util.parse(raw, countryCode.toUpperCase(Locale.ROOT));
        } catch (NumberParseException e) {
            return PhoneInfo.invalid();
        }
        if (!util.isValidNumber(number)) {
            return PhoneInfo.invalid();
        }

        PhoneNumberType type = util.getNumberType(number);
        List<String> zones = timeZones.getTimeZonesForNumber(number).stream()
                .filter(zone -> !zone.equals(PhoneNumberToTimeZonesMapper.getUnknownTimeZone()))
                .toList();

        return new PhoneInfo(
                true,
                util.format(number, PhoneNumberFormat.E164),
                util.format(number, PhoneNumberFormat.INTERNATIONAL),
                type.name(),
                WHATSAPP_LIKELY.contains(type),
                util.getRegionCodeForNumber(number),
                zones.size() == 1 ? zones.getFirst() : null);
    }

    /** Para exibir um número já gravado em E.164. */
    public String formatInternational(String e164) {
        PhoneInfo info = inspect(e164, "ZZ");
        return info.valid() ? info.international() : e164;
    }

    /**
     * O final do número, sem DDI nem zero de tronco: "+353 87 123 4567" → "71234567". É a parte que
     * aparece igual em qualquer jeito de escrever o telefone numa página. null se for inválido.
     */
    public String lastDigits(String raw, String countryCode) {
        if (!inspect(raw, countryCode).valid()) {
            return null;
        }
        try {
            String national = util.getNationalSignificantNumber(util.parse(raw, countryCode.toUpperCase(Locale.ROOT)));
            return national.substring(Math.max(0, national.length() - 8));
        } catch (NumberParseException e) {
            return null;
        }
    }

    public static boolean isWhatsappLikely(String phoneType) {
        return phoneType != null && WHATSAPP_LIKELY.stream().anyMatch(t -> t.name().equals(phoneType));
    }
}
