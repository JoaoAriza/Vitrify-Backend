package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.outreach.contact.ContactService.Preview;
import com.joao.vitrify.outreach.contact.ContactService.Sent;
import com.joao.vitrify.outreach.template.MessageComposer;
import com.joao.vitrify.settings.FirstContactMode;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.showcase.Showcase;
import com.joao.vitrify.showcase.ShowcaseMapper;
import com.joao.vitrify.showcase.TemplateCode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET  /api/clients/{id}/contact-preview?kind=AMOSTRA|TEXTO — o que sairia e por que não pode
 * GET  /api/clients/{id}/whatsapp-link — link da conversa (só depois do 1º contato; senão 409)
 * POST /api/clients/{id}/contacts — registra a conversa e devolve o link (AMOSTRA → 409: sai pela Fila do dia)
 * POST /api/contacts/{id}/undo — até 10 s depois
 * GET  /api/clients/{id}/contacts — histórico
 */
@RestController
class ContactController {

    /** videoUrl e videoPosterUrl só com o vídeo pronto. */
    record ShowcaseRef(UUID id, TemplateCode templateCode, int version, String pngUrl, String videoUrl,
                       String videoPosterUrl) {

        static ShowcaseRef of(Showcase s) {
            return s == null ? null : new ShowcaseRef(s.getId(), s.getTemplateCode(), s.getVersion(),
                    "/api/showcases/" + s.getId() + "/png?device=mobile", ShowcaseMapper.sendVideoUrl(s),
                    ShowcaseMapper.videoPosterUrl(s));
        }
    }

    /**
     * Só em kind = AMOSTRA: firstContactMode, de que jeito sairia o primeiro contato; deadSite, o site que a
     * mensagem diz que não abre mais (null = não é o caso); googleHoursMissing, se a mensagem diz que a ficha está
     * sem horário. googleMapsUri: a ficha dele, para conferir.
     */
    record PreviewResponse(ContactKind kind, String locale, String message, String url, boolean canSend,
                           List<String> blockers, UUID templateId, String templateName, ShowcaseRef showcase,
                           String phoneType, boolean whatsappEnabled, long sentToday, int dailyCap,
                           Instant nextAllowedAt, Instant windowOpensAt, Instant windowClosesAt,
                           String brakeReason, String followUp, FirstContactMode firstContactMode,
                           String deadSite, boolean googleHoursMissing, String googleMapsUri) {
    }

    record WhatsappLinkResponse(String url, String message, String locale, String phoneType) {
    }

    record SendRequest(ContactKind kind, UUID showcaseId, UUID templateId) {
    }

    record SendResponse(UUID contactId, ContactKind kind, String url, String message, String locale,
                        ShowcaseRef showcase, Instant sentAt, Instant undoUntil, String followUp) {
    }

    record ContactResponse(UUID id, ContactKind kind, String locale, String message, UUID showcaseId,
                           UUID templateId, Instant sentAt, boolean undone, Instant undoUntil, String followUp,
                           FirstContactMode firstContactMode) {

        static ContactResponse of(ContactAttempt a) {
            return new ContactResponse(a.getId(), a.getKind(), a.getLocale(), a.getMessageRendered(),
                    a.getShowcaseId(), a.getTemplateId(), a.getSentAt(), a.isUndone(), ContactService.undoUntil(a),
                    a.getFollowUpMessage(), a.getFirstContactMode());
        }
    }

    private final ContactService contacts;
    private final ClientRepository clients;

    ContactController(ContactService contacts, ClientRepository clients) {
        this.contacts = contacts;
        this.clients = clients;
    }

    @GetMapping("/api/clients/{clientId}/contact-preview")
    PreviewResponse preview(@PathVariable UUID clientId,
                            @RequestParam(defaultValue = "AMOSTRA") ContactKind kind,
                            @RequestParam(required = false) UUID showcaseId,
                            @RequestParam(required = false) UUID templateId) {
        Preview p = contacts.preview(clientId, kind, showcaseId, templateId);
        Client client = clients.findById(clientId).orElseThrow();
        return new PreviewResponse(p.kind(), p.locale(), p.message(), p.url(), p.canSend(), p.blockers(),
                p.templateId(), p.templateName(), ShowcaseRef.of(p.showcase()), client.getPhoneType(),
                client.isWhatsappEnabled(), p.sentToday(), p.dailyCap(), p.nextAllowedAt(), p.windowOpensAt(),
                p.windowClosesAt(), p.brakeReason(), p.followUp(), p.firstContactMode(),
                p.kind() == ContactKind.AMOSTRA ? MessageComposer.deadSiteOf(client) : null,
                p.kind() == ContactKind.AMOSTRA && client.needsHoursNotice(),
                client.getGoogleMapsUri());
    }

    /** Spec §6: link da conversa, só para quem já recebeu o primeiro contato (senão 409). */
    @GetMapping("/api/clients/{clientId}/whatsapp-link")
    WhatsappLinkResponse whatsappLink(@PathVariable UUID clientId, @RequestParam(required = false) UUID templateId) {
        Preview p = contacts.preview(clientId, ContactKind.TEXTO, null, templateId);
        if (!p.canSend()) {
            throw new ApiException(HttpStatus.CONFLICT, String.join(" ", p.blockers()));
        }
        Client client = clients.findById(clientId).orElseThrow();
        return new WhatsappLinkResponse(p.url(), p.message(), p.locale(), client.getPhoneType());
    }

    @PostMapping("/api/clients/{clientId}/contacts")
    @ResponseStatus(HttpStatus.CREATED)
    SendResponse send(@PathVariable UUID clientId, @RequestBody SendRequest request) {
        ContactKind kind = request.kind() == null ? ContactKind.AMOSTRA : request.kind();
        Sent sent = contacts.send(clientId, kind, request.showcaseId(), request.templateId());
        ContactAttempt a = sent.attempt();
        return new SendResponse(a.getId(), a.getKind(), sent.url(), a.getMessageRendered(), a.getLocale(),
                ShowcaseRef.of(sent.showcase()), a.getSentAt(), sent.undoUntil(), a.getFollowUpMessage());
    }

    @PostMapping("/api/contacts/{contactId}/undo")
    ContactResponse undo(@PathVariable UUID contactId) {
        return ContactResponse.of(contacts.undo(contactId));
    }

    @GetMapping("/api/clients/{clientId}/contacts")
    List<ContactResponse> history(@PathVariable UUID clientId) {
        return contacts.history(clientId).stream().map(ContactResponse::of).toList();
    }
}
