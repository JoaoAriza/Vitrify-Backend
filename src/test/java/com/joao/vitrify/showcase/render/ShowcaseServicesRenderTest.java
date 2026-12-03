package com.joao.vitrify.showcase.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.client.ServiceItem;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Composição dos serviços (o que a lavagem faz) e dos pratos (o que vem no hambúrguer). */
class ShowcaseServicesRenderTest {

    private final ShowcaseRenderer renderer = new ShowcaseRenderer(new ShowcaseFonts());

    static final List<ServiceItem> WASHES = List.of(
            new ServiceItem("Gold Premium Detail", "Interior e exterior completos.",
                    "Small Car €120 | SUV €150 | Van €180",
                    List.of("Exterior cleaning", "Vacuum cleaning", "Tyres cleaned and dressed", "Windows cleaned")),
            new ServiceItem("Exterior Wash", null, "€35", List.of("Hand wash", "Wheels cleaned")),
            new ServiceItem("Engine Bay", "Sob consulta.", null));

    static final List<ServiceItem> BURGERS = List.of(
            new ServiceItem("X-Burger da casa", "O mais pedido.", "R$ 32",
                    List.of("Pão brioche", "Burger 180 g", "Cheddar", "Cebola caramelizada")),
            new ServiceItem("Batata frita", null, "Pequena R$ 14 | Grande R$ 22"));

    static ShowcaseData withServices(String category, String locale, List<ServiceItem> services) {
        ShowcaseData d = ShowcaseRendererTest.data(false, locale, "Negócio");
        return new ShowcaseData(d.businessName(), category, d.city(), d.region(), d.countryCode(), d.address(),
                d.phoneE164(), d.phoneDisplay(), true, null, null, null, null, d.tagline(), null, services,
                d.openingHours(), locale, new Theme("#0f4c81", null, "#f2a516", ThemeMode.LIGHT, FontPair.MODERNA),
                false, 0, 0, 2026);
    }

    private String render(TemplateCode template, ShowcaseData data) {
        return renderer.render(template, data, RenderMode.INLINE, null);
    }

    private static void save(TemplateCode template, String name, String html) throws IOException {
        Path out = Path.of("target", "showcase-preview", template.code() + "-" + name + ".html");
        Files.createDirectories(out.getParent());
        Files.writeString(out, html, StandardCharsets.UTF_8);
    }

    private static int count(String html, String needle) {
        return html.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void servicoMostraOQueEstaInclusoEmLista(TemplateCode template) throws IOException {
        String html = render(template, withServices("Lava-rápido", "en", WASHES));

        assertThat(html).contains(">What&#39;s included<", "<span>Exterior cleaning</span>",
                "<span>Tyres cleaned and dressed</span>", "<span>Hand wash</span>");
        // Dois serviços com composição; o terceiro não ganha um título vazio.
        assertThat(count(html, "class=\"includes-list\"")).isEqualTo(2);
        assertThat(count(html, "class=\"service-includes\"")).isEqualTo(2);
        assertThat(html).doesNotContain("class=\"includes-inline\"").doesNotContainPattern("\\sth:[a-z-]+=");
        save(template, "lavagens", html);
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void pratoMostraAComposicaoNumaLinha(TemplateCode template) throws IOException {
        String html = render(template, withServices("Hamburgueria", "pt-BR", BURGERS));

        assertThat(html).contains(">Cardápio<", ">Vem com<",
                "Pão brioche · Burger 180 g · Cheddar · Cebola caramelizada");
        assertThat(count(html, "class=\"includes-inline\"")).isEqualTo(1);
        assertThat(html).doesNotContain("class=\"includes-list\"", "O que está incluso", "is-detailed\"");
        save(template, "cardapio", html);
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void umPrecoPorVariacao(TemplateCode template) {
        String html = render(template, withServices("Lava-rápido", "en", WASHES));

        assertThat(html).contains(">Small Car €120<", ">SUV €150<", ">Van €180<", ">€35<").doesNotContain(" | ");
    }

    @Test
    void precosSeparadosPorBarra() {
        assertThat(ShowcaseRenderer.prices("R$ 35")).containsExactly("R$ 35");
        assertThat(ShowcaseRenderer.prices(" P R$ 14 | | G R$ 22 |")).containsExactly("P R$ 14", "G R$ 22");
        assertThat(ShowcaseRenderer.prices("|")).isEmpty();
        assertThat(ShowcaseRenderer.prices(null)).isEmpty();
    }

    @Test
    void nosCartoesOPrecoVemAntesDaListaComprida() {
        String html = render(TemplateCode.MODERNO, withServices("Lava-rápido", "en", WASHES));

        assertThat(html.indexOf("Small Car €120")).isLessThan(html.indexOf("<span>Exterior cleaning</span>"));
        assertThat(count(html, "class=\"service-card is-detailed\"")).isEqualTo(2);
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void composicaoSaiEscapada(TemplateCode template) {
        String xss = ShowcaseRendererTest.XSS;
        for (String category : List.of("Lava-rápido", "Hamburgueria")) {
            String html = render(template,
                    withServices(category, "pt-BR", List.of(new ServiceItem("X", null, xss, List.of(xss)))));

            assertThat(html).doesNotContainIgnoringCase("<script").doesNotContain("<img src=x", "\"><img")
                    .contains("&lt;img src=x onerror=alert(1)&gt;");
        }
    }

    @Test
    void snapshotAntigoSemComposicaoContinuaIgual() {
        JsonMapper json = JsonMapper.builder().build();
        ShowcaseData current = ShowcaseRendererTest.data(false, "pt-BR", "Barbearia Navalha");
        ObjectNode stored = (ObjectNode) json.valueToTree(current);
        ((ArrayNode) stored.get("services")).forEach(s -> ((ObjectNode) s).remove("includes"));

        ShowcaseData old = json.treeToValue(stored, ShowcaseData.class);

        assertThat(old.services()).allSatisfy(s -> assertThat(s.includes()).isEmpty());
        assertThat(render(TemplateCode.CLASSICO, old)).isEqualTo(render(TemplateCode.CLASSICO, current))
                .doesNotContain("class=\"service-includes\"");
    }

    @ParameterizedTest
    @CsvSource({"en", "es", "fr", "it", "de", "pt-PT", "pt-BR", "pl"})
    void titulosNoIdiomaDoCliente(String locale) {
        Map<String, String> labels = ShowcaseLabels.forLocale(locale);
        Map<String, String> english = ShowcaseLabels.forLocale("en");

        assertThat(labels.get("includes")).isNotBlank();
        assertThat(labels.get("comesWith")).isNotBlank();
        if (!locale.equals("en")) {
            assertThat(labels.get("includes")).isNotEqualTo(english.get("includes"));
            assertThat(labels.get("comesWith")).isNotEqualTo(english.get("comesWith"));
        }
    }
}
