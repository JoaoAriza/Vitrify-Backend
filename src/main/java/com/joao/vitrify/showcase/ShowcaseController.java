package com.joao.vitrify.showcase;

import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.ShowcaseDtos.GenerationResponse;
import com.joao.vitrify.showcase.ShowcaseDtos.ShowcaseResponse;
import com.joao.vitrify.showcase.ShowcaseScreenshotter.Device;
import com.joao.vitrify.showcase.publish.PublishTarget;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ShowcaseController {

    private final ShowcaseService showcases;
    private final ShowcaseArtifacts artifacts;
    private final PublishTarget publishTarget;
    private final Storage storage;

    ShowcaseController(ShowcaseService showcases, ShowcaseArtifacts artifacts, PublishTarget publishTarget,
                       Storage storage) {
        this.showcases = showcases;
        this.artifacts = artifacts;
        this.publishTarget = publishTarget;
        this.storage = storage;
    }

    /** Gera os 3 modelos numa versão nova; depois do commit, os PNGs e os ZIPs. */
    @PostMapping("/api/clients/{clientId}/showcases")
    ResponseEntity<GenerationResponse> generate(@PathVariable UUID clientId) {
        List<Showcase> created = showcases.createVersion(clientId);

        List<String> problems = new ArrayList<>();
        boolean screenshotsBroken = false;
        for (Showcase showcase : created) {
            artifacts.zip(showcase.getId());
            if (screenshotsBroken) {
                continue;
            }
            try {
                artifacts.png(showcase.getId(), Device.DESKTOP);
            } catch (ApiException e) {
                // Mesmo motivo para os 3 (ex.: Chromium não instalado): não insiste.
                problems.add(e.getMessage());
                screenshotsBroken = true;
            }
        }

        List<ShowcaseResponse> body = created.stream().map(s -> toResponse(showcases.get(s.getId()))).toList();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new GenerationResponse(created.getFirst().getVersion(), body, problems));
    }

    /** Todas as versões, da mais nova para a mais antiga; dentro da versão, na ordem dos modelos. */
    @GetMapping("/api/clients/{clientId}/showcases")
    List<ShowcaseResponse> list(@PathVariable UUID clientId) {
        return showcases.listByClient(clientId).stream()
                .sorted(Comparator.comparingInt(Showcase::getVersion).reversed()
                        .thenComparing(Showcase::getTemplateCode))
                .map(this::toResponse)
                .toList();
    }

    @GetMapping("/api/showcases/{id}/png")
    ResponseEntity<byte[]> png(@PathVariable UUID id, @RequestParam(defaultValue = "desktop") String device) {
        Device target = Device.fromCode(device);
        Showcase showcase = showcases.get(id);
        byte[] png = artifacts.png(id, target);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.noCache().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(showcase.getSlug() + "-" + target.code() + ".png").build().toString())
                .body(png);
    }

    @GetMapping("/api/showcases/{id}/zip")
    ResponseEntity<byte[]> zip(@PathVariable UUID id) {
        Showcase showcase = showcases.get(id);
        byte[] zip = artifacts.zip(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("vitrine-" + showcase.getSlug() + ".zip").build().toString())
                .body(zip);
    }

    private ShowcaseResponse toResponse(Showcase s) {
        String base = "/api/showcases/" + s.getId();
        return new ShowcaseResponse(
                s.getId(),
                s.getClientId(),
                s.getTemplateCode(),
                s.getVersion(),
                s.getSlug(),
                publishTarget.urlOf(s),
                base + "/png?device=desktop",
                base + "/png?device=mobile",
                base + "/zip",
                storage.exists(s.getPngDesktopPath()) && storage.exists(s.getPngMobilePath()),
                storage.exists(s.getZipPath()),
                s.getVideoStatus(),
                s.getCreatedAt());
    }
}
