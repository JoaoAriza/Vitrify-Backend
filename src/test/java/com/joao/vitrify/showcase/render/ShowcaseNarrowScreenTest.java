package com.joao.vitrify.showcase.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.showcase.TemplateCode;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Celular estreito com textos compridos do cliente: a página não pode rolar para o lado. */
class ShowcaseNarrowScreenTest {

    /** 30 letras, o máximo do Instagram. */
    private static final String LONG_HANDLE = "next_level_barbershop_perth_wa";
    private static final String LONG_EMAIL = "appointments@nextlevelbarbershopperth.com.au";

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
    static void closeBrowser() {
        browser.close();
        playwright.close();
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void arrobaEEmailCompridosCabemNoCartaoEMantemOIcone(TemplateCode template) {
        String html = renderer.render(template, withLongContacts(),
                RenderMode.INLINE, null);
        assertThat(html).contains("@" + LONG_HANDLE, ">" + LONG_EMAIL + "<");

        for (int width : new int[] {320, 360, 390}) {
            try (BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setViewportSize(width, 800).setIsMobile(true))) {
                context.route("**/*", Route::abort);
                Page page = context.newPage();
                page.setContent(html);

                assertThat(number(page, "document.documentElement.scrollWidth")).as("largura da página em %s px", width)
                        .isEqualTo(width);
                assertThat(number(page, "Math.min(...[...document.querySelectorAll('.social-list svg, .contact-item svg')]"
                        + ".map(e => e.getBoundingClientRect().width))")).as("ícone em %s px", width).isGreaterThan(17);
            }
        }
    }

    private static double number(Page page, String expression) {
        return ((Number) page.evaluate("() => " + expression)).doubleValue();
    }

    private static ShowcaseData withLongContacts() {
        ShowcaseData d = ShowcaseRendererTest.data(false, "en", "Next Level Barber Shop");
        return new ShowcaseData(d.businessName(), d.category(), d.city(), d.region(), d.countryCode(), d.address(),
                d.phoneE164(), d.phoneDisplay(), d.whatsappEnabled(), LONG_EMAIL, d.website(),
                "https://www.instagram.com/" + LONG_HANDLE,
                d.facebook(), d.tagline(), d.about(), d.services(), d.openingHours(), d.locale(), d.theme(),
                false, 0, 0, d.year());
    }
}
