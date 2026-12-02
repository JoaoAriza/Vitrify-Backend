package com.joao.vitrify.showcase.video;

import com.joao.vitrify.showcase.ShowcaseScreenshotter;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.ReducedMotion;
import com.microsoft.playwright.options.ScreenshotAnimations;
import com.microsoft.playwright.options.ScreenshotCaret;
import com.microsoft.playwright.options.ScreenshotType;
import java.util.Map;

/**
 * Captura quadro a quadro (HANDOFF §4.4.1) — não usa o recordVideo do Playwright, que reduz
 * para 800×800 e não deixa controlar a compressão.
 *
 * <p>Tela 390×844 com deviceScaleFactor 3 → quadros de 1170×2532; o FFmpeg reduz para 1080 px
 * (supersampling: texto mais nítido). Antes do 1º quadro: fontes prontas, imagens decodificadas,
 * nada que se mexa com o relógio, sem barra de rolagem e rolagem instantânea. Mesmo HTML = mesmos
 * quadros.
 *
 * <p>Os cartões que aparecem ao rolar (modelo moderno) ficam: eles seguem a posição da rolagem,
 * que o roteiro controla, e não o relógio. É o efeito que o lead vê no vídeo.
 *
 * <p>NÃO é thread-safe (Playwright não é): uma instância por thread, usada só por ela.
 */
final class FrameCapturer implements AutoCloseable {

    static final int VIEWPORT_WIDTH = 390;
    static final int VIEWPORT_HEIGHT = 844;
    static final int SCALE = 3;

    /** Determinismo: nada se mexe sozinho entre um quadro e outro (as animações, ver STOP_CLOCK). */
    private static final String FREEZE_CSS = """
            *, *::before, *::after {
              transition: none !important;
              caret-color: transparent !important;
            }
            html { scroll-behavior: auto !important; scrollbar-width: none !important; }
            ::-webkit-scrollbar { display: none !important; }
            """;

    /** Cancela as animações que andam com o relógio; as ligadas à rolagem continuam. */
    private static final String STOP_CLOCK = """
            () => document.getAnimations()
              .filter(animation => animation.timeline === document.timeline)
              .forEach(animation => animation.cancel())""";

    /** Rola e espera dois quadros de renderização: o screenshot já vê a posição nova. */
    private static final String SCROLL_AND_SETTLE = """
            y => new Promise(resolve => {
              window.scrollTo(0, y);
              requestAnimationFrame(() => requestAnimationFrame(() => resolve(window.scrollY)));
            })""";

    interface FrameSink {
        void accept(byte[] png);
    }

    private Playwright playwright;
    private Browser browser;

    /**
     * Captura todos os quadros do roteiro e entrega cada PNG ao sink, em ordem.
     * Quadro com a mesma posição do anterior (paradas no topo e no rodapé) reaproveita o PNG.
     *
     * @return o roteiro usado (para a duração)
     */
    ScrollPlan capture(String html, FrameSink sink) {
        ensureBrowser();
        Browser.NewContextOptions options = new Browser.NewContextOptions()
                .setViewportSize(VIEWPORT_WIDTH, VIEWPORT_HEIGHT)
                .setDeviceScaleFactor(SCALE)
                .setIsMobile(true)
                .setHasTouch(true)
                .setReducedMotion(ReducedMotion.NO_PREFERENCE)
                .setLocale("pt-BR");
        try (BrowserContext context = browser.newContext(options)) {
            context.route("**/*", Route::abort); // INLINE: nada vem da rede
            Page page = context.newPage();
            page.setContent(html);
            page.addStyleTag(new Page.AddStyleTagOptions().setContent(FREEZE_CSS));
            page.evaluate(STOP_CLOCK);
            page.evaluate("() => document.fonts.ready.then(() => true)");
            page.evaluate("() => Promise.all([...document.images].map(i => i.decode().catch(() => null)))");

            int pageHeight = ((Number) page.evaluate("() => document.documentElement.scrollHeight")).intValue();
            ScrollPlan plan = ScrollPlan.of(pageHeight, VIEWPORT_HEIGHT);

            Page.ScreenshotOptions shot = new Page.ScreenshotOptions()
                    .setType(ScreenshotType.PNG)
                    // DISABLED adiantaria também as ligadas à rolagem, e o efeito sumiria do vídeo.
                    .setAnimations(ScreenshotAnimations.ALLOW)
                    .setCaret(ScreenshotCaret.HIDE);
            double lastY = Double.NaN;
            byte[] lastFrame = null;
            for (int frame = 0; frame < plan.frameCount(); frame++) {
                double y = plan.scrollYAt(frame);
                if (lastFrame == null || y != lastY) {
                    page.evaluate(SCROLL_AND_SETTLE, y);
                    lastFrame = page.screenshot(shot);
                    lastY = y;
                }
                sink.accept(lastFrame);
            }
            return plan;
        }
    }

    private void ensureBrowser() {
        if (browser != null && browser.isConnected()) {
            return;
        }
        close();
        try {
            playwright = Playwright.create(new Playwright.CreateOptions()
                    .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
        } catch (PlaywrightException e) {
            if (String.valueOf(e.getMessage()).contains("Executable doesn't exist")) {
                throw new VideoException("O Chromium do Playwright não está instalado. Na pasta do backend, rode: "
                        + ShowcaseScreenshotter.INSTALL_COMMAND, e);
            }
            throw e;
        }
    }

    @Override
    public void close() {
        try {
            if (browser != null) {
                browser.close();
            }
            if (playwright != null) {
                playwright.close();
            }
        } catch (RuntimeException ignored) {
            // encerrando
        } finally {
            browser = null;
            playwright = null;
        }
    }
}
