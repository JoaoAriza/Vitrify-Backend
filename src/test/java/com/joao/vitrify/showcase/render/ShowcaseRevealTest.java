package com.joao.vitrify.showcase.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.showcase.ShowcaseScreenshotter;
import com.joao.vitrify.showcase.TemplateCode;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.ReducedMotion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Modelo moderno: os cartões aparecem conforme a rolagem, só com CSS. O risco de um efeito
 * desses é esconder conteúdo do cliente; é isso que estes testes vigiam, no Chromium de verdade.
 */
class ShowcaseRevealTest {

    private static final ShowcaseScreenshotter SCREENSHOTTER = new ShowcaseScreenshotter();

    /** Opacidade de cada elemento que tem o efeito, na posição atual da rolagem. */
    private static final String OPACITIES = """
            () => [...document.querySelectorAll('main *')]
              .filter(e => getComputedStyle(e).animationName === 'reveal')
              .map(e => ({ name: e.className || e.tagName, opacity: Number(getComputedStyle(e).opacity) }))""";
    private static final String TO_BOTTOM = """
            () => new Promise(resolve => {
              window.scrollTo({ top: document.documentElement.scrollHeight, behavior: 'instant' });
              requestAnimationFrame(() => requestAnimationFrame(() => resolve(window.scrollY)));
            })""";

    private static Playwright playwright;
    private static Browser browser;

    private final ShowcaseRenderer renderer = new ShowcaseRenderer(new ShowcaseFonts());

    @BeforeAll
    static void openBrowser() {
        playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = playwright.chromium().launch();
    }

    @AfterAll
    static void closeBrowser() throws InterruptedException {
        browser.close();
        playwright.close();
        SCREENSHOTTER.destroy();
    }

    /** Vitrine com todas as seções: destaques, serviços, galeria, comodidades, nota e depoimentos. */
    private String full(TemplateCode template) throws IOException {
        ShowcaseData lead = ShowcaseRendererTest.mapsLead("pt-BR");
        ShowcaseData base = ShowcaseRendererTest.data(false, "pt-BR", "Barbearia Navalha");
        ShowcaseData data = new ShowcaseData(base.businessName(), base.category(), base.city(), base.region(),
                base.countryCode(), base.address(), base.phoneE164(), base.phoneDisplay(), base.whatsappEnabled(),
                base.email(), base.website(), base.instagram(), base.facebook(), base.tagline(), base.about(),
                base.services(), base.openingHours(), base.locale(), base.theme(), false, 0, 0, base.year(),
                lead.amenities(), lead.googleRating(), lead.googleRatingCount(), lead.googleMapsUri(),
                new ShowcaseMedia(null, false, ShowcaseMediaRenderTest.GALLERY),
                ShowcaseTestimonialsRenderTest.TESTIMONIALS);
        return renderer.renderWith(template, data, RenderMode.INLINE,
                new RenderAssets(null, ShowcaseMediaRenderTest.stills(), "navalha-x1/media/"));
    }

    /** A mesma página sem o efeito: sem os quadros-chave, a animação não muda nada. */
    static String withoutReveal(String html) {
        assertThat(html).contains("@keyframes reveal ");
        return html.replace("@keyframes reveal ", "@keyframes desligado ");
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void soOModernoTemOEfeitoESemScript(TemplateCode template) throws IOException {
        String html = full(template);

        assertThat(html.contains("animation-timeline: view()")).isEqualTo(template == TemplateCode.MODERNO);
        assertThat(html).doesNotContain("<script").contains("default-src 'none'");

        Path out = Path.of("target", "showcase-preview", template.code() + "-completo.html");
        Files.createDirectories(out.getParent());
        Files.writeString(out, html, StandardCharsets.UTF_8);
    }

    @ParameterizedTest
    @CsvSource({"390, 844", "360, 640", "820, 1180", "1440, 900", "1920, 1080", "2560, 1440"})
    void comecaEscondidoENoFimDaPaginaTudoApareceu(int width, int height) throws IOException {
        try (BrowserContext context = context(width, height, ReducedMotion.NO_PREFERENCE)) {
            Page page = open(context, full(TemplateCode.MODERNO));

            List<Map<String, Object>> top = opacities(page);
            assertThat(top).hasSizeGreaterThan(20);
            assertThat(top.getLast()).as("o último cartão ainda não apareceu").containsEntry("opacity", 0);

            page.evaluate(TO_BOTTOM);
            assertThat(opacities(page)).allSatisfy(e -> assertThat(e).containsEntry("opacity", 1));
        }
    }

    /** No desktop os destaques caem na dobra da tela: a primeira impressão não pode ser meio apagada. */
    @Test
    void osDestaquesSoEntramNoEfeitoNoCelular() throws IOException {
        String html = full(TemplateCode.MODERNO);
        try (BrowserContext context = context(1366, 650, ReducedMotion.NO_PREFERENCE)) {
            assertThat(opacities(open(context, html))).noneMatch(e -> "highlight".equals(e.get("name")));
        }
        try (BrowserContext context = context(390, 844, ReducedMotion.NO_PREFERENCE)) {
            assertThat(opacities(open(context, html))).anyMatch(e -> "highlight".equals(e.get("name")));
        }
    }

    @Test
    void semRolagemOuComMenosMovimentoNadaFicaEscondido() throws IOException {
        String html = full(TemplateCode.MODERNO);
        // Página que cabe inteira na tela: não há rolagem para revelar os cartões.
        try (BrowserContext context = context(1440, 9000, ReducedMotion.NO_PREFERENCE)) {
            assertThat(opacities(open(context, html))).allSatisfy(e -> assertThat(e).containsEntry("opacity", 1));
        }
        // "Reduzir movimento" ligado no sistema do visitante: o efeito nem existe.
        try (BrowserContext context = context(390, 844, ReducedMotion.REDUCE)) {
            assertThat(opacities(open(context, html))).isEmpty();
        }
    }

    /** O PNG é a página inteira, sem rolar: tem que sair igual ao de uma vitrine sem o efeito. */
    @ParameterizedTest
    @EnumSource(ShowcaseScreenshotter.Device.class)
    void oPngMostraTodosOsCartoes(ShowcaseScreenshotter.Device device) throws IOException {
        String html = full(TemplateCode.MODERNO);

        byte[] png = SCREENSHOTTER.capture(html, device);

        Files.write(Path.of("target", "showcase-preview", "moderno-completo-" + device.code() + ".png"), png);
        byte[] expected = SCREENSHOTTER.capture(withoutReveal(html), device);
        assertThat(Arrays.equals(png, expected)).as("PNG igual ao da página sem o efeito").isTrue();
    }

    private static BrowserContext context(int width, int height, ReducedMotion motion) {
        BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                .setViewportSize(width, height).setReducedMotion(motion));
        context.route("**/*", Route::abort);
        return context;
    }

    private static Page open(BrowserContext context, String html) {
        Page page = context.newPage();
        page.setContent(html);
        page.evaluate("() => document.fonts.ready.then(() => true)");
        return page;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> opacities(Page page) {
        return (List<Map<String, Object>>) page.evaluate(OPACITIES);
    }
}
