package com.joao.vitrify.showcase.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.showcase.ShowcaseScreenshotter;
import com.joao.vitrify.showcase.TemplateCode;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Fundo do topo (foto ou vídeo) e galeria nos 3 modelos, sem subir o Spring. */
class ShowcaseMediaRenderTest {

    private static final ShowcaseScreenshotter SCREENSHOTTER = new ShowcaseScreenshotter();

    private final ShowcaseRenderer renderer = new ShowcaseRenderer(new ShowcaseFonts());

    @AfterAll
    static void closeBrowser() throws InterruptedException {
        SCREENSHOTTER.destroy();
    }

    static final ShowcaseMedia.Item HERO_VIDEO = new ShowcaseMedia.Item(true, "hero.mp4", "hero-poster.jpg", 1280, 720);
    static final ShowcaseMedia.Item HERO_PHOTO = new ShowcaseMedia.Item(false, "hero.jpg", null, 1920, 1080);
    static final List<ShowcaseMedia.Item> GALLERY = List.of(
            new ShowcaseMedia.Item(false, "gallery-1.jpg", null, 1200, 800),
            new ShowcaseMedia.Item(true, "gallery-2.mp4", "gallery-2-poster.jpg", 1280, 720),
            new ShowcaseMedia.Item(false, "gallery-3.jpg", null, 800, 1200));

    static ShowcaseData withMedia(ShowcaseData d, ShowcaseMedia media) {
        return new ShowcaseData(d.businessName(), d.category(), d.city(), d.region(), d.countryCode(), d.address(),
                d.phoneE164(), d.phoneDisplay(), d.whatsappEnabled(), d.email(), d.website(), d.instagram(),
                d.facebook(), d.tagline(), d.about(), d.services(), d.openingHours(), d.locale(), d.theme(),
                d.hasPhoto(), d.photoWidth(), d.photoHeight(), d.year(), d.amenities(), d.googleRating(),
                d.googleRatingCount(), d.googleMapsUri(), media, d.testimonials());
    }

    static byte[] jpeg(Color color, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }

    static Map<String, byte[]> stills() throws IOException {
        return Map.of(
                "hero-poster.jpg", jpeg(new Color(220, 30, 30), 1280, 720),
                "hero.jpg", jpeg(new Color(30, 120, 220), 1920, 1080),
                "gallery-1.jpg", jpeg(new Color(40, 160, 90), 1200, 800),
                "gallery-2-poster.jpg", jpeg(new Color(200, 160, 40), 1280, 720),
                "gallery-3.jpg", jpeg(new Color(120, 60, 160), 800, 1200));
    }

    /** A classe do &lt;body&gt; (o CSS inline também cita "has-hero-bg", então não basta procurar no HTML). */
    static String bodyClass(String html) {
        var body = Pattern.compile("<body class=\"([^\"]*)\"").matcher(html);
        assertThat(body.find()).isTrue();
        return body.group(1);
    }

    private String inline(TemplateCode template, ShowcaseData data, boolean withPhoto) throws IOException {
        return renderer.renderWith(template, data, RenderMode.INLINE,
                new RenderAssets(withPhoto ? ShowcaseRendererTest.photo() : null, stills(), "navalha-x1/media/"));
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void inlineTemVideoNoFundoEGaleriaComCapasEmDataUri(TemplateCode template) throws IOException {
        ShowcaseData data = withMedia(ShowcaseRendererTest.data(false, "pt-BR", "Barbearia Navalha"),
                new ShowcaseMedia(HERO_VIDEO, false, GALLERY));

        String html = inline(template, data, false);

        assertThat(bodyClass(html)).contains("has-hero-bg");
        assertThat(html).contains("class=\"hero-bg\"", "class=\"hero-bg hero-bg-video\"",
                "src=\"navalha-x1/media/hero.mp4\"", "src=\"navalha-x1/media/gallery-2.mp4\"");
        assertThat(html).contains("autoplay", "muted", "loop", "playsinline");
        assertThat(html).contains("id=\"galeria\"", ">Galeria<", "alt=\"Foto 1\"", "alt=\"Vídeo 1\"", "alt=\"Foto 2\"");
        // O PNG é a página inteira: nada de lazy no INLINE.
        assertThat(html).doesNotContain("loading=");
        assertThat(html).contains("media-src 'self'").doesNotContainPattern("\\sth:[a-z-]+=");
        // Imagens só como data URI (o PNG não busca nada); só o vídeo aponta para a prévia.
        var img = Pattern.compile("<img[^>]*\\ssrc=\"([^\"]*)\"").matcher(html);
        int images = 0;
        while (img.find()) {
            assertThat(img.group(1)).startsWith("data:image/jpeg;base64,");
            images++;
        }
        assertThat(images).isEqualTo(4); // capa do fundo + 2 fotos + capa do vídeo da galeria
        // Sem ícone de categoria no topo: o fundo é a imagem.
        assertThat(html).doesNotContain("class=\"hero-icon\"", "class=\"intro-icon\"", "class=\"media-panel\"");

        Path out = Path.of("target", "showcase-preview", template.code() + "-midia.html");
        Files.createDirectories(out.getParent());
        Files.writeString(out, html, StandardCharsets.UTF_8);
    }

    @Test
    void exportApontaParaAssetsMediaECarregaAGaleriaSobDemanda() throws IOException {
        ShowcaseData data = withMedia(ShowcaseRendererTest.data(true, "pt-BR", "Navalha"),
                new ShowcaseMedia(HERO_VIDEO, false, GALLERY));

        String html = renderer.render(TemplateCode.CLASSICO, data, RenderMode.EXPORT, null);

        assertThat(html).contains("src=\"assets/media/hero-poster.jpg\"", "src=\"assets/media/hero.mp4\"",
                "src=\"assets/media/gallery-1.jpg\"", "src=\"assets/media/gallery-2-poster.jpg\"",
                "src=\"assets/media/gallery-2.mp4\"", "loading=\"lazy\"");
        assertThat(html).doesNotContain("data:image/jpeg", "navalha-x1");
    }

    @Test
    void fundoLigadoSemMidiaPropriaUsaAFotoPrincipalSemRepetirEla() throws IOException {
        ShowcaseData data = withMedia(ShowcaseRendererTest.data(true, "pt-BR", "Navalha"),
                new ShowcaseMedia(null, true, List.of()));

        String classico = inline(TemplateCode.CLASSICO, data, true);
        String moderno = inline(TemplateCode.MODERNO, data, true);
        String minimal = inline(TemplateCode.MINIMAL, data, true);

        for (String html : List.of(classico, moderno, minimal)) {
            assertThat(bodyClass(html)).contains("has-hero-bg");
            assertThat(html).contains("class=\"hero-bg\"").doesNotContain("<video", "id=\"galeria\"");
            assertThat(html.split("data:image/jpeg;base64,", -1)).hasSize(2); // a foto aparece uma vez só
        }
        assertThat(classico).doesNotContain("class=\"hero-photo\"");
        assertThat(moderno).doesNotContain("class=\"split-media\"", "class=\"media-photo\"");
        assertThat(minimal).doesNotContain("class=\"intro-photo\"", "class=\"intro-icon\"");
    }

    @Test
    void fundoProprioMantemAFotoPrincipalNoModernoENoMinimal() throws IOException {
        ShowcaseData data = withMedia(ShowcaseRendererTest.data(true, "pt-BR", "Navalha"),
                new ShowcaseMedia(HERO_PHOTO, false, List.of()));

        assertThat(inline(TemplateCode.MODERNO, data, true)).contains("class=\"hero-bg\"", "class=\"media-photo\"");
        assertThat(inline(TemplateCode.MINIMAL, data, true)).contains("class=\"hero-bg\"", "class=\"intro-photo\"");
        // No clássico o topo inteiro já é a imagem: a mídia própria toma o lugar da foto.
        assertThat(inline(TemplateCode.CLASSICO, data, true)).contains("class=\"hero-bg\"")
                .doesNotContain("class=\"hero-photo\"");
    }

    @ParameterizedTest
    @EnumSource(TemplateCode.class)
    void versaoSemMidiaFicaComoAntes(TemplateCode template) {
        String html = renderer.render(template, ShowcaseRendererTest.data(false, "pt-BR", "Navalha"),
                RenderMode.INLINE, null);

        assertThat(bodyClass(html)).doesNotContain("has-hero-bg");
        assertThat(html).doesNotContain("class=\"hero-bg", "<video", "id=\"galeria\"", ">Galeria<");
    }

    @Test
    void soAGaleriaSemFundo() throws IOException {
        ShowcaseData data = withMedia(ShowcaseRendererTest.data(false, "pt-BR", "Navalha"),
                new ShowcaseMedia(null, false, GALLERY.subList(0, 1)));

        String html = inline(TemplateCode.CLASSICO, data, false);

        assertThat(bodyClass(html)).doesNotContain("has-hero-bg");
        assertThat(html).doesNotContain("class=\"hero-bg").contains("class=\"hero-icon\"")
                .contains("href=\"#galeria\"", "id=\"galeria\"", "alt=\"Foto 1\"");
    }

    @ParameterizedTest
    @CsvSource({"en, Gallery", "es, Galería", "fr, Galerie", "it, Galleria", "de, Galerie", "pt-PT, Galeria",
                "pt-BR, Galeria", "pl, Galeria"})
    void galeriaEmTodosOsIdiomas(String locale, String title) throws IOException {
        ShowcaseData data = withMedia(ShowcaseRendererTest.data(false, locale, "Navalha"),
                new ShowcaseMedia(null, false, GALLERY));

        String html = inline(TemplateCode.MODERNO, data, false);

        assertThat(html).contains(">" + title + "<").doesNotContain("{0}", "galleryPhoto", "galleryVideo");
        Map<String, String> labels = ShowcaseLabels.forLocale(locale);
        assertThat(labels.get("galleryPhoto")).contains("{0}");
        assertThat(labels.get("galleryVideo")).contains("{0}");
    }

    /**
     * O PNG (e o vídeo de rolagem) não carregam nada da rede: no lugar do vídeo do fundo tem
     * que aparecer a capa — vermelha aqui —, não um retângulo preto.
     */
    @Test
    void noPngACapaApareceNoLugarDoVideo() throws IOException {
        ShowcaseData data = withMedia(ShowcaseRendererTest.data(false, "pt-BR", "Navalha"),
                new ShowcaseMedia(HERO_VIDEO, false, List.of()));
        String html = inline(TemplateCode.CLASSICO, data, false);

        byte[] png = SCREENSHOTTER.capture(html, ShowcaseScreenshotter.Device.DESKTOP);

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        double scale = ShowcaseScreenshotter.Device.DESKTOP.scale();
        // Canto direito, logo abaixo da barra do topo: só a capa com a película mais clara.
        Color pixel = new Color(image.getRGB((int) (image.getWidth() * 0.92), (int) (110 * scale)));
        assertThat(pixel.getRed()).as("vermelho da capa (%s)", pixel).isGreaterThan(150);
        assertThat(pixel.getGreen()).isLessThan(80);
        assertThat(pixel.getBlue()).isLessThan(80);
        Files.write(Path.of("target", "showcase-preview", "classico-midia.png"), png);
    }
}
