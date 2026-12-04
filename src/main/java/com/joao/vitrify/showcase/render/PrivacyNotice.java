package com.joao.vitrify.showcase.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * O aviso de privacidade do rodapé (RGPD/GDPR, art. 13): quem responde pelos dados, o que o site
 * faz, o que acontece com quem entra em contato, a base legal, os direitos e a quem reclamar.
 * Sai no idioma do cliente, com a lei e a autoridade do país dele.
 *
 * <p>Sem banner de cookies de propósito: a vitrine não grava nada no navegador, não tem script
 * nem formulário e não carrega nada de fora — não há o que consentir. Se um dia entrar mapa
 * embutido, análise de visitas ou formulário, este texto e essa decisão mudam.
 */
final class PrivacyNotice {

    /** Espaço Econômico Europeu: União Europeia + Islândia, Liechtenstein e Noruega. */
    static final Set<String> EEA = Set.of("AT", "BE", "BG", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FR", "GR",
            "HR", "HU", "IE", "IS", "IT", "LI", "LT", "LU", "LV", "MT", "NL", "NO", "PL", "PT", "RO", "SE", "SI", "SK");

    record Authority(String name, String url) {
    }

    /** Endereços conferidos em dez/2026. País do EEE fora daqui: a lista do comitê europeu. */
    static final Map<String, Authority> AUTHORITIES = Map.ofEntries(
            Map.entry("AT", new Authority("Datenschutzbehörde (DSB)", "https://dsb.gv.at/")),
            Map.entry("BE", new Authority("APD / GBA", "https://www.dataprotectionauthority.be/")),
            Map.entry("BR", new Authority("ANPD", "https://www.gov.br/anpd/")),
            Map.entry("CH", new Authority("EDÖB / PFPDT / IFPDT", "https://www.edoeb.admin.ch/")),
            // Na Alemanha quem atende empresas é a autoridade de cada estado.
            Map.entry("DE", new Authority("Datenschutzbehörden der Länder",
                    "https://www.bfdi.bund.de/DE/Service/Anschriften/Laender/Laender-node.html")),
            Map.entry("ES", new Authority("AEPD", "https://www.aepd.es/")),
            Map.entry("FR", new Authority("CNIL", "https://www.cnil.fr/")),
            Map.entry("GB", new Authority("ICO", "https://ico.org.uk/")),
            Map.entry("IE", new Authority("Data Protection Commission", "https://www.dataprotection.ie/")),
            Map.entry("IT", new Authority("Garante per la protezione dei dati personali",
                    "https://www.garanteprivacy.it/")),
            Map.entry("LU", new Authority("CNPD", "https://cnpd.public.lu/")),
            Map.entry("PL", new Authority("UODO", "https://uodo.gov.pl/")),
            Map.entry("PT", new Authority("CNPD", "https://www.cnpd.pt/")));

    private static final Authority EUROPEAN_BOARD =
            new Authority("EDPB", "https://www.edpb.europa.eu/about-edpb/our-members_en");

    private PrivacyNotice() {
    }

    /** Depois que {@code v} já tem contatos, cidade e links. */
    static ShowcaseView.Privacy of(ShowcaseData d, ShowcaseView v, Map<String, String> labels) {
        String place = Stream.of(d.address(), v.addressCity).filter(Objects::nonNull).collect(Collectors.joining(", "));
        String controller = Stream.of(d.businessName(), d.legalInfo(), place, v.phoneDisplay, v.email)
                .filter(Objects::nonNull).collect(Collectors.joining(" · "));

        List<String> paragraphs = new ArrayList<>();
        paragraphs.add(labels.get("privacySite"));
        String basis = basis(d.countryCode(), labels);
        paragraphs.add(labels.get("privacyContact") + (basis == null ? "" : " " + basis));
        String services = otherServices(v);
        if (!services.isEmpty()) {
            paragraphs.add(labels.get("privacyLinks").replace("{0}", services));
        }
        paragraphs.add(labels.get("privacyRights"));

        Authority authority = authority(d.countryCode());
        return new ShowcaseView.Privacy(labels.get(d.legalInfo() == null ? "privacy" : "privacyLegal"),
                labels.get("privacyController"), controller, List.copyOf(paragraphs),
                labels.get("privacyAuthority"), authority == null ? null : authority.name(),
                authority == null ? null : authority.url());
    }

    /** A Suíça não exige base legal no aviso; país sem lei mapeada fica só com os direitos. */
    private static String basis(String country, Map<String, String> labels) {
        if (EEA.contains(country)) {
            return labels.get("privacyBasisGdpr").replace("{0}", labels.get("gdpr"));
        }
        return switch (country) {
            case "GB" -> labels.get("privacyBasisGdpr").replace("{0}", "UK GDPR");
            case "BR" -> labels.get("privacyBasisLgpd");
            default -> null;
        };
    }

    static Authority authority(String country) {
        Authority own = AUTHORITIES.get(country);
        return own != null ? own : EEA.contains(country) ? EUROPEAN_BOARD : null;
    }

    /** Os serviços de outras empresas que este site liga (só link: nada é carregado deles). */
    private static String otherServices(ShowcaseView v) {
        List<String> services = new ArrayList<>();
        if (v.whatsappUrl != null) {
            services.add("WhatsApp");
        }
        if (v.mapsUrl != null || v.reviewsUrl != null) {
            services.add("Google Maps");
        }
        if (v.instagram != null) {
            services.add("Instagram");
        }
        if (v.facebook != null) {
            services.add("Facebook");
        }
        return String.join(", ", services);
    }
}
