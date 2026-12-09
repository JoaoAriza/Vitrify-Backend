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

    /** O envio.mp4 (até 15 MB, o que vai no WhatsApp); nulo enquanto o vídeo não está pronto. */
    public static String sendVideoUrl(Showcase s) {
        return videoReady(s) ? base(s) + "/video?variant=envio" : null;
    }

    /** O primeiro quadro do vídeo, para a miniatura; nulo enquanto o vídeo não está pronto. */
    public static String videoPosterUrl(Showcase s) {
        return videoReady(s) ? base(s) + "/video?variant=poster" : null;
    }

    private static boolean videoReady(Showcase s) {
        return s != null && s.getVideoStatus() == VideoStatus.PRONTO;
    }

    private static String base(Showcase s) {
        return "/api/showcases/" + s.getId();
    }

    public ShowcaseResponse toResponse(Showcase s) {
        String base = base(s);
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
                sendVideoUrl(s),
                videoReady(s) && s.getVideoMasterPath() != null ? base + "/video?variant=master" : null,
                videoPosterUrl(s),
                s.getVideoDiscardedAt(),
                s.getCreatedAt());
    }
}
