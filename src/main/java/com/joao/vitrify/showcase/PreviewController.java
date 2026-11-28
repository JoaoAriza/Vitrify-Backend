package com.joao.vitrify.showcase;

import java.nio.charset.StandardCharsets;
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

    /** Igual à CSP do &lt;head&gt; da vitrine, mais a regra de quem pode emoldurar. */
    static final String CSP = "default-src 'none'; img-src data:; style-src 'unsafe-inline'; font-src data:; "
            + "base-uri 'none'; form-action 'none'; frame-ancestors 'self'";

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
}
