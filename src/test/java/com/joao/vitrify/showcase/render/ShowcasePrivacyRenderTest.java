package com.joao.vitrify.showcase.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.showcase.TemplateCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Aviso de privacidade (RGPD/GDPR), informações legais, seleção de texto e o que sai na cidade. */
class ShowcasePrivacyRenderTest {

    private static final List<String> LOCALES = List.of("en", "es", "fr", "it", "de", "pt-PT", "pt-BR", "pl");

    private final ShowcaseRenderer renderer = new ShowcaseRenderer(new ShowcaseFonts());

    static ShowcaseData in(String country, String locale, String legalInfo) {
        ShowcaseData d = ShowcaseRendererTest.data(false, locale, "Navalha");
        return new ShowcaseData(d.businessName(), d.category(), d.city(), d.region(), country, d.address(),
                d.phoneE164(), d.phoneDisplay(), d.whatsappEnabled(), d.email(), d.website(), d.instagram(),
                d.facebook(), d.tagline(), d.about(), d.services(), d.openingHours(), d.locale(), d.theme(),
                false, 0, 0, d.year(), d.amenities(), null, null, null, null, null, legalInfo);
    }

    private String render(TemplateCode template, ShowcaseData data) {
        return renderer.render(template, data, RenderMode.INLINE, null);
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void osTresModelosTemOAvisoNoRodape(TemplateCode template) {
        String html = render(template, in("PT", "pt-PT", null));

        assertThat(html).contains("<details class=\"privacy\" id=\"privacidade\">", "<summary>Privacidade</summary>",
                // Quem responde pelos dados, com os contatos.
                "Navalha · Av. Brasil, 1234 — Zona 7, Maringá · PR · +55 44 99999-8888 · contato@navalha.com.br",
                "não utiliza cookies", "alíneas b) e f), do RGPD", "WhatsApp, Google Maps, Instagram abrem",
                "pode opor-se à sua utilização", "href=\"https://www.cnpd.pt/\"", ">CNPD</a>");
        assertThat(html.indexOf("class=\"footer\"")).isLessThan(html.indexOf("class=\"privacy\""));
        assertThat(html).doesNotContain("{0}").doesNotContainPattern("\\sth:[a-z-]+=");
    }

    @Test
    void oQueOAvisoDizDoSiteEVerdade() {
        // "Não usa cookies, não faz rastreamento e não tem formulários": se um dia isto quebrar,
        // o texto do aviso (e talvez a necessidade de um banner de cookies) tem que mudar junto.
        for (TemplateCode template : TemplateCode.values()) {
            String html = render(template, in("DE", "de", null));

            assertThat(html).doesNotContainIgnoringCase("<script").doesNotContainIgnoringCase("<form")
                    .doesNotContainIgnoringCase("<iframe").doesNotContainIgnoringCase("<input")
                    .contains("default-src 'none'", "form-action 'none'");
        }
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "IE, en, 'and (f) GDPR', Data Protection Commission",
        "GB, en, 'and (f) UK GDPR', ICO",
        "DE, de, 'lit. b und f DSGVO', Datenschutzbehörden der Länder",
        "FR, fr, 'du RGPD', CNIL",
        "ES, es, 'del RGPD', AEPD",
        "IT, it, 'del GDPR', Garante per la protezione dei dati personali",
        "PL, pl, 'lit. b i f RODO', UODO",
        "BR, pt-BR, 'da LGPD', ANPD",
        // Sem país na lista, mas dentro do RGPD: a relação do comitê europeu.
        "NL, en, 'and (f) GDPR', EDPB",
        // Suíça: lei própria, que não pede a base legal no aviso.
        "CH, de, -, EDÖB / PFPDT / IFPDT",
        "US, en, -, -"})
    void leiEAutoridadeDoPais(String country, String locale, String law, String authority) {
        String html = render(TemplateCode.MODERNO, in(country, locale, null));
        // Como sai no HTML: "l'autorité" com o apóstrofo escapado.
        String authorityLabel = ShowcaseLabels.forLocale(locale).get("privacyAuthority").replace("'", "&#39;");

        if (law != null) {
            assertThat(html).contains(law);
        } else {
            assertThat(html).doesNotContain("GDPR", "DSGVO", "LGPD");
        }
        if (authority != null) {
            assertThat(html).contains(">" + authority + "</a>", authorityLabel);
        } else {
            assertThat(html).doesNotContain(authorityLabel);
        }
    }

    @Test
    void textosEmTodosOsIdiomasSemSobraDoIngles() {
        Map<String, String> english = ShowcaseLabels.forLocale("en");
        for (String locale : LOCALES) {
            Map<String, String> labels = ShowcaseLabels.forLocale(locale);
            for (String key : List.of("privacyLegal", "privacyController", "privacySite", "privacyContact",
                    "privacyBasisGdpr", "privacyBasisLgpd", "privacyLinks", "privacyRights", "privacyAuthority")) {
                assertThat(labels.get(key)).as(locale + " " + key).isNotBlank();
                if (!locale.equals("en")) {
                    assertThat(labels.get(key)).as(locale + " " + key).isNotEqualTo(english.get(key));
                }
            }
            assertThat(labels.get("privacyBasisGdpr")).as(locale).contains("{0}");
            assertThat(labels.get("privacyLinks")).as(locale).contains("{0}");
        }
    }

    @Test
    void autoridadesSoHttps() {
        assertThat(PrivacyNotice.AUTHORITIES.values()).allSatisfy(a -> {
            assertThat(a.url()).startsWith("https://");
            assertThat(a.name()).isNotBlank();
        });
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void informacoesLegaisNoRodapeENoAviso(TemplateCode template) {
        String html = render(template, in("DE", "de", "Navalha GmbH · HRB 12345 · USt-IdNr. DE123456789"));

        assertThat(html).contains("<summary>Impressum und Datenschutz</summary>",
                "class=\"footer-legal\">Navalha GmbH · HRB 12345 · USt-IdNr. DE123456789<",
                "Navalha · Navalha GmbH · HRB 12345");
        assertThat(render(template, in("DE", "de", null))).contains("<summary>Datenschutz</summary>")
                .doesNotContain("class=\"footer-legal\"");
    }

    @Test
    void informacoesLegaisSaemEscapadas() {
        String html = render(TemplateCode.CLASSICO, in("PT", "pt-PT", ShowcaseRendererTest.XSS));

        assertThat(html).doesNotContainIgnoringCase("<script").doesNotContain("<img src=x", "\"><img")
                .contains("&lt;script&gt;alert(");
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void clicarNoTextoNaoPintaDeAzul(TemplateCode template) {
        String css = renderer.exportStylesheet(template, in("BR", "pt-BR", null));

        assertThat(css).containsPattern("(?s)body \\{[^}]*-webkit-user-select: none;\\s+user-select: none;")
                // O visitante ainda copia telefone, e-mail, endereço e o rodapé — nas cores do site.
                .contains(".contact-list, .footer { -webkit-user-select: text; user-select: text; }",
                        "::selection { background: var(--primary); color: var(--on-primary); }");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "Maringá, PR, Maringá · PR", "Dublin, D, Dublin", "Lisboa, Lisboa, Lisboa", "Łódź, lodz, Łódź",
        "Dublin, County Dublin, Dublin · County Dublin", "Birmingham, -, Birmingham"})
    void regiaoSoQuandoDizAlgo(String city, String region, String expected) {
        assertThat(ShowcaseRenderer.cityLine(city, region)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "Av. Afonso III 71 B, 1900-042 Lisboa | Lisboa | true",
        "57 New North Road, Eden Terrace, Auckland 1021 | Auckland | true",
        "4 Lavitt's Quay, Centre, Cork, T12 DH7Y | Cork | true",
        "Żwirki 1C, 90-448 Łódź | Lodz | true",
        "R. Afonso Pena, 1809 D - Bela Vista, Chapecó - SC | Chapecó | true",
        "Av. Brasil, 1234 — Zona 7 | Maringá | false",
        "R. Maringá, 50 | Maringá | false",
        "12 High Street, Corkscrew Lane | Cork | false",
        "- | Cork | false"})
    void oEnderecoJaDizACidade(String address, String city, boolean expected) {
        assertThat(ShowcaseRenderer.hasCity(address, city)).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void aCidadeNaoSeRepeteEmbaixoDoEndereco(TemplateCode template) {
        ShowcaseData d = in("PT", "pt-PT", null);
        String cityBelow = "<span class=\"muted\">Maringá · PR</span>";

        assertThat(render(template, d)).contains(cityBelow);
        String full = render(template, ShowcaseRendererTest.withAddress(d, "Av. Brasil, 1234, 87013-000 Maringá"));
        assertThat(full).doesNotContain(cityBelow)
                .contains("<span>Av. Brasil, 1234, 87013-000 Maringá</span>",
                        "Navalha · Av. Brasil, 1234, 87013-000 Maringá · +55 44");
        // Sem endereço, a cidade fica no lugar dele.
        assertThat(render(template, ShowcaseRendererTest.withAddress(d, null))).contains("<span>Maringá · PR</span>");
    }

    @ParameterizedTest
    @CsvSource({"en, GB, Toilets, Takeaway", "en, IE, Toilets, Takeaway", "en, AU, Toilets, Takeaway",
                "en, NZ, Toilets, Takeaway", "en, US, Restroom, Takeout", "en, NL, Restroom, Takeout",
                "pt-PT, GB, Casa de banho, Take-away"})
    void inglesDoPaisDoCliente(String locale, String country, String restroom, String takeout) {
        Map<String, String> labels = ShowcaseLabels.forClient(locale, country);

        assertThat(labels).containsEntry("amenity.RESTROOM", restroom).containsEntry("amenity.TAKEOUT", takeout)
                // Só algumas palavras mudam: o resto vem do arquivo do idioma.
                .containsOnlyKeys(ShowcaseLabels.forLocale(locale).keySet());
    }

    @Test
    void categoriaDaListaSaiNoIdiomaDoSite() {
        ShowcaseData wash = ShowcaseServicesRenderTest.withServices("Lava-rápido", "en", List.of());

        assertThat(render(TemplateCode.MODERNO, wash)).contains("<span class=\"chip\">Car wash</span>")
                .doesNotContain("Lava-rápido");
    }
}
