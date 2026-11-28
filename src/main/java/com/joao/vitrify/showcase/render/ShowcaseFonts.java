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
 * Fontes self-hosted (HANDOFF §4.4): woff2 latinos de pacotes Fontsource (OFL), em
 * src/main/resources/showcase/fonts com a licença de cada família. Nada de Google Fonts
 * remoto — carregar fonte do Google expõe o IP do visitante (problema de GDPR na UE).
 *
 * <p>O subset "latin" cobre pt, es, fr, de e it (acentos, ç, ß, ü, €).
 */
@Component
public class ShowcaseFonts {

    static final String RESOURCE_DIR = "showcase/fonts/";

    /** Um arquivo de fonte: família CSS, peso e o nome do woff2. */
    public record FontFile(String family, int weight, String file) {

        public String licenseFile() {
            return file.substring(0, file.indexOf("-latin-")) + "-OFL.txt";
        }
    }

    private final Map<String, byte[]> cache = new ConcurrentHashMap<>();

    /** Arquivos usados por um par: título num peso, texto em 400 e 700 (sem duplicar). */
    public List<FontFile> filesFor(FontPair pair) {
        Map<String, FontFile> files = new LinkedHashMap<>();
        FontFile heading = file(pair.heading(), headingWeight(pair.heading()));
        files.put(heading.file(), heading);
        for (int weight : new int[] {400, 700}) {
            FontFile body = file(pair.body(), weight);
            files.putIfAbsent(body.file(), body);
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
                    .append("src:url(").append(src).append(") format('woff2');}\n");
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

    private static FontFile file(String family, int weight) {
        String slug = family.toLowerCase(Locale.ROOT).replace(' ', '-');
        return new FontFile(family, weight, slug + "-latin-" + weight + "-normal.woff2");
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
