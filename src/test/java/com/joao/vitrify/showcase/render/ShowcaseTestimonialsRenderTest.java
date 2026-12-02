package com.joao.vitrify.showcase.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.client.Testimonial;
import com.joao.vitrify.client.theme.Contrast;
import com.joao.vitrify.client.theme.FontPair;
import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.client.theme.ThemeMode;
import com.joao.vitrify.showcase.TemplateCode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** "O que dizem os clientes" nos 3 modelos, sem subir o Spring. */
class ShowcaseTestimonialsRenderTest {

    private final ShowcaseRenderer renderer = new ShowcaseRenderer(new ShowcaseFonts());

    static final List<Testimonial> TESTIMONIALS = List.of(
            new Testimonial("Melhor corte da cidade.\nSempre pontual.", "Maria S.", 5),
            new Testimonial("Ambiente tranquilo e café bom enquanto espera.", "João P.", 4),
            new Testimonial("Atendimento rápido.", "Ana L.", 3));

    static ShowcaseData withTestimonials(ShowcaseData d, List<Testimonial> testimonials) {
        return new ShowcaseData(d.businessName(), d.category(), d.city(), d.region(), d.countryCode(), d.address(),
                d.phoneE164(), d.phoneDisplay(), d.whatsappEnabled(), d.email(), d.website(), d.instagram(),
                d.facebook(), d.tagline(), d.about(), d.services(), d.openingHours(), d.locale(), d.theme(),
                d.hasPhoto(), d.photoWidth(), d.photoHeight(), d.year(), d.amenities(), d.googleRating(),
                d.googleRatingCount(), d.googleMapsUri(), d.media(), testimonials);
    }

    private String render(TemplateCode template, ShowcaseData data) {
        return renderer.render(template, data, RenderMode.INLINE, null);
    }

    private static int count(String html, String needle) {
        return html.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void mostraOsDepoimentosDepoisDaNotaDoGoogle(TemplateCode template) throws IOException {
        ShowcaseData data = withTestimonials(ShowcaseRendererTest.mapsLead("pt-BR"), TESTIMONIALS);

        String html = render(template, data);

        assertThat(html).contains("id=\"depoimentos\"", ">O que dizem os clientes<",
                "Melhor corte da cidade.\nSempre pontual.", "— Maria S.", "— João P.", "— Ana L.",
                "role=\"img\" aria-label=\"Nota 5 de 5\"", "aria-label=\"Nota 4 de 5\"", "aria-label=\"Nota 3 de 5\"");
        assertThat(count(html, "class=\"testimonial\"")).isEqualTo(3);
        assertThat(count(html, "<blockquote")).isEqualTo(3);
        // Logo depois da nota do Google: as duas partes falam da reputação.
        assertThat(html.indexOf("id=\"avaliacoes\"")).isPositive().isLessThan(html.indexOf("id=\"depoimentos\""));
        assertThat(html).doesNotContainPattern("\\sth:[a-z-]+=").doesNotContain("testimonialRating", "{0}");

        Path out = Path.of("target", "showcase-preview", template.code() + "-depoimentos.html");
        Files.createDirectories(out.getParent());
        Files.writeString(out, html, StandardCharsets.UTF_8);
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void semDepoimentosASecaoNaoAparece(TemplateCode template) {
        ShowcaseData empty = withTestimonials(ShowcaseRendererTest.mapsLead("pt-BR"), List.of());
        // Versão gerada antes da V13: o campo vem nulo.
        ShowcaseData old = ShowcaseRendererTest.mapsLead("pt-BR");

        for (ShowcaseData data : List.of(empty, old)) {
            assertThat(render(template, data)).doesNotContain("id=\"depoimentos\"", ">O que dizem os clientes<",
                    "class=\"testimonial\"", "#depoimentos");
        }
    }

    @Test
    void snapshotAntigoSemOCampoAindaLeEMostraIgual() {
        JsonMapper json = JsonMapper.builder().build();
        ShowcaseData current = ShowcaseRendererTest.mapsLead("pt-BR");
        ObjectNode stored = (ObjectNode) json.valueToTree(current);
        stored.remove("testimonials");
        stored.remove("media");

        ShowcaseData old = json.treeToValue(stored, ShowcaseData.class);

        assertThat(old.testimonials()).isNull();
        assertThat(render(TemplateCode.CLASSICO, old)).isEqualTo(render(TemplateCode.CLASSICO, current));
    }

    @Test
    void menuDoClassicoLevaAosDepoimentosQuandoNaoHaNota() {
        ShowcaseData semNota = withTestimonials(ShowcaseRendererTest.data(false, "pt-BR", "Navalha"), TESTIMONIALS);
        ShowcaseData comNota = withTestimonials(ShowcaseRendererTest.mapsLead("pt-BR"), TESTIMONIALS);

        assertThat(render(TemplateCode.CLASSICO, semNota)).contains("href=\"#depoimentos\"")
                .doesNotContain("href=\"#avaliacoes\"", "id=\"avaliacoes\"");
        assertThat(render(TemplateCode.CLASSICO, comNota)).contains("href=\"#avaliacoes\"")
                .doesNotContain("href=\"#depoimentos\"");
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void textoEAutorSaemEscapados(TemplateCode template) {
        String xss = ShowcaseRendererTest.XSS;
        ShowcaseData data = withTestimonials(ShowcaseRendererTest.data(false, "pt-BR", "Navalha"),
                List.of(new Testimonial(xss, xss, 5)));

        String html = render(template, data);

        assertThat(html).doesNotContainIgnoringCase("<script").doesNotContain("<img src=x", "\"><img");
        // Só como texto: os sinais viram entidades, no depoimento e no autor.
        assertThat(html).contains("<p>&lt;script&gt;alert(", "&quot;&gt;&lt;img src=x onerror=alert(1)&gt;</p>",
                "— &lt;script&gt;alert(");
    }

    @ParameterizedTest(name = "{0} → {1} / {2}")
    @CsvSource(delimiter = '|', value = {
            "en    | What customers say        | Rated 4 out of 5",
            "es    | Lo que dicen los clientes | Nota 4 de 5",
            "fr    | Ce que disent nos clients | Note de 4 sur 5",
            "it    | Cosa dicono i clienti     | Voto 4 su 5",
            "de    | Das sagen unsere Kunden   | 4 von 5 Sternen",
            "pt-PT | O que dizem os clientes   | Nota 4 de 5",
            "pt-BR | O que dizem os clientes   | Nota 4 de 5",
            "pl    | Co mówią klienci          | Ocena 4 na 5"})
    void tituloENotaNoIdiomaDoCliente(String locale, String title, String rating) {
        ShowcaseData data = withTestimonials(ShowcaseRendererTest.data(false, locale, "Navalha"),
                List.of(new Testimonial("Ótimo.", "Ana", 4)));

        String html = render(TemplateCode.MODERNO, data);

        assertThat(html).contains(">" + title + "<", "aria-label=\"" + rating + "\"");
        Map<String, String> labels = ShowcaseLabels.forLocale(locale);
        assertThat(labels.get("testimonialRating")).contains("{0}");
    }

    @Test
    void estrelasComContrasteNosDoisModos() {
        // Nos depoimentos as estrelas são a única nota visível: 3:1 com o fundo (WCAG 1.4.11).
        String light = ShowcaseRenderer.cssVariables(new Theme("#1f2937", null, null, ThemeMode.LIGHT, FontPair.FORTE));
        String dark = ShowcaseRenderer.cssVariables(new Theme("#1f2937", null, null, ThemeMode.DARK, FontPair.FORTE));

        assertThat(light).contains("--star:#d97706", "--bg:#ffffff");
        assertThat(dark).contains("--star:#f2a516", "--bg:#0f1115");
        assertThat(Contrast.ratio("#d97706", "#ffffff")).isGreaterThanOrEqualTo(3.0);
        assertThat(Contrast.ratio("#f2a516", "#0f1115")).isGreaterThanOrEqualTo(3.0);
    }
}
