package com.joao.vitrify.showcase.render;

import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.client.theme.Contrast;
import com.joao.vitrify.client.theme.FontPair;
import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.client.theme.ThemeMode;
import com.joao.vitrify.showcase.TemplateCode;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Gera o HTML das vitrines com um TemplateEngine standalone (fora do MVC), a partir de
 * templates/showcase/{modelo}.html (HANDOFF §4.4).
 *
 * <p>Segurança (regra 6): os templates só usam th:text / th:href / th:src, que escapam.
 * O único th:utext é o CSS, que é nosso (arquivos do projeto + @font-face) e não leva dado
 * do cliente — as cores do tema vão no atributo style do body, escapado e já validado como
 * #rrggbb no cadastro. A vitrine não tem nenhum script, e a CSP do &lt;head&gt; proíbe todos.
 */
@Component
public class ShowcaseRenderer {

    private static final String LIGHT_BG = "#ffffff";
    private static final String DARK_BG = "#0f1115";

    private final TemplateEngine engine;
    private final ShowcaseFonts fonts;
    private final Map<String, String> cssCache = new ConcurrentHashMap<>();

    public ShowcaseRenderer(ShowcaseFonts fonts) {
        this.fonts = fonts;
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/showcase/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(true);
        this.engine = new TemplateEngine();
        this.engine.setTemplateResolver(resolver);
    }

    /**
     * @param photoJpeg bytes da foto (só no modo INLINE; no EXPORT a foto é assets/photo.jpg)
     */
    public String render(TemplateCode template, ShowcaseData data, RenderMode mode, byte[] photoJpeg) {
        Context context = new Context(Locale.forLanguageTag(data.locale()));
        context.setVariable("view", view(template, data, mode, photoJpeg));
        return engine.process(template.code(), context);
    }

    /** Conteúdo de assets/style.css no ZIP: @font-face relativo + CSS base + CSS do modelo. */
    public String exportStylesheet(TemplateCode template, ShowcaseData data) {
        return stylesheet(template, data.theme().fontPair(), RenderMode.EXPORT);
    }

    private String stylesheet(TemplateCode template, FontPair fontPair, RenderMode mode) {
        return fonts.fontFaceCss(fontPair, mode) + css("base") + css(template.code());
    }

    // ── Modelo de visão ──────────────────────────────────────────────────────

    ShowcaseView view(TemplateCode template, ShowcaseData d, RenderMode mode, byte[] photoJpeg) {
        Locale locale = Locale.forLanguageTag(d.locale());
        Map<String, String> labels = ShowcaseLabels.forLocale(d.locale());
        ShowcaseView v = new ShowcaseView();

        v.lang = d.locale();
        v.labels = labels;
        v.name = d.businessName();
        v.category = d.category();
        v.tagline = d.tagline();
        v.title = d.businessName() + " · " + d.city();
        v.year = d.year();
        v.icon = CategoryIcon.forCategory(d.category()).fragment();

        v.aboutParagraphs = paragraphs(d.about());
        v.services = d.services() == null ? List.of() : d.services().stream()
                .map(s -> new ShowcaseView.Service(s.name(), s.description(), s.price()))
                .toList();
        v.hours = hours(d.openingHours(), locale, labels.get("closed"));

        v.address = d.address();
        v.cityLine = Stream.of(d.city(), d.region()).filter(Objects::nonNull).collect(Collectors.joining(" · "));
        v.mapsUrl = d.address() == null ? null : "https://www.google.com/maps/search/?api=1&query="
                + encode(Stream.of(d.address(), d.city(), d.region(),
                                Locale.of("", d.countryCode()).getDisplayCountry(locale))
                        .filter(Objects::nonNull).collect(Collectors.joining(", ")));
        v.phoneDisplay = d.phoneDisplay();
        v.telUrl = "tel:" + d.phoneE164();
        v.whatsappUrl = d.whatsappEnabled()
                ? "https://wa.me/" + d.phoneE164().replace("+", "") + "?text=" + encode(labels.get("whatsappMessage"))
                : null;
        v.email = d.email();
        v.mailtoUrl = d.email() == null ? null : "mailto:" + d.email();
        v.website = d.website();
        v.websiteDisplay = d.website() == null ? null : host(d.website());
        v.instagram = d.instagram();
        v.instagramDisplay = d.instagram() == null ? null : "@" + lastPathSegment(d.instagram());
        v.facebook = d.facebook();

        v.primaryCtaExternal = v.whatsappUrl != null;
        v.primaryCtaUrl = v.primaryCtaExternal ? v.whatsappUrl : v.telUrl;
        v.primaryCtaIcon = v.primaryCtaExternal ? "ui-chat" : "ui-phone";
        v.primaryCtaLabel = labels.get(v.primaryCtaExternal ? "whatsappCta" : "callCta");
        v.ctaText = labels.get(v.whatsappUrl != null ? "ctaText" : "ctaTextPhone");

        if (d.hasPhoto()) {
            v.photoSrc = mode == RenderMode.INLINE
                    ? "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(
                            Objects.requireNonNull(photoJpeg, "INLINE com foto exige os bytes da foto"))
                    : "assets/photo.jpg";
            v.photoWidth = d.photoWidth();
            v.photoHeight = d.photoHeight();
        }

        Theme theme = d.theme();
        boolean dark = theme.mode() == ThemeMode.DARK;
        v.cssVariables = cssVariables(theme);
        v.themeColor = theme.primary();
        v.bodyClass = "t-" + template.code() + (d.hasPhoto() ? " has-photo" : " no-photo") + (dark ? " is-dark" : "");
        v.inlineCss = mode == RenderMode.INLINE ? stylesheet(template, theme.fontPair(), RenderMode.INLINE) : null;
        return v;
    }

    /**
     * Variáveis CSS do tema. Secundária e destaque são opcionais no cadastro: sem elas, a
     * secundária é a primária escurecida e o destaque é a própria primária. Toda cor de texto
     * é escolhida pelo contraste (Contrast), não fixa.
     */
    static String cssVariables(Theme theme) {
        boolean dark = theme.mode() == ThemeMode.DARK;
        String primary = theme.primary();
        String secondary = theme.secondary() != null ? theme.secondary() : Contrast.mix(primary, "#000000", 0.35);
        String accent = theme.accent() != null ? theme.accent() : primary;
        String bg = dark ? DARK_BG : LIGHT_BG;
        String surface = dark ? "#171a20" : "#f5f6f8";
        String text = dark ? "#f2f3f5" : "#16181d";
        String muted = dark ? "#a7adb8" : "#565d6b";
        String border = dark ? "#2a2f38" : "#e4e7ec";

        // Título na cor primária só se ela tiver contraste de texto grande (3:1) com o fundo.
        String heading = Contrast.ratio(primary, bg) >= 3.0 ? primary : text;
        String link = Contrast.ratio(primary, bg) >= Contrast.AA_NORMAL_TEXT ? primary : text;
        // Texto sobre o gradiente primária → secundária: o que tiver o melhor pior caso.
        String onHero = bestOnBoth(primary, secondary);
        // Botão principal do hero: destaque se ele se distingue da primária, senão a cor do fundo.
        String cta = Contrast.ratio(accent, primary) >= 1.5 ? accent : bg;

        String headingFont = fontStack(theme.fontPair().heading());
        String bodyFont = fontStack(theme.fontPair().body());

        return String.join(";",
                "--primary:" + primary,
                "--on-primary:" + Contrast.bestTextOn(primary).color(),
                "--secondary:" + secondary,
                "--on-secondary:" + Contrast.bestTextOn(secondary).color(),
                "--accent:" + accent,
                "--on-accent:" + Contrast.bestTextOn(accent).color(),
                "--on-hero:" + onHero,
                "--cta:" + cta,
                "--on-cta:" + Contrast.bestTextOn(cta).color(),
                "--soft:" + Contrast.mix(primary, bg, dark ? 0.82 : 0.9),
                "--bg:" + bg,
                "--surface:" + surface,
                "--text:" + text,
                "--muted:" + muted,
                "--border:" + border,
                "--heading:" + heading,
                "--link:" + link,
                "--font-heading:" + headingFont,
                "--font-body:" + bodyFont);
    }

    private static String bestOnBoth(String a, String b) {
        double light = Math.min(Contrast.ratio(Contrast.LIGHT_TEXT, a), Contrast.ratio(Contrast.LIGHT_TEXT, b));
        double dark = Math.min(Contrast.ratio(Contrast.DARK_TEXT, a), Contrast.ratio(Contrast.DARK_TEXT, b));
        return light >= dark ? Contrast.LIGHT_TEXT : Contrast.DARK_TEXT;
    }

    private static String fontStack(String family) {
        boolean serif = Arrays.asList("Playfair Display", "Merriweather", "DM Serif Display").contains(family);
        return "'" + family + "'," + (serif ? "Georgia,'Times New Roman',serif" : "system-ui,'Segoe UI',Roboto,sans-serif");
    }

    private static List<String> paragraphs(String about) {
        if (about == null || about.isBlank()) {
            return List.of();
        }
        return Arrays.stream(about.split("\\R\\s*\\R"))
                .map(p -> p.replaceAll("\\s*\\R\\s*", " ").trim())
                .filter(p -> !p.isEmpty())
                .toList();
    }

    private static List<ShowcaseView.HourRow> hours(Map<Weekday, List<TimeRange>> hours, Locale locale,
                                                    String closedLabel) {
        if (hours == null) {
            return List.of();
        }
        List<ShowcaseView.HourRow> rows = new ArrayList<>();
        for (Weekday day : Weekday.values()) {
            String name = capitalize(day.toDayOfWeek().getDisplayName(TextStyle.FULL, locale), locale);
            List<TimeRange> ranges = hours.get(day);
            if (ranges == null || ranges.isEmpty()) {
                rows.add(new ShowcaseView.HourRow(name, closedLabel, true));
            } else {
                String text = ranges.stream().map(r -> r.open() + "–" + r.close()).collect(Collectors.joining(", "));
                rows.add(new ShowcaseView.HourRow(name, text, false));
            }
        }
        return rows;
    }

    private static String capitalize(String text, Locale locale) {
        return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(locale) + text.substring(1);
    }

    /** URLEncoder troca espaço por "+"; em query de wa.me/Maps o certo é %20 (HANDOFF §4.5). */
    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String host(String url) {
        String host = URI.create(url).getHost();
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private static String lastPathSegment(String url) {
        String path = URI.create(url).getPath();
        String[] parts = path == null ? new String[0] : path.split("/");
        for (int i = parts.length - 1; i >= 0; i--) {
            if (!parts[i].isBlank()) {
                return parts[i];
            }
        }
        return host(url);
    }

    private String css(String name) {
        return cssCache.computeIfAbsent(name, n -> {
            String path = "showcase/css/" + n + ".css";
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
                if (in == null) {
                    throw new IllegalStateException("CSS não encontrado: " + path);
                }
                return new String(in.readAllBytes(), StandardCharsets.UTF_8) + "\n";
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }
}
