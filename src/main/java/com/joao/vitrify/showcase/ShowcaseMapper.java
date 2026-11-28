package com.joao.vitrify.showcase;

import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.ShowcaseDtos.ShowcaseResponse;
import com.joao.vitrify.showcase.publish.PublishTarget;
import org.springframework.stereotype.Component;

/** Showcase → resposta da API (usado pelas telas de vitrine e de vídeo). */
@Component
public class ShowcaseMapper {

    private final PublishTarget publishTarget;
    private final Storage storage;

    ShowcaseMapper(PublishTarget publishTarget, Storage storage) {
        this.publishTarget = publishTarget;
        this.storage = storage;
    }

    public ShowcaseResponse toResponse(Showcase s) {
        String base = "/api/showcases/" + s.getId();
        boolean videoReady = s.getVideoStatus() == VideoStatus.PRONTO;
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
                s.getVideoAttempts(),
                s.getVideoError(),
                s.getVideoDurationMs(),
                videoReady ? base + "/video?variant=envio" : null,
                videoReady ? base + "/video?variant=master" : null,
                videoReady ? base + "/video?variant=poster" : null,
                s.getCreatedAt());
    }
}
