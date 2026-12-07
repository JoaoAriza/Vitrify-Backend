package com.joao.vitrify.showcase.render;

import com.joao.vitrify.client.Amenity;
import com.joao.vitrify.client.CategoryNames;
import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.client.theme.Contrast;
import com.joao.vitrify.client.theme.FontPair;
import com.joao.vitrify.client.theme.Theme;
import com.joao.vitrify.client.theme.ThemeMode;
import com.joao.vitrify.shared.i18n.PlainText;
import com.joao.vitrify.showcase.TemplateCode;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
        return renderWith(template, data, mode, RenderAssets.photoOnly(photoJpeg));
    }

    /** Com a mídia da versão (fundo do topo e galeria): no INLINE, as fotos e capas vão como data URI. */
    public String renderWith(TemplateCode template, ShowcaseData data, RenderMode mode, RenderAssets assets) {
        Context context = new Context(Locale.forLanguageTag(data.locale()));
        context.setVariable("view", view(template, data, mode, assets));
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

    ShowcaseView view(TemplateCode template, ShowcaseData d, RenderMode mode, RenderAssets assets) {
        byte[] photoJpeg = assets == null ? null : assets.photo();
        Locale locale = Locale.forLanguageTag(d.locale());
        Map<String, String> labels = ShowcaseLabels.forClient(d.locale(), d.countryCode());
        ShowcaseView v = new ShowcaseView();

        v.lang = d.locale();
        v.labels = labels;
        v.name = d.businessName();
        v.category = CategoryNames.localized(d.category(), d.locale());
        v.tagline = d.tagline();
        v.title = d.businessName() + " · " + d.city();
        v.year = d.year();
        v.icon = CategoryIcon.forCategory(d.category()).fragment();

        v.aboutParagraphs = paragraphs(d.about());
        v.services = d.services() == null ? List.of() : d.services().stream()
                .map(s -> new ShowcaseView.Service(s.name(), s.description(), prices(s.price()), s.includes()))
                .toList();
        v.hours = hours(d.openingHours(), locale, labels.get("closed"), labels.get("open24h"));

        v.address = d.address();
        v.cityLine = cityLine(d.city(), d.region());
        v.addressCity = hasCity(d.address(), d.city()) ? null : v.cityLine;
        // Quem vai até o cliente mostra o endereço (passa confiança), mas não convida a ir até lá.
        v.mapsUrl = d.address() == null || d.atCustomer() ? null : "https://www.google.com/maps/search/?api=1&query="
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
        media(template, d.mediaOrNone(), mode, assets, labels, v);

        CategoryIcon categoryIcon = CategoryIcon.forCategory(d.category());
        v.menu = FOOD.contains(categoryIcon);
        v.servicesTitle = labels.get(v.menu ? "menuTitle" : "services");
        v.includesTitle = labels.get(v.menu ? "comesWith" : "includes");
        Set<Amenity> amenities = d.amenities() == null || d.amenities().isEmpty()
                ? EnumSet.noneOf(Amenity.class) : EnumSet.copyOf(d.amenities());
        if (d.atCustomer()) {
            // Quem vai até o cliente não tem um lugar para ele visitar: ambiente, acessibilidade e
            // estacionamento (que o Google às vezes informa do endereço da sede) só confundem.
            amenities.removeIf(a -> AT_CUSTOMER_HIDDEN.contains(a.group()));
        }
        v.amenityGroups = amenityGroups(amenities, labels);
        if (d.googleRating() != null) {
            NumberFormat oneDecimal = NumberFormat.getNumberInstance(locale);
            oneDecimal.setMinimumFractionDigits(1);
            oneDecimal.setMaximumFractionDigits(1);
            v.ratingText = oneDecimal.format(d.googleRating());
            v.ratingCountText = d.googleRatingCount() == null ? labels.get("ratingOnGoogle")
                    : labels.get("ratingCount").replace("{0}",
                            NumberFormat.getIntegerInstance(locale).format(d.googleRatingCount()));
            v.stars = stars(d.googleRating().doubleValue());
            v.reviewsUrl = d.googleMapsUri();
        }
        v.testimonials = d.testimonials() == null ? List.of() : d.testimonials().stream()
                .map(t -> new ShowcaseView.Testimonial(t.text(), t.author(), stars(t.rating()),
                        labels.get("testimonialRating").replace("{0}", Integer.toString(t.rating()))))
                .toList();
        if (d.googleMapsUri() != null && v.mapsUrl != null) {
            v.mapsUrl = d.googleMapsUri(); // "Como chegar" abre o próprio lugar no Maps
        }
        v.highlights = highlights(d, v, amenities, labels);
        v.legalInfo = d.legalInfo();
        v.privacy = PrivacyNotice.of(d, v, labels);

        Theme theme = d.theme();
        boolean dark = theme.mode() == ThemeMode.DARK;
        v.cssVariables = cssVariables(theme);
        v.themeColor = theme.primary();
        v.bodyClass = "t-" + template.code() + (d.hasPhoto() ? " has-photo" : " no-photo")
                + (v.heroBg != null ? " has-hero-bg" : "") + (dark ? " is-dark" : "");
        v.inlineCss = mode == RenderMode.INLINE ? stylesheet(template, theme.fontPair(), RenderMode.INLINE) : null;
        return v;
    }

    /**
     * Fundo do topo e galeria. O fundo é a mídia própria (foto ou vídeo) ou, se o cadastro
     * ligou o fundo sem enviar mídia, a foto principal. A foto principal não se repete: se ela
     * virou o fundo, sai do lugar de sempre; no clássico o topo inteiro já é o fundo, então
     * a mídia própria toma o lugar da foto.
     */
    private static void media(TemplateCode template, ShowcaseMedia media, RenderMode mode, RenderAssets assets,
                              Map<String, String> labels, ShowcaseView v) {
        if (media.hero() != null) {
            v.heroBg = media(media.hero(), mode, assets, "");
        } else if (media.heroFromPhoto() && v.photoSrc != null) {
            v.heroBg = new ShowcaseView.Media(false, v.photoSrc, null, v.photoWidth, v.photoHeight, "");
        }
        if (v.heroBg != null && (template == TemplateCode.CLASSICO || media.hero() == null)) {
            v.photoSrc = null;
        }

        List<ShowcaseView.Media> gallery = new ArrayList<>();
        int photos = 0;
        int videos = 0;
        for (ShowcaseMedia.Item item : media.gallery() == null ? List.<ShowcaseMedia.Item>of() : media.gallery()) {
            String label = item.video()
                    ? labels.get("galleryVideo").replace("{0}", Integer.toString(++videos))
                    : labels.get("galleryPhoto").replace("{0}", Integer.toString(++photos));
            gallery.add(media(item, mode, assets, label));
        }
        v.gallery = List.copyOf(gallery);
        // O PNG é a página inteira de uma vez: com "lazy", as fotos de baixo podiam sair em branco.
        v.lazyLoading = mode == RenderMode.EXPORT ? "lazy" : null;
    }

    /**
     * EXPORT: tudo em assets/media/. INLINE: foto e capa do vídeo como data URI (o PNG e o
     * vídeo de rolagem não carregam nada da rede: o vídeo aparece pela capa); o vídeo em si
     * vem de /preview/{slug}/media/, só para quem abre a prévia no painel.
     */
    private static ShowcaseView.Media media(ShowcaseMedia.Item item, RenderMode mode, RenderAssets assets,
                                            String label) {
        if (mode == RenderMode.EXPORT) {
            return new ShowcaseView.Media(item.video(), "assets/media/" + item.file(),
                    item.poster() == null ? null : "assets/media/" + item.poster(), item.width(), item.height(), label);
        }
        String still = item.video() ? item.poster() : item.file();
        String stillUri = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(Objects.requireNonNull(
                assets == null ? null : assets.mediaBytes(still), "INLINE com mídia exige os bytes de " + still));
        return item.video()
                ? new ShowcaseView.Media(true, assets.mediaBase() + item.file(), stillUri, item.width(), item.height(),
                        label)
                : new ShowcaseView.Media(false, stillUri, null, item.width(), item.height(), label);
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
        // Estrelas: o âmbar de sempre no escuro; no claro, um âmbar mais fechado para dar 3:1 com o
        // fundo (nos depoimentos as estrelas são a única nota visível).
        String star = dark ? "#f2a516" : "#d97706";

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
                "--star:" + star,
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

    /** Ícones de comida: a lista de serviços vira "Cardápio". */
    private static final Set<CategoryIcon> FOOD = EnumSet.of(CategoryIcon.PADARIA, CategoryIcon.CAFE,
            CategoryIcon.PIZZA, CategoryIcon.HAMBURGUER, CategoryIcon.SORVETE, CategoryIcon.RESTAURANTE);

    /** O que fala do lugar, que quem atende no endereço do cliente não tem para mostrar. */
    private static final Set<Amenity.Group> AT_CUSTOMER_HIDDEN = EnumSet.of(Amenity.Group.PLACE,
            Amenity.Group.ACCESSIBILITY, Amenity.Group.PARKING);

    private static final Map<Amenity.Group, String> GROUP_ICONS = Map.of(
            Amenity.Group.SERVICE, "ui-bag",
            Amenity.Group.MENU, "ui-dish",
            Amenity.Group.PLACE, "ui-home",
            Amenity.Group.ACCESSIBILITY, "ui-access",
            Amenity.Group.PAYMENT, "ui-card",
            Amenity.Group.PARKING, "ui-parking");

    private static List<ShowcaseView.AmenityGroup> amenityGroups(Set<Amenity> amenities, Map<String, String> labels) {
        List<ShowcaseView.AmenityGroup> groups = new ArrayList<>();
        for (Amenity.Group group : Amenity.Group.values()) {
            List<String> items = amenities.stream()
                    .filter(a -> a.group() == group)
                    .map(a -> labels.get("amenity." + a.name()))
                    .toList();
            if (!items.isEmpty()) {
                groups.add(new ShowcaseView.AmenityGroup(GROUP_ICONS.get(group),
                        labels.get("amenityGroup." + group.name()), items));
            }
        }
        return groups;
    }

    /** 4,7 → ★★★★½ ("ui-star" cheia, "ui-star-half", "ui-star-empty"). */
    static List<String> stars(double rating) {
        List<String> stars = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            double fill = rating - (i - 1);
            stars.add(fill >= 0.75 ? "ui-star" : fill >= 0.25 ? "ui-star-half" : "ui-star-empty");
        }
        return stars;
    }

    /**
     * Até 4 destaques logo abaixo do topo, do que o cadastro tem: nota, como atende, dias
     * abertos, pagamento, acessibilidade, WhatsApp/telefone e a cidade (sempre há algo).
     */
    private static List<ShowcaseView.Highlight> highlights(ShowcaseData d, ShowcaseView v, Set<Amenity> amenities,
                                                           Map<String, String> labels) {
        List<ShowcaseView.Highlight> found = new ArrayList<>();
        if (v.ratingText != null) {
            found.add(new ShowcaseView.Highlight("ui-star", labels.get("hlRatingTitle").replace("{0}", v.ratingText),
                    v.ratingCountText));
        }
        // Como atende (comida, loja, beleza, oficina…): os 3 primeiros que o negócio tiver.
        List<String> service = first(3, labelsOf(amenities, labels, Amenity.DELIVERY, Amenity.TAKEOUT, Amenity.DINE_IN,
                Amenity.CURBSIDE_PICKUP, Amenity.IN_STORE_PICKUP, Amenity.ONLINE_SALES, Amenity.APPOINTMENTS,
                Amenity.WALK_INS, Amenity.HOME_SERVICE, Amenity.ONLINE_SERVICE, Amenity.EMERGENCY,
                Amenity.PICKUP_AND_DELIVERY, Amenity.TRIAL_CLASS));
        if (!service.isEmpty()) {
            found.add(new ShowcaseView.Highlight("ui-bag", labels.get("hlServiceTitle"), String.join(" · ", service)));
        }
        long openDays = d.openingHours() == null ? 0 : d.openingHours().values().stream()
                .filter(ranges -> ranges != null && !ranges.isEmpty()).count();
        if (openDays > 0) {
            found.add(new ShowcaseView.Highlight("ui-clock", labels.get("hlHoursTitle"), openDays == 7
                    ? labels.get("hlEveryDay") : labels.get("hlOpenDays").replace("{0}", Long.toString(openDays))));
        }
        List<String> payment = first(3, labelsOf(amenities, labels, Amenity.CREDIT_CARD, Amenity.DEBIT_CARD,
                Amenity.NFC, Amenity.PIX, Amenity.INSTALLMENTS));
        if (!payment.isEmpty()) {
            found.add(new ShowcaseView.Highlight("ui-card", labels.get("hlPaymentTitle"), String.join(" · ", payment)));
        }
        if (amenities.stream().anyMatch(a -> a.group() == Amenity.Group.ACCESSIBILITY)) {
            found.add(new ShowcaseView.Highlight("ui-access", labels.get("hlAccessTitle"), labels.get("hlAccessText")));
        }
        if (v.whatsappUrl != null) {
            found.add(new ShowcaseView.Highlight("ui-chat", labels.get("hlWhatsappTitle"), labels.get("hlWhatsappText")));
        } else {
            found.add(new ShowcaseView.Highlight("ui-phone", labels.get("hlCallTitle"), labels.get("hlCallText")));
        }
        found.add(new ShowcaseView.Highlight("ui-pin", d.city(),
                labels.get(d.atCustomer() ? "hlComeToYouText" : "hlVisitText")));
        return List.copyOf(found.subList(0, Math.min(4, found.size())));
    }

    private static List<String> first(int max, List<String> items) {
        return items.subList(0, Math.min(max, items.size()));
    }

    private static List<String> labelsOf(Set<Amenity> amenities, Map<String, String> labels, Amenity... wanted) {
        List<String> found = new ArrayList<>();
        for (Amenity amenity : wanted) {
            if (amenities.contains(amenity)) {
                found.add(labels.get("amenity." + amenity.name()));
            }
        }
        return found;
    }

    /** "Carro pequeno €120 | SUV €150" → um preço por variação. */
    static List<String> prices(String price) {
        return price == null ? List.of() : Arrays.stream(price.split("\\|")).map(String::trim)
                .filter(p -> !p.isEmpty()).toList();
    }

    /** "Maringá · PR"; sem a região quando ela repete a cidade ("Lisboa") ou é uma letra só ("Dublin · D"). */
    static String cityLine(String city, String region) {
        boolean useful = region != null && region.trim().length() > 1 && !PlainText.same(region, city);
        return useful ? city + " · " + region : city;
    }

    /**
     * O endereço já diz a cidade? "Av. Afonso III 71 B, 1900-042 Lisboa" sim, e a linha de baixo a
     * repetiria. Antes da primeira vírgula é a rua: "R. Maringá, 50" não diz que é em Maringá.
     */
    static boolean hasCity(String address, String city) {
        int street = address == null ? -1 : address.indexOf(',');
        return street >= 0 && ("-" + PlainText.slug(address.substring(street), 500) + "-")
                .contains("-" + PlainText.slug(city, 200) + "-");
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

    /** O dia todo no cadastro: é assim que a importação grava o "aberto 24 h" do Google. */
    private static final TimeRange ALL_DAY = new TimeRange("00:00", "23:59");

    /** Fecha à meia-noite: "07:00–24:00" diz o que o cliente entende; "07:00–00:00" parece um engano. */
    private static String closing(String close) {
        return "00:00".equals(close) ? "24:00" : close;
    }

    private static List<ShowcaseView.HourRow> hours(Map<Weekday, List<TimeRange>> hours, Locale locale,
                                                    String closedLabel, String allDayLabel) {
        if (hours == null) {
            return List.of();
        }
        List<ShowcaseView.HourRow> rows = new ArrayList<>();
        for (Weekday day : Weekday.values()) {
            String name = capitalize(day.toDayOfWeek().getDisplayName(TextStyle.FULL, locale), locale);
            List<TimeRange> ranges = hours.get(day);
            if (ranges == null || ranges.isEmpty()) {
                rows.add(new ShowcaseView.HourRow(name, closedLabel, true));
            } else if (ranges.equals(List.of(ALL_DAY))) {
                rows.add(new ShowcaseView.HourRow(name, allDayLabel, false));
            } else {
                String text = ranges.stream().map(r -> r.open() + "–" + closing(r.close())).collect(Collectors.joining(", "));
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
