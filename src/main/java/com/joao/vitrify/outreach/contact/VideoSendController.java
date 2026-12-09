package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.showcase.VideoStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Vídeo depois do aceite (HANDOFF §4.9), fora do limite diário:
 * GET  /api/videos/pending — painel "Vídeos a enviar": quem aceitou a amostra e ainda não recebeu o vídeo
 *      (quem recebeu o primeiro contato com vídeo já tem: fica de fora)
 * POST /api/clients/{id}/send-video → {waUrl, videoUrl}: baixa o envio.mp4, abre a conversa, eu anexo e envio
 */
@RestController
class VideoSendController {

    /** ready = envio.mp4 pronto; senão o botão fica desabilitado com o motivo (status/erro). */
    record PendingVideo(UUID clientId, String businessName, String city, String countryCode, String locale,
                        Instant acceptedAt, UUID showcaseId, VideoStatus videoStatus, String videoError,
                        boolean ready) {
    }

    record SentVideo(UUID contactId, String waUrl, String videoUrl, String message, String locale, Instant sentAt,
                     Instant undoUntil, String followUp) {
    }

    private final ContactService contacts;
    private final JdbcClient jdbc;

    VideoSendController(ContactService contacts, JdbcClient jdbc) {
        this.contacts = contacts;
        this.jdbc = jdbc;
    }

    @GetMapping("/api/videos/pending")
    @Transactional(readOnly = true)
    List<PendingVideo> pending() {
        return jdbc.sql("""
                        select c.id, c.business_name, c.city, c.country_code, c.locale,
                               (select max(o.decided_at) from outcome o
                                 where o.client_id = c.id and o.result = 'AMOSTRA_ACEITA') as accepted_at,
                               v.id as showcase_id, v.video_status, v.video_error
                        from client c
                        left join lateral (
                            select s.id, s.video_status, s.video_error from showcase s
                            where s.client_id = c.id and s.video_status is not null
                              and s.version = (select max(l.version) from showcase l where l.client_id = c.id)
                            limit 1) v on true
                        where c.status = 'AMOSTRA_ACEITA'
                          and not exists (select 1 from contact_attempt a
                                          where a.client_id = c.id and a.kind = 'AMOSTRA' and not a.undone
                                            and a.first_contact_mode = 'VIDEO')
                        order by accepted_at nulls last, c.business_name""")
                .query((rs, n) -> {
                    String status = rs.getString("video_status");
                    VideoStatus videoStatus = status == null ? null : VideoStatus.valueOf(status);
                    var accepted = rs.getTimestamp("accepted_at");
                    return new PendingVideo(rs.getObject("id", UUID.class), rs.getString("business_name"),
                            rs.getString("city"), rs.getString("country_code"), rs.getString("locale"),
                            accepted == null ? null : accepted.toInstant(), rs.getObject("showcase_id", UUID.class),
                            videoStatus, rs.getString("video_error"), videoStatus == VideoStatus.PRONTO);
                })
                .list();
    }

    @PostMapping("/api/clients/{clientId}/send-video")
    @ResponseStatus(HttpStatus.CREATED)
    SentVideo send(@PathVariable UUID clientId) {
        ContactService.Sent sent = contacts.send(clientId, ContactKind.VIDEO, null, null);
        ContactAttempt a = sent.attempt();
        return new SentVideo(a.getId(), sent.url(),
                "/api/showcases/" + sent.showcase().getId() + "/video?variant=envio", a.getMessageRendered(),
                a.getLocale(), a.getSentAt(), sent.undoUntil(), a.getFollowUpMessage());
    }
}
