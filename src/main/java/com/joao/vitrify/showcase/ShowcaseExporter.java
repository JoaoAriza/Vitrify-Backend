package com.joao.vitrify.showcase;

import com.joao.vitrify.showcase.render.RenderMode;
import com.joao.vitrify.showcase.render.ShowcaseData;
import com.joao.vitrify.showcase.render.ShowcaseFonts;
import com.joao.vitrify.showcase.render.ShowcaseRenderer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Component;

/**
 * ZIP estático publicável (HANDOFF §4.4, saída 3): index.html no modo EXPORT + assets/.
 * Funciona aberto direto do disco e em qualquer hospedagem estática.
 *
 * <pre>
 * index.html
 * assets/style.css
 * assets/fonts/*.woff2 (+ a licença OFL de cada família)
 * assets/photo.jpg      (se houver foto)
 * LEIAME.txt
 * </pre>
 */
@Component
class ShowcaseExporter {

    /** Datas fixas nas entradas: o mesmo snapshot gera exatamente o mesmo ZIP. */
    private static final FileTime FIXED_TIME = FileTime.from(Instant.parse("2026-01-01T00:00:00Z"));

    private final ShowcaseRenderer renderer;
    private final ShowcaseFonts fonts;

    ShowcaseExporter(ShowcaseRenderer renderer, ShowcaseFonts fonts) {
        this.renderer = renderer;
        this.fonts = fonts;
    }

    byte[] zip(Showcase showcase, byte[] photo) {
        ShowcaseData data = showcase.getDataSnapshot();
        TemplateCode template = showcase.getTemplateCode();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            put(zip, "index.html", renderer.render(template, data, RenderMode.EXPORT, null).getBytes(StandardCharsets.UTF_8));
            put(zip, "assets/style.css", renderer.exportStylesheet(template, data).getBytes(StandardCharsets.UTF_8));
            Set<String> licenses = new HashSet<>(); // dois pesos da mesma família = uma licença só
            for (ShowcaseFonts.FontFile font : fonts.filesFor(data.theme().fontPair())) {
                put(zip, "assets/fonts/" + font.file(), fonts.bytes(font.file()));
                if (licenses.add(font.licenseFile())) {
                    put(zip, "assets/fonts/" + font.licenseFile(), fonts.license(font));
                }
            }
            if (photo != null) {
                put(zip, "assets/photo.jpg", photo);
            }
            put(zip, "LEIAME.txt", readme(showcase).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setLastModifiedTime(FIXED_TIME);
        zip.putNextEntry(entry);
        zip.write(content);
        zip.closeEntry();
    }

    private static String readme(Showcase showcase) {
        return """
                Vitrine "%s" — modelo %s, versão %d.

                Site estático: abra o index.html no navegador, ou publique a pasta inteira
                (index.html + assets/) em qualquer hospedagem estática.

                Fontes: arquivos .woff2 com licença SIL Open Font License (OFL) — a licença
                de cada família está em assets/fonts/. Nenhum recurso é carregado de fora.
                """.formatted(showcase.getDataSnapshot().businessName(), showcase.getTemplateCode().code(),
                showcase.getVersion());
    }
}
