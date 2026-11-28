package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.outreach.template.MessageComposer;
import com.joao.vitrify.outreach.template.MessageTemplate;
import com.joao.vitrify.outreach.template.MessageTemplateService;
import com.joao.vitrify.outreach.template.TemplatePurpose;
import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.settings.SettingsService;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.showcase.Showcase;
import com.joao.vitrify.showcase.ShowcaseService;
import com.joao.vitrify.showcase.publish.PublishTarget;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contato pelo WhatsApp (HANDOFF §4.5): monta a mensagem no idioma do cliente, gera o link
 * wa.me e registra o envio. O primeiro contato (AMOSTRA) passa pela trava; depois dele, as
 * mensagens de conversa (TEXTO) não contam no limite.
 */
@Service
public class ContactService {

    /** Prévia: o que sairia e, se não pode sair, todos os motivos. */
    public record Preview(
            ContactKind kind,
            String locale,
            String message,
            /* só para TEXTO liberado: o link do primeiro contato nunca sai sem passar pela trava */
            String url,
            List<String> blockers,
            UUID templateId,
            String templateName,
            Showcase showcase,
            long sentToday,
            int dailyCap,
            Instant nextAllowedAt) {

        public boolean canSend() {
            return blockers.isEmpty();
        }
    }

    /** Resultado de um envio: abrir url, colar o PNG e oferecer "desfazer" até undoUntil. */
    public record Sent(ContactAttempt attempt, String url, Showcase showcase, Instant undoUntil) {
    }

    private final ContactAttemptRepository attempts;
    private final ClientRepository clients;
    private final FirstContactGuard guard;
    private final DoNotContactService doNotContact;
    private final MessageTemplateService templates;
    private final MessageComposer composer;
    private final SettingsService settings;
    private final ShowcaseService showcases;
    private final PublishTarget publishTarget;
    private final Clock clock;

    ContactService(ContactAttemptRepository attempts, ClientRepository clients, FirstContactGuard guard,
                   DoNotContactService doNotContact, MessageTemplateService templates, MessageComposer composer,
                   SettingsService settings, ShowcaseService showcases, PublishTarget publishTarget) {
        this.attempts = attempts;
        this.clients = clients;
        this.guard = guard;
        this.doNotContact = doNotContact;
        this.templates = templates;
        this.composer = composer;
        this.settings = settings;
        this.showcases = showcases;
        this.publishTarget = publishTarget;
        this.clock = Clock.systemUTC();
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID clientId, ContactKind kind, UUID showcaseId, UUID templateId) {
        Client client = findClient(clientId);
        AppSettings current = settings.get();
        return switch (kind) {
            case AMOSTRA -> firstContactPreview(client, current, showcaseId, templateId);
            case TEXTO -> conversationPreview(client, current, templateId);
            case VIDEO -> throw videoNotYet();
        };
    }

    /**
     * Registra o envio e devolve o link. AMOSTRA: trava completa dentro do lock das
     * configurações (409 com o motivo se não pode). TEXTO: só depois do primeiro contato.
     */
    @Transactional
    public Sent send(UUID clientId, ContactKind kind, UUID showcaseId, UUID templateId) {
        return switch (kind) {
            case AMOSTRA -> sendFirstContact(clientId, showcaseId, templateId);
            case TEXTO -> sendConversation(clientId, templateId);
            case VIDEO -> throw videoNotYet();
        };
    }

    @Transactional
    public ContactAttempt undo(UUID contactId) {
        ContactAttempt attempt = attempts.findById(contactId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Envio não encontrado."));
        if (!attempt.canUndo(clock.instant())) {
            throw new ApiException(HttpStatus.CONFLICT, attempt.isUndone()
                    ? "Este envio já foi desfeito."
                    : "Passou o prazo de " + ContactAttempt.UNDO_WINDOW.toSeconds() + " s para desfazer: o envio conta.");
        }
        attempt.undo();
        attempts.flush();
        if (attempt.getKind() == ContactKind.AMOSTRA
                && !attempts.existsByClientIdAndKindAndUndoneFalse(attempt.getClientId(), ContactKind.AMOSTRA)) {
            clients.findById(attempt.getClientId()).ifPresent(Client::revertFirstContact);
        }
        return attempt;
    }

    @Transactional(readOnly = true)
    public List<ContactAttempt> history(UUID clientId) {
        findClient(clientId);
        return attempts.findByClientIdOrderBySentAtDesc(clientId);
    }

    public static Instant undoUntil(ContactAttempt attempt) {
        return attempt.undoDeadline();
    }

    // ── Primeiro contato ─────────────────────────────────────────────────────

    private Preview firstContactPreview(Client client, AppSettings current, UUID showcaseId, UUID templateId) {
        FirstContactGuard.Result checks = guard.check(client, current, clock.instant());
        List<String> blockers = new ArrayList<>(checks.blockers());

        Showcase showcase = chooseShowcase(client, showcaseId).orElse(null);
        if (showcase == null) {
            blockers.add("Gere as vitrines antes do primeiro contato: o PNG da amostra vai junto.");
        }
        Optional<MessageTemplate> template = chooseTemplate(client.getLocale(), TemplatePurpose.AMOSTRA, templateId);
        String message = null;
        if (template.isEmpty()) {
            blockers.add("Não há template de primeiro contato padrão em " + client.getLocale()
                    + ". Crie um em Configurações.");
        } else {
            try {
                message = composer.compose(template.get().getBody(), client, current, link(showcase));
            } catch (ApiException e) {
                blockers.add(e.getMessage());
            }
        }
        return new Preview(ContactKind.AMOSTRA, client.getLocale(), message, null, List.copyOf(blockers),
                template.map(MessageTemplate::getId).orElse(null), template.map(MessageTemplate::getName).orElse(null),
                showcase, checks.sentToday(), checks.dailyCap(), checks.nextAllowedAt());
    }

    private Sent sendFirstContact(UUID clientId, UUID showcaseId, UUID templateId) {
        // Lock antes de tudo: quem chegar depois espera e já vê este envio na contagem.
        AppSettings current = settings.lockForFirstContact();
        Client client = findClient(clientId);
        Preview preview = firstContactPreview(client, current, showcaseId, templateId);
        if (!preview.canSend()) {
            throw new ApiException(HttpStatus.CONFLICT, String.join(" ", preview.blockers()));
        }
        ContactAttempt attempt = attempts.saveAndFlush(new ContactAttempt(client.getId(), preview.showcase().getId(),
                ContactKind.AMOSTRA, client.getPhoneE164(), client.getLocale(), preview.templateId(),
                preview.message(), clock.instant()));
        client.markFirstContactSent();
        return new Sent(attempt, WhatsAppLinks.chat(client.getPhoneE164(), preview.message()), preview.showcase(),
                attempt.undoDeadline());
    }

    // ── Conversa (depois do primeiro contato) ────────────────────────────────

    private Preview conversationPreview(Client client, AppSettings current, UUID templateId) {
        List<String> blockers = new ArrayList<>();
        if (doNotContact.isBlocked(client.getPhoneE164(), client.getPlaceId())) {
            blockers.add("Este cliente está na lista \"não contatar\".");
        }
        if (!attempts.existsByClientIdAndKindAndUndoneFalse(client.getId(), ContactKind.AMOSTRA)) {
            blockers.add("O primeiro contato sai por \"Enviar agora\", que passa pela trava de limite.");
        }
        // Na conversa o template é opcional: sem ele, o link só abre o chat.
        MessageTemplate template = templateId == null ? null : templates.get(templateId);
        String message = "";
        if (template != null) {
            try {
                message = composer.compose(template.getBody(), client, current, "");
            } catch (ApiException e) {
                blockers.add(e.getMessage());
            }
        }
        String url = blockers.isEmpty() ? WhatsAppLinks.chat(client.getPhoneE164(), message) : null;
        return new Preview(ContactKind.TEXTO, client.getLocale(), message, url, List.copyOf(blockers),
                template == null ? null : template.getId(), template == null ? null : template.getName(), null,
                0, current.effectiveDailyCap(), null);
    }

    private Sent sendConversation(UUID clientId, UUID templateId) {
        Client client = findClient(clientId);
        Preview preview = conversationPreview(client, settings.get(), templateId);
        if (!preview.canSend()) {
            throw new ApiException(HttpStatus.CONFLICT, String.join(" ", preview.blockers()));
        }
        ContactAttempt attempt = attempts.saveAndFlush(new ContactAttempt(client.getId(), null, ContactKind.TEXTO,
                client.getPhoneE164(), client.getLocale(), preview.templateId(), preview.message(), clock.instant()));
        return new Sent(attempt, preview.url(), null, attempt.undoDeadline());
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private Optional<Showcase> chooseShowcase(Client client, UUID showcaseId) {
        if (showcaseId == null) {
            return showcases.defaultForContact(client.getId());
        }
        Showcase chosen = showcases.get(showcaseId);
        if (!chosen.getClientId().equals(client.getId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Esta vitrine é de outro cliente.");
        }
        return Optional.of(chosen);
    }

    private Optional<MessageTemplate> chooseTemplate(String locale, TemplatePurpose purpose, UUID templateId) {
        if (templateId == null) {
            return templates.defaultFor(locale, purpose);
        }
        return Optional.of(templates.get(templateId));
    }

    /** {{link}}: vazio enquanto a vitrine só existe neste PC (o PNG vai no lugar). */
    private String link(Showcase showcase) {
        return showcase != null && publishTarget.isPublic() ? publishTarget.urlOf(showcase) : "";
    }

    private Client findClient(UUID id) {
        return clients.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
    }

    private static ApiException videoNotYet() {
        return new ApiException(HttpStatus.CONFLICT,
                "O vídeo só vai para o cliente depois que ele aceitar a amostra (painel \"Vídeos a enviar\").");
    }
}
