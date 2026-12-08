package com.joao.vitrify.showcase.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.client.Amenity;
import com.joao.vitrify.client.ServiceItem;
import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.client.theme.FontPair;
import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.client.theme.ThemeMode;
import com.joao.vitrify.showcase.TemplateCode;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Render dos 3 modelos sem subir o Spring (HANDOFF §4.4 e regra 6). */
class ShowcaseRendererTest {

    static final String XSS = "<script>alert('x')</script>\"><img src=x onerror=alert(1)>";

    private final ShowcaseRenderer renderer = new ShowcaseRenderer(new ShowcaseFonts());

    static ShowcaseData data(boolean photo, String locale, String name) {
        Map<Weekday, List<TimeRange>> hours = new EnumMap<>(Weekday.class);
        for (Weekday day : List.of(Weekday.MON, Weekday.TUE, Weekday.WED, Weekday.THU, Weekday.FRI)) {
            hours.put(day, List.of(new TimeRange("09:00", "12:00"), new TimeRange("14:00", "19:00")));
        }
        hours.put(Weekday.SAT, List.of(new TimeRange("08:00", "13:00")));
        hours.put(Weekday.SUN, List.of());
        return new ShowcaseData(name, "Barbearia", "Maringá", "PR", "BR", "Av. Brasil, 1234 — Zona 7",
                "+5544999998888", "+55 44 99999-8888", true, "contato@navalha.com.br",
                "https://navalha.com.br", "https://www.instagram.com/barbearia.navalha", null,
                "Corte e barba desde 2010",
                "Atendimento sem pressa, com hora marcada.\n\nCafé e cerveja gelada enquanto você espera.",
                List.of(new ServiceItem("Corte", "Tesoura ou máquina", "R$ 45"),
                        new ServiceItem("Barba", null, "R$ 35"),
                        new ServiceItem("Corte + barba", "O combo da casa", "R$ 70")),
                hours, locale, new Theme("#1f2937", "#111827", "#d4a017", ThemeMode.LIGHT, FontPair.FORTE),
                photo, photo ? 1200 : 0, photo ? 800 : 0, 2026);
    }

    static ShowcaseData withAddress(ShowcaseData d, String address) {
        return new ShowcaseData(d.businessName(), d.category(), d.city(), d.region(), d.countryCode(), address,
                d.phoneE164(), d.phoneDisplay(), d.whatsappEnabled(), d.email(), d.website(), d.instagram(),
                d.facebook(), d.tagline(), d.about(), d.services(), d.openingHours(), d.locale(), d.theme(),
                false, 0, 0, d.year());
    }

    static byte[] photo() throws IOException {
        BufferedImage image = new BufferedImage(1200, 800, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setPaint(new java.awt.GradientPaint(0, 0, new Color(60, 40, 30), 1200, 800, new Color(200, 160, 90)));
        g.fillRect(0, 0, 1200, 800);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void rendeComESemFotoEGravaParaInspecao(TemplateCode template) throws IOException {
        for (boolean withPhoto : new boolean[] {true, false}) {
            String html = renderer.render(template, data(withPhoto, "pt-BR", "Barbearia Navalha"),
                    RenderMode.INLINE, withPhoto ? photo() : null);

            assertThat(html).startsWith("<!DOCTYPE html>").contains("<html lang=\"pt-BR\">");
            assertThat(html).contains("Barbearia Navalha", "Corte + barba", "R$ 70", "Segunda-feira", "Fechado");
            assertThat(html).contains("https://wa.me/5544999998888?text=Ol%C3%A1%21%20Vi%20o%20site");
            assertThat(html).doesNotContainPattern("\\sth:[a-z-]+=");
            if (withPhoto) {
                assertThat(html).contains("data:image/jpeg;base64,");
            } else {
                assertThat(html).doesNotContain("data:image/jpeg").contains("<svg");
            }
            Path out = Path.of("target", "showcase-preview", template.code() + (withPhoto ? "-foto" : "-sem-foto") + ".html");
            Files.createDirectories(out.getParent());
            Files.writeString(out, html, StandardCharsets.UTF_8);
        }
    }

    /**
     * O caso que mais importa: lead importado do Maps — sem "Sobre", slogan nem serviços, mas
     * com as comodidades da aba "Sobre" do Google, a nota e o horário.
     */
    static ShowcaseData mapsLead(String locale) {
        Map<Weekday, List<TimeRange>> hours = new EnumMap<>(Weekday.class);
        for (Weekday day : List.of(Weekday.MON, Weekday.TUE, Weekday.WED, Weekday.THU, Weekday.FRI, Weekday.SAT)) {
            hours.put(day, List.of(new TimeRange("06:30", "20:00")));
        }
        hours.put(Weekday.SUN, List.of(new TimeRange("07:00", "12:30")));
        return new ShowcaseData("Delicias Da Mari", "Padaria", "Chapecó", "SC", "BR",
                "R. Afonso Pena, 1809 D - Bela Vista", "+5549989108689", "+55 49 98910-8689", true, null, null, null,
                null, null, null, List.of(), hours, locale,
                new Theme("#b45309", null, null, ThemeMode.LIGHT, FontPair.MODERNA), false, 0, 0, 2026,
                List.of(Amenity.DINE_IN, Amenity.TAKEOUT, Amenity.DELIVERY, Amenity.BREAKFAST, Amenity.COFFEE,
                        Amenity.DESSERT, Amenity.WHEELCHAIR_ENTRANCE, Amenity.WHEELCHAIR_RESTROOM,
                        Amenity.WHEELCHAIR_PARKING, Amenity.CREDIT_CARD, Amenity.DEBIT_CARD, Amenity.NFC),
                new BigDecimal("4.7"), 443, "https://maps.google.com/?cid=123");
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void leadDoMapsGanhaDestaquesComodidadesENotaDoGoogle(TemplateCode template) throws IOException {
        String html = renderer.render(template, mapsLead("pt-BR"), RenderMode.INLINE, null);

        // Destaques: nota, como atende, dias abertos, pagamento (os 4 primeiros da lista).
        assertThat(html).contains("4,7 no Google", "443 avaliações no Google", "Do seu jeito",
                "Entrega · Para viagem · Refeição no local", "Aberto todos os dias", "Formas de pagamento");
        // Comodidades por grupo, como na aba "Sobre" do Maps.
        assertThat(html).contains("Comodidades", "Opções de serviço", "No cardápio", "Café da manhã",
                "Acessibilidade", "Entrada acessível para cadeira de rodas", "Pagamento por aproximação");
        // Nota com o link para as avaliações no próprio Google (os textos não são copiados).
        assertThat(html).contains("Ver avaliações no Google", "href=\"https://maps.google.com/?cid=123\"",
                "Nota e número de avaliações do Google.");
        assertThat(html).doesNotContainPattern("\\sth:[a-z-]+=");
        Path out = Path.of("target", "showcase-preview", template.code() + "-lead-do-maps.html");
        Files.createDirectories(out.getParent());
        Files.writeString(out, html, StandardCharsets.UTF_8);
    }

    @Test
    void comidaChamaOsServicosDeCardapioEOsOutrosDeServicos() {
        ShowcaseData padaria = mapsLead("pt-BR");
        ShowcaseData comCardapio = new ShowcaseData(padaria.businessName(), "Padaria", padaria.city(),
                padaria.region(), "BR", padaria.address(), padaria.phoneE164(), padaria.phoneDisplay(), true, null,
                null, null, null, null, null, List.of(new ServiceItem("Brigadeiro", null, "R$ 4")),
                padaria.openingHours(), "pt-BR", padaria.theme(), false, 0, 0, 2026, null, null, null, null);

        assertThat(renderer.render(TemplateCode.MODERNO, comCardapio, RenderMode.INLINE, null))
                .contains(">Cardápio<").contains("Brigadeiro");
        assertThat(renderer.render(TemplateCode.MODERNO, data(false, "pt-BR", "Barbearia Navalha"),
                RenderMode.INLINE, null)).contains(">Serviços<").doesNotContain("Cardápio");
    }

    @Test
    void versaoAntigaSemOsDadosDoGoogleContinuaRenderizando() {
        // Snapshot gerado antes das comodidades: os campos novos vêm nulos.
        String html = renderer.render(TemplateCode.CLASSICO, data(false, "pt-BR", "Barbearia Navalha"),
                RenderMode.INLINE, null);

        assertThat(html).doesNotContain("id=\"comodidades\"", "avaliações no Google", "id=\"avaliacoes\"")
                .contains("Atendimento rápido"); // os destaques saem do que houver (horário, WhatsApp)
    }

    @Test
    void estrelasDaNota() {
        assertThat(ShowcaseRenderer.stars(4.7)).containsExactly("ui-star", "ui-star", "ui-star", "ui-star", "ui-star-half");
        assertThat(ShowcaseRenderer.stars(4.8)).containsOnly("ui-star");
        assertThat(ShowcaseRenderer.stars(3.0)).containsExactly("ui-star", "ui-star", "ui-star", "ui-star-empty", "ui-star-empty");
    }

    @ParameterizedTest
    @CsvSource({"en", "es", "fr", "it", "de", "pt-PT", "pt-BR", "pl"})
    void comodidadesEDestaquesEmTodosOsIdiomas(String locale) {
        String html = renderer.render(TemplateCode.MODERNO, mapsLead(locale), RenderMode.INLINE, null);

        assertThat(html).doesNotContain("amenity.", "amenityGroup.", "hlRatingTitle", "null");
        Map<String, String> labels = ShowcaseLabels.forLocale(locale);
        for (Amenity amenity : Amenity.values()) {
            assertThat(labels.get("amenity." + amenity.name())).as(locale + " " + amenity).isNotBlank();
        }
        for (Amenity.Group group : Amenity.Group.values()) {
            assertThat(labels.get("amenityGroup." + group.name())).as(locale + " " + group).isNotBlank();
        }
        assertThat(labels.get("hlComeToYouText")).as(locale).isNotBlank().isNotEqualTo(labels.get("hlVisitText"));
    }

    /** Em italiano, "Comodidades" saía como "Servizi", igual ao título dos serviços: a página tinha dois "Servizi". */
    @ParameterizedTest
    @CsvSource({"en", "es", "fr", "it", "de", "pt-PT", "pt-BR", "pl"})
    void nenhumTituloDeSecaoSeRepeteEmNenhumIdioma(String locale) {
        ShowcaseData m = mapsLead(locale);
        ShowcaseData barber = new ShowcaseData(m.businessName(), "Barbearia", m.city(), m.region(), m.countryCode(),
                m.address(), m.phoneE164(), m.phoneDisplay(), m.whatsappEnabled(), m.email(), m.website(),
                m.instagram(), m.facebook(), m.tagline(), "Sobre a barbearia.",
                List.of(new ServiceItem("Corte", "Clássico ou moderno.", null)), m.openingHours(), locale, m.theme(),
                m.hasPhoto(), m.photoWidth(), m.photoHeight(), m.year(), m.amenities(), m.googleRating(),
                m.googleRatingCount(), m.googleMapsUri(), m.media(), m.testimonials(), m.legalInfo(),
                m.servesAtCustomer());
        Map<String, String> labels = ShowcaseLabels.forLocale(locale);
        Pattern heading = Pattern.compile("<h2[^>]*>([^<]+)</h2>");

        for (TemplateCode template : TemplateCode.values()) {
            String html = renderer.render(template, barber, RenderMode.INLINE, null);
            List<String> titles = heading.matcher(html).results().map(r -> r.group(1).trim()).toList();

            assertThat(titles).as(locale + " " + template)
                    .contains(labels.get("services"), labels.get("amenities"))
                    .doesNotHaveDuplicates();
        }
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void dadoDoClienteSaiEscapadoENaoHaNenhumScript(TemplateCode template) {
        ShowcaseData base = data(false, "pt-BR", XSS);
        ShowcaseData hostile = new ShowcaseData(XSS, XSS, XSS, XSS, "BR", XSS, base.phoneE164(), XSS, true,
                null, null, null, null, XSS, XSS, List.of(new ServiceItem(XSS, XSS, XSS)), base.openingHours(),
                "pt-BR", base.theme(), false, 0, 0, 2026);

        String html = renderer.render(template, hostile, RenderMode.INLINE, null);

        assertThat(html).doesNotContainIgnoringCase("<script").doesNotContain("<img src=x");
        // O payload aparece, mas só como texto: os sinais viram entidades.
        assertThat(html).contains("&lt;script&gt;", "&lt;img src=x onerror=alert(1)&gt;");
        // As aspas do payload não fecham o atributo (title/description/alt): viram &quot;.
        assertThat(html).doesNotContain("\"><img").contains("&quot;&gt;&lt;img");
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void inlineNaoBuscaNadaNaRedeNemNoGoogleFonts(TemplateCode template) throws IOException {
        String html = renderer.render(template, data(true, "pt-BR", "Navalha"), RenderMode.INLINE, photo());

        assertThat(html).doesNotContain("fonts.googleapis", "fonts.gstatic", "<link");
        // Todo src= é data URI; http(s) só aparece em links (href) para fora.
        var src = Pattern.compile("\\ssrc=\"([^\"]*)\"").matcher(html);
        while (src.find()) {
            assertThat(src.group(1)).startsWith("data:");
        }
        assertThat(html).contains("@font-face{font-family:'Montserrat'", "data:font/woff2;base64,");
        assertThat(html).contains("Content-Security-Policy", "default-src 'none'");
    }

    @Test
    void exportUsaAssetsRelativos() throws IOException {
        String html = renderer.render(TemplateCode.CLASSICO, data(true, "pt-BR", "Navalha"), RenderMode.EXPORT, null);

        assertThat(html).contains("href=\"assets/style.css\"", "src=\"assets/photo.jpg\"");
        assertThat(html).doesNotContain("data:font/woff2", "data:image/jpeg");
        assertThat(renderer.exportStylesheet(TemplateCode.CLASSICO, data(true, "pt-BR", "Navalha")))
                .contains("src:url(fonts/montserrat-latin-700-normal.woff2)", "src:url(fonts/open-sans-latin-400-normal.woff2)")
                .contains("src:url(fonts/montserrat-latin-ext-700-normal.woff2)", "src:url(fonts/open-sans-latin-ext-400-normal.woff2)")
                .contains(".hero");
    }

    @Test
    void fontesTemOsDoisSubsetsComUnicodeRangeParaAsLetrasPolonesas() {
        String html = renderer.render(TemplateCode.MODERNO, data(false, "pl", "Fryzjer Łódź"), RenderMode.INLINE, null);

        // O latin-ext (ą ć ę ł ń ś ź ż) entra com o intervalo dele; o latin continua com o seu,
        // então pt/es/fr/de/it renderizam com o mesmo arquivo de antes.
        assertThat(html).contains("unicode-range:U+0000-00FF,", "unicode-range:U+0100-02BA,");
        assertThat(html.split("@font-face", -1)).hasSize(1 + 2 * 3); // Montserrat 700 + Open Sans 400/700, × 2 subsets
        assertThat(html).contains("Łódź", "Usługi", "Godziny otwarcia");
    }

    @ParameterizedTest(name = "{0} → {1} / {2} / {3}")
    @CsvSource({
        "pt-BR, Serviços, Segunda-feira, Chamar no WhatsApp",
        "pt-PT, Serviços, Segunda-feira, Falar no WhatsApp",
        "es,    Servicios, Lunes, Escríbenos por WhatsApp",
        "en,    Services, Monday, Chat on WhatsApp",
        "fr,    Services, Lundi, Écrire sur WhatsApp",
        "de,    Leistungen, Montag, Per WhatsApp schreiben",
        "it,    Servizi, Lunedì, Scrivici su WhatsApp",
        "pl,    Usługi, Poniedziałek, Napisz na WhatsApp",
    })
    void rotulosEDiasNoIdiomaDoCliente(String locale, String services, String monday, String cta) {
        String html = renderer.render(TemplateCode.CLASSICO, data(false, locale, "Navalha"), RenderMode.INLINE, null);

        assertThat(html).contains("<html lang=\"" + locale + "\">", ">" + services + "<", monday, cta);
    }

    @ParameterizedTest
    @CsvSource({
        "pt-PT, Aberto 24 horas",
        "en,    Open 24 hours",
        "es,    Abierto 24 horas",
    })
    void abertoODiaTodoAparecePorExtensoENaoComoMeiaNoiteAs2359(String locale, String allDay) {
        ShowcaseData d = data(false, locale, "Canalizador");
        Map<Weekday, List<TimeRange>> hours = new EnumMap<>(Weekday.class);
        for (Weekday day : Weekday.values()) {
            hours.put(day, List.of(new TimeRange("00:00", "23:59")));
        }
        hours.put(Weekday.SUN, List.of(new TimeRange("10:00", "14:00")));
        ShowcaseData always = new ShowcaseData(d.businessName(), d.category(), d.city(), d.region(), d.countryCode(),
                d.address(), d.phoneE164(), d.phoneDisplay(), d.whatsappEnabled(), d.email(), d.website(),
                d.instagram(), d.facebook(), d.tagline(), d.about(), d.services(), hours, d.locale(), d.theme(),
                false, 0, 0, d.year());

        for (TemplateCode template : TemplateCode.values()) {
            String html = renderer.render(template, always, RenderMode.INLINE, null);

            assertThat(html).as(template.name()).contains(allDay, "10:00–14:00").doesNotContain("23:59");
        }
    }

    static ShowcaseData electrician(List<Amenity> amenities, Boolean atCustomer) {
        ShowcaseData d = data(false, "pl", "Elektryk Kraków");
        return new ShowcaseData(d.businessName(), "Eletricista", "Kraków", null, "PL", "Obozowa 114",
                "+48881334205", "+48 881 334 205", true, null, null, null, null, null, null, List.of(),
                d.openingHours(), "pl", d.theme(), false, 0, 0, 2026, amenities, null, null, null, null, null,
                null, atCustomer);
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void quemAtendeNoClienteNaoConvidaAVisitarNemMostraEstacionamentoAcessibilidadeEAmbiente(TemplateCode template) {
        Map<String, String> pl = ShowcaseLabels.forLocale("pl");
        List<Amenity> amenities = List.of(Amenity.RESTROOM, Amenity.WHEELCHAIR_ENTRANCE, Amenity.CREDIT_CARD,
                Amenity.STREET_PARKING);

        String atCustomer = renderer.render(template, electrician(amenities, true), RenderMode.INLINE, null);
        String atPlace = renderer.render(template, electrician(amenities, false), RenderMode.INLINE, null);
        String oldVersion = renderer.render(template, electrician(List.of(), null), RenderMode.INLINE, null);

        assertThat(atCustomer).as(template.name())
                .contains("Dojeżdżamy do klienta", pl.get("amenity.CREDIT_CARD"), "Obozowa 114")
                .doesNotContain("Zapraszamy do odwiedzin", pl.get("amenity.STREET_PARKING"),
                        pl.get("amenity.WHEELCHAIR_ENTRANCE"), pl.get("amenity.RESTROOM"),
                        pl.get("amenityGroup.PARKING"), pl.get("hlAccessTitle"),
                        pl.get("directions"), "google.com/maps/search");
        assertThat(atPlace).as(template.name()).contains(pl.get("amenity.STREET_PARKING"),
                pl.get("amenity.WHEELCHAIR_ENTRANCE"), pl.get("amenity.RESTROOM"), "Obozowa 114",
                pl.get("directions"), "google.com/maps/search");
        // Versão gerada antes do campo: como sempre foi.
        assertThat(oldVersion).as(template.name()).contains("Zapraszamy do odwiedzin")
                .doesNotContain("Dojeżdżamy do klienta");
    }

    @Test
    void fechaAMeiaNoiteApareceComo24hENaoComo0000() {
        ShowcaseData d = data(false, "pl", "Elektryk");
        Map<Weekday, List<TimeRange>> hours = new EnumMap<>(Weekday.class);
        hours.put(Weekday.MON, List.of(new TimeRange("07:00", "00:00")));
        hours.put(Weekday.FRI, List.of(new TimeRange("00:00", "06:00"), new TimeRange("18:00", "00:00")));
        ShowcaseData midnight = new ShowcaseData(d.businessName(), d.category(), d.city(), d.region(), d.countryCode(),
                d.address(), d.phoneE164(), d.phoneDisplay(), d.whatsappEnabled(), d.email(), d.website(),
                d.instagram(), d.facebook(), d.tagline(), d.about(), d.services(), hours, d.locale(), d.theme(),
                false, 0, 0, d.year());

        for (TemplateCode template : TemplateCode.values()) {
            String html = renderer.render(template, midnight, RenderMode.INLINE, null);

            assertThat(html).as(template.name())
                    .contains("07:00–24:00", "00:00–06:00, 18:00–24:00")
                    .doesNotContain("–00:00");
        }
    }

    @Test
    void semWhatsappOBotaoViraLigarSemAbaNova() {
        ShowcaseData d = data(false, "pt-BR", "Navalha");
        ShowcaseData fixo = new ShowcaseData(d.businessName(), d.category(), d.city(), d.region(), d.countryCode(),
                d.address(), "+554432221234", "+55 44 3222-1234", false, null, null, null, null, null, null,
                List.of(), null, "pt-BR", d.theme(), false, 0, 0, 2026);

        String html = renderer.render(TemplateCode.MINIMAL, fixo, RenderMode.INLINE, null);

        assertThat(html).doesNotContain("wa.me", "class=\"wa-float\"").contains("href=\"tel:+554432221234\"", "Ligar agora");
        assertThat(html).doesNotContain("target=\"_blank\" href=\"tel:").doesNotContain("href=\"tel:+554432221234\" target");
    }

    @Test
    void corClaraNaoViraTituloIlegivelNemTextoBrancoSobreAmarelo() {
        String vars = ShowcaseRenderer.cssVariables(new Theme("#ffeb3b", null, null, ThemeMode.LIGHT, FontPair.MODERNA));

        assertThat(vars).contains("--on-primary:#111111").contains("--heading:#16181d");
    }

    @ParameterizedTest
    @CsvSource({
        "Barbearia, tesoura", "Salão de beleza, tesoura", "Padaria, padaria", "Pet shop, pata",
        "Lava-rápido, carro", "Estética automotiva, carro", "Lavanderia, loja", "Acomodação, loja",
        "Clínica veterinária, pata", "Oficina mecânica, chave", "Qualquer coisa, loja",
        // Solicitadoria caía no ícone de loja; e o nome digitado no idioma do cliente também é advocacia.
        "Advocacia, balanca", "Solicitadoria, balanca", "Solicitadora, balanca", "Solicitors, balanca",
        "Abogados, balanca", "Law firm, balanca", "Cabinet d'avocats, balanca", "Avvocato, balanca",
        "Anwaltskanzlei, balanca",
    })
    void iconeDaCategoria(String category, String icon) {
        assertThat(CategoryIcon.forCategory(category).fragment()).isEqualTo(icon);
    }

    /** Em Portugal a categoria saía "Advogados" no topo da vitrine, mesmo de uma advogada sozinha. */
    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void advogadaEmPortugalNaoViraAdvogadosNaVitrine(TemplateCode template) {
        ShowcaseData d = data(false, "pt-PT", "Isa Meireles");
        ShowcaseData advogada = new ShowcaseData(d.businessName(), "Advocacia", "Braga", "Braga", "PT",
                "R. do Janes 20", "+351916626321", "+351 916 626 321", true, null, null, null, null, null, null,
                List.of(), d.openingHours(), "pt-PT", d.theme(), false, 0, 0, 2026);

        String html = renderer.render(template, advogada, RenderMode.INLINE, null);

        assertThat(html).contains(">Advocacia<").doesNotContain("Advogados");
    }
}
