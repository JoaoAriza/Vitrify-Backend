package com.joao.vitrify.shared.i18n;

import java.util.Map;
import java.util.Optional;

/**
 * Fuso pelo estado, onde nem o país nem o telefone dizem: na Austrália todo celular começa com +61 4,
 * seja de Sydney ou de Perth (3 horas de diferença). No Brasil, nos EUA e no Canadá o DDD resolve.
 */
public final class RegionTimeZones {

    /** Sigla (como vem do Google) e nome por extenso, sem acento nem maiúscula. */
    private static final Map<String, String> AUSTRALIA = Map.ofEntries(
            Map.entry("nsw", "Australia/Sydney"),
            Map.entry("new-south-wales", "Australia/Sydney"),
            Map.entry("act", "Australia/Sydney"),
            Map.entry("australian-capital-territory", "Australia/Sydney"),
            Map.entry("vic", "Australia/Melbourne"),
            Map.entry("victoria", "Australia/Melbourne"),
            Map.entry("tas", "Australia/Hobart"),
            Map.entry("tasmania", "Australia/Hobart"),
            Map.entry("qld", "Australia/Brisbane"),
            Map.entry("queensland", "Australia/Brisbane"),
            Map.entry("sa", "Australia/Adelaide"),
            Map.entry("south-australia", "Australia/Adelaide"),
            Map.entry("nt", "Australia/Darwin"),
            Map.entry("northern-territory", "Australia/Darwin"),
            Map.entry("wa", "Australia/Perth"),
            Map.entry("western-australia", "Australia/Perth"));

    private RegionTimeZones() {
    }

    public static Optional<String> find(String countryCode, String region) {
        if (!"AU".equals(countryCode) || region == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(AUSTRALIA.get(PlainText.slug(region, 60)));
    }
}
