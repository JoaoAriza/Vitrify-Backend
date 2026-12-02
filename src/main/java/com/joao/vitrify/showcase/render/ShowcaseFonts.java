package com.joao.vitrify.showcase.render;

import com.joao.vitrify.client.theme.FontPair;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Fontes self-hosted (HANDOFF §4.4): woff2 de pacotes Fontsource 5.3.0 (OFL), em
 * src/main/resources/showcase/fonts com a licença de cada família. Nada de Google Fonts
 * remoto — carregar fonte do Google expõe o IP do visitante (problema de GDPR na UE).
 *
 * <p>Dois subsets por arquivo de fonte, com o unicode-range oficial do Fontsource: o "latin"
 * cobre pt, es, fr, de e it (acentos, ç, ß, ü, €); o "latin-ext" cobre o polonês (ą ć ę ł ń ś ź
 * ż) e nomes com letras do Leste Europeu em qualquer idioma. O navegador só usa o latin-ext
 * nas letras que estão no intervalo dele.
 */
@Component
public class ShowcaseFonts {

    static final String RESOURCE_DIR = "showcase/fonts/";

    /** Subsets do Fontsource, na ordem do @font-face (o latin primeiro, como no pacote). */
    enum Subset {
        LATIN("latin", "U+0000-00FF,U+0131,U+0152-0153,U+02BB-02BC,U+02C6,U+02DA,U+02DC,U+0304,U+0308,"
                + "U+0329,U+2000-206F,U+20AC,U+2122,U+2191,U+2193,U+2212,U+2215,U+FEFF,U+FFFD"),
        LATIN_EXT("latin-ext", "U+0100-02BA,U+02BD-02C5,U+02C7-02CC,U+02CE-02D7,U+02DD-02FF,U+0304,U+0308,"
                + "U+0329,U+1D00-1DBF,U+1E00-1E9F,U+1EF2-1EFF,U+2020,U+20A0-20AB,U+20AD-20C0,U+2113,"
                + "U+2C60-2C7F,U+A720-A7FF");

        private final String slug;
        private final String unicodeRange;

        Subset(String slug, String unicodeRange) {
            this.slug = slug;
            this.unicodeRange = unicodeRange;
        }
    }

    /** Um arquivo de fonte: família CSS, peso, o nome do woff2 e o intervalo de caracteres. */
    public record FontFile(String family, int weight, String file, String unicodeRange) {

        public String licenseFile() {
            return file.substring(0, file.indexOf("-latin-")) + "-OFL.txt";
        }
    }

    private final Map<String, byte[]> cache = new ConcurrentHashMap<>();

    /** Arquivos usados por um par: título num peso, texto em 400 e 700 (sem duplicar), cada um nos dois subsets. */
    public List<FontFile> filesFor(FontPair pair) {
        Map<String, FontFile> files = new LinkedHashMap<>();
        for (Subset subset : Subset.values()) {
            FontFile heading = file(pair.heading(), headingWeight(pair.heading()), subset);
            files.putIfAbsent(heading.file(), heading);
            for (int weight : new int[] {400, 700}) {
                FontFile body = file(pair.body(), weight, subset);
                files.putIfAbsent(body.file(), body);
            }
        }
        return new ArrayList<>(files.values());
    }

    /** @font-face de todas as fontes do par; src em data URI (INLINE) ou relativo (EXPORT). */
    public String fontFaceCss(FontPair pair, RenderMode mode) {
        StringBuilder css = new StringBuilder();
        for (FontFile font : filesFor(pair)) {
            String src = mode == RenderMode.INLINE
                    ? "data:font/woff2;base64," + Base64.getEncoder().encodeToString(bytes(font.file()))
                    : "fonts/" + font.file();
            css.append("@font-face{font-family:'").append(font.family()).append("';font-style:normal;")
                    .append("font-weight:").append(font.weight()).append(";font-display:swap;")
                    .append("src:url(").append(src).append(") format('woff2');")
                    .append("unicode-range:").append(font.unicodeRange()).append(";}\n");
        }
        return css.toString();
    }

    public byte[] bytes(String file) {
        return cache.computeIfAbsent(file, ShowcaseFonts::load);
    }

    public byte[] license(FontFile font) {
        return load(font.licenseFile());
    }

    /** DM Serif Display só existe em 400; os outros títulos usam 700. */
    private static int headingWeight(String family) {
        return family.equals("DM Serif Display") ? 400 : 700;
    }

    private static FontFile file(String family, int weight, Subset subset) {
        String slug = family.toLowerCase(Locale.ROOT).replace(' ', '-');
        return new FontFile(family, weight, slug + "-" + subset.slug + "-" + weight + "-normal.woff2", subset.unicodeRange);
    }

    private static byte[] load(String file) {
        try (InputStream in = ShowcaseFonts.class.getClassLoader().getResourceAsStream(RESOURCE_DIR + file)) {
            if (in == null) {
                throw new IllegalStateException("fonte não encontrada nos resources: " + file);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
