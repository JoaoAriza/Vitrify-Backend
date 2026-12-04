package com.joao.vitrify.showcase;

import com.joao.vitrify.shared.error.ApiException;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.ReducedMotion;
import com.microsoft.playwright.options.ScreenshotAnimations;
import com.microsoft.playwright.options.ScreenshotType;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * PNG da vitrine com Chromium headless (HANDOFF §4.4): page.setContent(html INLINE), sem
 * servidor nem sessão. É esse PNG que vai no WhatsApp — o link localhost não abre no
 * celular do cliente.
 *
 * <p>O Playwright não é thread-safe: um navegador só, aberto na primeira captura e usado
 * sempre pela mesma thread. Toda requisição de rede é abortada — o HTML INLINE não precisa
 * de nenhuma, e assim um dado do cliente nunca faz o navegador buscar nada fora.
 *
 * <p>O navegador não é baixado pelo app: se faltar, o erro diz o comando que instala.
 */
@Component
public class ShowcaseScreenshotter implements DisposableBean {

    /** Tamanhos do HANDOFF: desktop 1440 px, celular 390 px (em 2x, nítido na tela do celular). */
    public enum Device {
        DESKTOP("desktop", 1440, 900, 1, false),
        MOBILE("mobile", 390, 844, 2, true);

        private final String code;
        private final int width;
        private final int height;
        private final double scale;
        private final boolean mobile;

        Device(String code, int width, int height, double scale, boolean mobile) {
            this.code = code;
            this.width = width;
            this.height = height;
            this.scale = scale;
            this.mobile = mobile;
        }

        public String code() {
            return code;
        }

        public int width() {
            return width;
        }

        public double scale() {
            return scale;
        }

        public static Device fromCode(String code) {
            for (Device device : values()) {
                if (device.code.equals(code)) {
                    return device;
                }
            }
            throw new ApiException(HttpStatus.BAD_REQUEST, "Dispositivo inválido: use desktop ou mobile.");
        }
    }

    public static final String INSTALL_COMMAND =
            "mvn exec:java -D exec.mainClass=com.microsoft.playwright.CLI -D exec.args=\"install --only-shell chromium\"";

    /**
     * Altura máxima do PNG, em pixels (o Chromium não passa de 16.384). Página mais comprida sai em
     * escala menor, para caber inteira: com o corte de antes, a vitrine de 18 serviços perdia o
     * endereço. Só corta se nem em 1x couber.
     */
    static final int MAX_PIXEL_HEIGHT = 14_000;

    private static final Logger log = LoggerFactory.getLogger(ShowcaseScreenshotter.class);

    private final ExecutorService thread = Executors.newSingleThreadExecutor(runnable -> {
        Thread t = new Thread(runnable, "playwright");
        t.setDaemon(true);
        return t;
    });

    // Só acessados pela thread "playwright".
    private Playwright playwright;
    private Browser browser;

    public byte[] capture(String html, Device device) {
        Future<byte[]> result = thread.submit(() -> doCapture(html, device));
        try {
            return result.get(2, TimeUnit.MINUTES);
        } catch (ExecutionException e) {
            throw translate(e.getCause());
        } catch (TimeoutException e) {
            result.cancel(true);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "A captura da vitrine demorou demais. Tente de novo.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private byte[] doCapture(String html, Device device) {
        ensureBrowser();
        double scale = device.scale;
        try (BrowserContext context = newContext(device, scale)) {
            Page page = load(context, html);
            int height = heightOf(page);
            scale = fittingScale(height, scale);
            if (scale == device.scale) {
                return screenshot(page, device, height);
            }
        }
        // A escala é do contexto: para mudar, abre outro.
        try (BrowserContext context = newContext(device, scale)) {
            Page page = load(context, html);
            return screenshot(page, device, heightOf(page));
        }
    }

    /** A maior escala, até a do dispositivo, em que a página cabe inteira no PNG. */
    static double fittingScale(int pageHeight, double scale) {
        if (pageHeight * scale <= MAX_PIXEL_HEIGHT) {
            return scale;
        }
        return Math.max(1, Math.floor(100.0 * MAX_PIXEL_HEIGHT / pageHeight) / 100);
    }

    private BrowserContext newContext(Device device, double scale) {
        BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                .setViewportSize(device.width, device.height)
                .setDeviceScaleFactor(scale)
                .setIsMobile(device.mobile)
                .setHasTouch(device.mobile)
                // A página sai inteira sem ninguém rolar: sem isto, o que aparece ao rolar dependeria
                // de o Playwright adiantar as animações.
                .setReducedMotion(ReducedMotion.REDUCE)
                .setLocale("pt-BR"));
        context.route("**/*", Route::abort);
        return context;
    }

    private static Page load(BrowserContext context, String html) {
        Page page = context.newPage();
        page.setContent(html);
        // Fontes em data URI carregam rápido, mas o PNG não pode sair com a fonte de fallback.
        page.evaluate("() => document.fonts.ready.then(() => true)");
        return page;
    }

    private static int heightOf(Page page) {
        return ((Number) page.evaluate("() => document.documentElement.scrollHeight")).intValue();
    }

    private static byte[] screenshot(Page page, Device device, int height) {
        Page.ScreenshotOptions options = new Page.ScreenshotOptions()
                .setType(ScreenshotType.PNG)
                .setFullPage(true)
                .setAnimations(ScreenshotAnimations.DISABLED);
        if (height > MAX_PIXEL_HEIGHT) {
            options.setClip(0, 0, device.width, MAX_PIXEL_HEIGHT);
        }
        return page.screenshot(options);
    }

    private void ensureBrowser() {
        if (browser != null && browser.isConnected()) {
            return;
        }
        closeQuietly();
        // Nunca baixa navegador em tempo de execução: instalação é passo manual (README).
        playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
        log.info("Chromium headless iniciado para as capturas das vitrines.");
    }

    private RuntimeException translate(Throwable cause) {
        if (cause instanceof ApiException api) {
            return api;
        }
        String message = cause == null ? "" : String.valueOf(cause.getMessage());
        if (cause instanceof PlaywrightException && message.contains("Executable doesn't exist")) {
            return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "O Chromium do Playwright não está instalado. Na pasta do backend, rode: " + INSTALL_COMMAND);
        }
        log.error("Falha ao capturar a vitrine", cause);
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Não foi possível gerar a imagem da vitrine.");
    }

    private void closeQuietly() {
        try {
            if (browser != null) {
                browser.close();
            }
            if (playwright != null) {
                playwright.close();
            }
        } catch (RuntimeException e) {
            log.debug("Erro ao fechar o Playwright: {}", e.getMessage());
        } finally {
            browser = null;
            playwright = null;
        }
    }

    @Override
    public void destroy() throws InterruptedException {
        thread.submit(this::closeQuietly);
        thread.shutdown();
        thread.awaitTermination(10, TimeUnit.SECONDS);
    }
}
