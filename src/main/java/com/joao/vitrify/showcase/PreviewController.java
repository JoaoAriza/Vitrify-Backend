package com.joao.vitrify.showcase;

import com.joao.vitrify.shared.error.ApiException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /preview/{slug}: o HTML INLINE gravado na geração. Exige login (SecurityConfig) e
 * pode ser exibido em iframe só pelo próprio dashboard (frame-ancestors 'self').
 */
@RestController
class PreviewController {

    /**
     * Igual à CSP do &lt;head&gt; da vitrine, mais a regra de quem pode emoldurar. media-src
     * 'self': os vídeos do fundo do topo e da galeria vêm de /preview/{slug}/media/.
     */
    static final String CSP = "default-src 'none'; img-src data:; media-src 'self'; style-src 'unsafe-inline'; "
            + "font-src data:; base-uri 'none'; form-action 'none'; frame-ancestors 'self'";

    private final ShowcaseService showcases;

    PreviewController(ShowcaseService showcases) {
        this.showcases = showcases;
    }

    /** Sem "produces": o 404 (ProblemDetail em JSON) viraria 406 para quem não aceita HTML. */
    @GetMapping("/preview/{slug}")
    ResponseEntity<String> preview(@PathVariable String slug) {
        Showcase showcase = showcases.getBySlug(slug);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .header("Content-Security-Policy", CSP)
                .header("X-Robots-Tag", "noindex, nofollow")
                .body(showcase.getHtml());
    }

    /**
     * Mídia da versão (os vídeos; fotos e capas já estão no HTML). Só os nomes que o snapshot
     * da versão lista — nada de caminho vindo da URL. Resource: o navegador pede o vídeo em
     * pedaços (Range) e o Spring responde 206.
     */
    @GetMapping("/preview/{slug}/media/{file}")
    ResponseEntity<Resource> media(@PathVariable String slug, @PathVariable String file) {
        Showcase showcase = showcases.getBySlug(slug);
        Path path = showcases.mediaFile(showcase, file)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Arquivo não encontrado."));
        MediaType type = file.endsWith(".mp4") ? MediaType.parseMediaType("video/mp4") : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                .header("X-Robots-Tag", "noindex, nofollow")
                .body(new FileSystemResource(path));
    }
}
