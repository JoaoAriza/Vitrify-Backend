package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.ClientStatus;
import com.joao.vitrify.outreach.dnc.DoNotContactService;
import com.joao.vitrify.outreach.template.MessageComposer;
import com.joao.vitrify.outreach.template.MessageTemplate;
import com.joao.vitrify.outreach.template.MessageTemplateService;
import com.joao.vitrify.outreach.template.TemplatePurpose;
import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.settings.FirstContactMode;
import com.joao.vitrify.settings.SettingsService;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.showcase.Showcase;
import com.joao.vitrify.showcase.ShowcaseService;
import com.joao.vitrify.showcase.VideoStatus;
import com.joao.vitrify.showcase.publish.PublishTarget;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contato pelo WhatsApp (HANDOFF §4.5): monta a mensagem no idioma do cliente, gera o link
 * da conversa no WhatsApp Web (WhatsAppLinks) e registra o envio. O primeiro contato
 * (AMOSTRA) só sai pela Fila do dia (§4.9), que chama {@link #recordFirstContact} com o lock da fila; depois dele, as mensagens de
 * conversa (TEXTO) saem daqui e não contam no limite.
 */
@Service
public class ContactService {

    /**
     * Prévia: o que sairia e, se não pode sair, todos os motivos.
     *
     * @param followUp a frase de benefícios para depois da mídia (imagem ou vídeo), no idioma do
     *                 cliente; nula se não há template padrão dela — nunca bloqueia o envio
     * @param firstContactMode de que jeito sai o primeiro contato (Configurações); nulo nos outros envios
     */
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
            Instant nextAllowedAt,
            Instant windowOpensAt,
            Instant windowClosesAt,
            String brakeReason,
            String followUp,
            FirstContactMode firstContactMode) {

        public boolean canSend() {
            return blockers.isEmpty();
        }
    }

    /** Resultado de um envio: abrir url, colar o PNG e oferecer "desfazer" até undoUntil. */
    public record Sent(ContactAttempt attempt, String url, Showcase showcase, Instant undoUntil) {
    }

    static final String FIRST_CONTACT_VIA_QUEUE = "O primeiro contato sai pela Fila do dia: use \"Enviar agora\", "
            + "que põe o cliente na fila de hoje e passa pela trava de limite.";

    /** Vale para os dois jeitos: a imagem vai junto, ou a mensagem diz que o exemplo está pronto. */
    public static final String SHOWCASE_FIRST = "Gere as vitrines antes do primeiro contato: "
            + "a mensagem fala de um exemplo que já está pronto.";

    static final String PROPOSAL_HAS_ITS_OWN = "A proposta precisa do nível e dos valores: use o painel Proposta.";

    private final ContactAttemptRepository attempts;
    private final ClientRepository clients;
    private final FirstContactGuard guard;
    private final DoNotContactService doNotContact;
    private final MessageTemplateService templates;
    private final MessageComposer composer;
    private final SettingsService settings;
    private final ShowcaseService showcases;
    private final PublishTarget publishTarget;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ContactService(ContactAttemptRepository attempts, ClientRepository clients, FirstContactGuard guard,
                   DoNotContactService doNotContact, MessageTemplateService templates, MessageComposer composer,
                   SettingsService settings, ShowcaseService showcases, PublishTarget publishTarget,
                   ApplicationEventPublisher events, Clock clock) {
        this.attempts = attempts;
        this.clients = clients;
        this.guard = guard;
        this.doNotContact = doNotContact;
        this.templates = templates;
        this.composer = composer;
        this.settings = settings;
        this.showcases = showcases;
        this.publishTarget = publishTarget;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID clientId, ContactKind kind, UUID showcaseId, UUID templateId) {
        Client client = findClient(clientId);
        AppSettings current = settings.get();
        return switch (kind) {
            case AMOSTRA -> firstContactPreview(client, current, showcaseId, templateId);
            case TEXTO -> conversationPreview(client, current, templateId);
            case VIDEO -> videoPreview(client, current);
            case PROPOSTA -> throw new ApiException(HttpStatus.BAD_REQUEST, PROPOSAL_HAS_ITS_OWN);
        };
    }

    /**
     * Registra uma mensagem de conversa (TEXTO) e devolve o link. O primeiro contato não sai
     * por aqui: 409 apontando para a Fila do dia.
     */
    @Transactional
    public Sent send(UUID clientId, ContactKind kind, UUID showcaseId, UUID templateId) {
        return switch (kind) {
            case AMOSTRA -> throw new ApiException(HttpStatus.CONFLICT, FIRST_CONTACT_VIA_QUEUE);
            case TEXTO -> sendConversation(clientId, templateId);
            case VIDEO -> sendVideo(clientId);
            case PROPOSTA -> throw new ApiException(HttpStatus.BAD_REQUEST, PROPOSAL_HAS_ITS_OWN);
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
            events.publishEvent(new FirstContactUndone(attempt.getId(), attempt.getClientId(), attempt.getQueueItemId()));
        }
        if (attempt.getKind() == ContactKind.VIDEO
                && !attempts.existsByClientIdAndKindAndUndoneFalse(attempt.getClientId(), ContactKind.VIDEO)) {
            clients.findById(attempt.getClientId()).ifPresent(Client::revertVideoSent);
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

    // ── Primeiro contato (a Fila do dia chama) ───────────────────────────────

    /** A mensagem do primeiro contato e tudo o que impede de mandá-la agora. */
    public Preview firstContactPreview(Client client, AppSettings current) {
        return firstContactPreview(client, current, null, null);
    }

    /**
     * Grava o primeiro contato já checado por {@link #firstContactPreview}. Só a Fila do dia
     * chama, com o lock dela: é o lock que garante que a checagem ainda vale.
     */
    public ContactAttempt recordFirstContact(Client client, Preview preview, UUID queueItemId) {
        if (!preview.canSend() || preview.kind() != ContactKind.AMOSTRA) {
            throw new IllegalStateException("primeiro contato sem passar pela trava");
        }
        ContactAttempt attempt = attempts.saveAndFlush(new ContactAttempt(client.getId(), preview.showcase().getId(),
                queueItemId, ContactKind.AMOSTRA, client.getPhoneE164(), client.getLocale(), preview.templateId(),
                preview.message(), clock.instant()).withFollowUp(preview.followUp())
                .withFirstContactMode(preview.firstContactMode()));
        client.markFirstContactSent();
        events.publishEvent(new FirstContactRecorded(attempt.getId(), client.getId()));
        return attempt;
    }

    /**
     * A mensagem, a frase de benefícios e a amostra do primeiro contato, sem a trava (para listar a fila).
     *
     * @param problems  o que impede até de pôr na fila: sem vitrine, sem template, sem "Meu nome"
     * @param videoWait no jeito com vídeo, o que falta nele (sendo gerado, falhou). Só segura o envio:
     *                  a Fila pede o vídeo quando o cliente entra nela, então fixar continua valendo
     */
    public record Draft(String message, MessageTemplate template, Showcase showcase, List<String> problems,
                        List<String> videoWait, String followUp, FirstContactMode mode) {
    }

    /**
     * O jeito escolhido em Configurações, menos para quem tem o site fora do ar ou a ficha sem horário: a mensagem
     * desses pergunta se quer ver o exemplo, então vai sem ele.
     */
    private static FirstContactMode firstContactMode(Client client, AppSettings current) {
        return client.hasDeadSite() || client.needsHoursNotice() ? FirstContactMode.TEXTO
                : current.getFirstContactMode();
    }

    /** O template do jeito escolhido em Configurações: com imagem, só texto ou com vídeo. */
    public static TemplatePurpose firstContactPurpose(AppSettings current) {
        return switch (current.getFirstContactMode()) {
            case IMAGEM -> TemplatePurpose.AMOSTRA;
            case TEXTO -> TemplatePurpose.CONVITE;
            case VIDEO -> TemplatePurpose.AMOSTRA_VIDEO;
        };
    }

    /** O deste cliente: o do que há para avisar na ficha dele ou, sem nada, o do jeito escolhido. */
    private static TemplatePurpose firstContactPurpose(Client client, AppSettings current) {
        return client.hasDeadSite() ? TemplatePurpose.SITE_FORA_DO_AR
                : client.needsHoursNotice() ? TemplatePurpose.SEM_HORARIO : firstContactPurpose(current);
    }

    /** Só monta a mensagem: problemas de conteúdo (sem vitrine, sem template, sem "Meu nome"). */
    public Draft firstContactDraft(Client client, AppSettings current) {
        return draft(client, current, null, null);
    }

    private Draft draft(Client client, AppSettings current, UUID showcaseId, UUID templateId) {
        List<String> problems = new ArrayList<>();
        Showcase showcase = chooseShowcase(client, showcaseId).orElse(null);
        if (showcase == null) {
            problems.add(SHOWCASE_FIRST);
        }
        FirstContactMode mode = firstContactMode(client, current);
        TemplatePurpose purpose = firstContactPurpose(client, current);
        Optional<MessageTemplate> template = chooseTemplate(client.getLocale(), purpose, templateId);
        String message = null;
        if (template.isEmpty()) {
            String which = switch (purpose) {
                case SITE_FORA_DO_AR -> "de site fora do ar ";
                case SEM_HORARIO -> "de ficha sem horário ";
                case CONVITE -> "só texto ";
                case AMOSTRA_VIDEO -> "com vídeo ";
                default -> "";
            };
            problems.add("Não há template de primeiro contato " + which + "padrão em "
                    + client.getLocale() + ". Crie um em Configurações.");
        } else {
            try {
                message = composer.compose(template.get().getBody(), client, current, link(showcase));
            } catch (ApiException e) {
                problems.add(e.getMessage());
            }
        }
        List<String> videoWait = mode == FirstContactMode.VIDEO && showcase != null
                ? videoNotReady(showcase, FIRST_CONTACT_VIDEO_MISSING).stream().toList()
                : List.of();
        // Só texto é uma mensagem só: a frase de benefícios fica para depois do vídeo do aceite.
        String followUp = mode == FirstContactMode.TEXTO ? null
                : followUp(client, current, TemplatePurpose.BENEFICIOS_AMOSTRA, showcase);
        return new Draft(message, template.orElse(null), showcase, List.copyOf(problems), videoWait, followUp, mode);
    }

    private Preview firstContactPreview(Client client, AppSettings current, UUID showcaseId, UUID templateId) {
        FirstContactGuard.Result checks = guard.check(client, current, clock.instant());
        Draft draft = draft(client, current, showcaseId, templateId);
        List<String> blockers = new ArrayList<>(checks.blockers());
        blockers.addAll(draft.problems());
        blockers.addAll(draft.videoWait());
        MessageTemplate template = draft.template();
        return new Preview(ContactKind.AMOSTRA, client.getLocale(), draft.message(), null, List.copyOf(blockers),
                template == null ? null : template.getId(), template == null ? null : template.getName(),
                draft.showcase(), checks.sentToday(), checks.dailyCap(), checks.nextAllowedAt(),
                checks.windowOpensAt(), checks.windowClosesAt(), checks.brake().reason(), draft.followUp(),
                draft.mode());
    }

    // ── Conversa (depois do primeiro contato) ────────────────────────────────

    /**
     * O que impede qualquer mensagem de conversa: lista "não contatar", telefone sem WhatsApp e
     * primeiro contato por fazer.
     */
    public List<String> conversationBlockers(Client client) {
        List<String> blockers = new ArrayList<>();
        if (doNotContact.isBlocked(client.getPhoneE164(), client.getPlaceId())) {
            blockers.add("Este cliente está na lista \"não contatar\".");
        }
        if (!client.isWhatsappEnabled()) {
            blockers.add("O telefone está marcado sem WhatsApp. Se achar outro número com WhatsApp, corrija no "
                    + "cadastro.");
        }
        if (!attempts.existsByClientIdAndKindAndUndoneFalse(client.getId(), ContactKind.AMOSTRA)) {
            blockers.add(FIRST_CONTACT_VIA_QUEUE);
        }
        return blockers;
    }

    private Preview conversationPreview(Client client, AppSettings current, UUID templateId) {
        List<String> blockers = new ArrayList<>(conversationBlockers(client));
        // Na conversa o template é opcional: sem ele, o link só abre o chat.
        MessageTemplate template = templateId == null ? null : templates.get(templateId);
        String message = "";
        if (template != null && template.getPurpose() == TemplatePurpose.PROPOSTA) {
            blockers.add(PROPOSAL_HAS_ITS_OWN);
        } else if (template != null) {
            try {
                message = composer.compose(template.getBody(), client, current, "");
            } catch (ApiException e) {
                blockers.add(e.getMessage());
            }
        }
        String url = blockers.isEmpty() ? WhatsAppLinks.chat(client.getPhoneE164(), message) : null;
        return new Preview(ContactKind.TEXTO, client.getLocale(), message, url, List.copyOf(blockers),
                template == null ? null : template.getId(), template == null ? null : template.getName(), null,
                0, current.effectiveDailyCap(), null, null, null, null, null, null);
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

    // ── Proposta (montada pelo ProposalService; fora do limite diário) ───────

    /** Grava a proposta já conferida e devolve o link da conversa com o texto pronto. */
    public Sent recordProposal(Client client, UUID templateId, String message, ProposalTerms terms) {
        ContactAttempt attempt = attempts.saveAndFlush(new ContactAttempt(client.getId(), null, ContactKind.PROPOSTA,
                client.getPhoneE164(), client.getLocale(), templateId, message, clock.instant()).withProposal(terms));
        return new Sent(attempt, WhatsAppLinks.chat(client.getPhoneE164(), message), null, attempt.undoDeadline());
    }

    /** A última proposta que valeu (desfeita não conta). */
    @Transactional(readOnly = true)
    public Optional<ContactAttempt> lastProposal(UUID clientId) {
        return attempts.findFirstByClientIdAndKindAndUndoneFalseOrderBySentAtDesc(clientId, ContactKind.PROPOSTA);
    }

    // ── Vídeo depois do aceite (regra 10; fora do limite diário) ─────────────
    // No primeiro contato com vídeo (Configurações), ele já foi junto: quem aceita não volta a recebê-lo
    // pelo painel "Vídeos a enviar".

    static final String VIDEO_AFTER_ACCEPT = "O vídeo só vai para o cliente depois que ele aceitar a amostra "
            + "(registre o resultado \"amostra aceita\" no Histórico).";

    static final String VIDEO_MISSING = "Este cliente ainda não tem vídeo: na aba Vitrines, escolha o modelo e "
            + "clique em \"Gerar vídeo\".";

    static final String FIRST_CONTACT_VIDEO_MISSING = "O vídeo ainda não foi pedido: a Fila do dia pede sozinha "
            + "quando o cliente entra nela (ou gere na aba Vitrines).";

    /** O que falta para o vídeo da vitrine poder ir: nenhum, falhou ou ainda sendo gerado. */
    private static Optional<String> videoNotReady(Showcase showcase, String whenMissing) {
        if (showcase == null || !showcase.hasVideo()) {
            return Optional.of(whenMissing);
        }
        if (showcase.getVideoStatus() == VideoStatus.ERRO) {
            return Optional.of("O vídeo falhou" + (showcase.getVideoError() == null ? "" : ": " + showcase.getVideoError())
                    + ". Tente de novo na aba Vitrines.");
        }
        if (showcase.getVideoStatus() != VideoStatus.PRONTO) {
            return Optional.of("O vídeo ainda está sendo gerado ("
                    + showcase.getVideoStatus().name().toLowerCase(java.util.Locale.ROOT) + "). Volte em alguns minutos.");
        }
        return Optional.empty();
    }

    private Preview videoPreview(Client client, AppSettings current) {
        List<String> blockers = new ArrayList<>();
        if (doNotContact.isBlocked(client.getPhoneE164(), client.getPlaceId())) {
            blockers.add("Este cliente está na lista \"não contatar\".");
        }
        if (client.getStatus() != ClientStatus.AMOSTRA_ACEITA && client.getStatus() != ClientStatus.VIDEO_ENVIADO) {
            blockers.add(VIDEO_AFTER_ACCEPT);
        }
        Showcase video = showcases.defaultForContact(client.getId()).filter(Showcase::hasVideo).orElse(null);
        videoNotReady(video, VIDEO_MISSING).ifPresent(blockers::add);
        Optional<MessageTemplate> template = templates.defaultFor(client.getLocale(), TemplatePurpose.VIDEO);
        String message = null;
        if (template.isEmpty()) {
            blockers.add("Não há template padrão de envio do vídeo em " + client.getLocale() + ". Crie um em Configurações.");
        } else {
            try {
                message = composer.compose(template.get().getBody(), client, current, link(video));
            } catch (ApiException e) {
                blockers.add(e.getMessage());
            }
        }
        return new Preview(ContactKind.VIDEO, client.getLocale(), message, null, List.copyOf(blockers),
                template.map(MessageTemplate::getId).orElse(null), template.map(MessageTemplate::getName).orElse(null),
                video, 0, current.effectiveDailyCap(), null, null, null, null,
                followUp(client, current, TemplatePurpose.BENEFICIOS_VIDEO, video), null);
    }

    /** Registra o envio do vídeo (não conta no limite diário) e anda o funil para VIDEO_ENVIADO. */
    private Sent sendVideo(UUID clientId) {
        Client client = findClient(clientId);
        Preview preview = videoPreview(client, settings.get());
        if (!preview.canSend()) {
            throw new ApiException(HttpStatus.CONFLICT, String.join(" ", preview.blockers()));
        }
        ContactAttempt attempt = attempts.saveAndFlush(new ContactAttempt(client.getId(), preview.showcase().getId(),
                ContactKind.VIDEO, client.getPhoneE164(), client.getLocale(), preview.templateId(), preview.message(),
                clock.instant()).withFollowUp(preview.followUp()));
        client.markVideoSent();
        return new Sent(attempt, WhatsAppLinks.chat(client.getPhoneE164(), preview.message()), preview.showcase(),
                attempt.undoDeadline());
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

    /**
     * A frase de benefícios do idioma do cliente (template padrão da finalidade), ou nula. Nunca
     * bloqueia: sem template, ou se ele usa {{meuNome}} sem o campo preenchido (a mensagem
     * principal já acusa isso), simplesmente não há frase para copiar.
     */
    private String followUp(Client client, AppSettings current, TemplatePurpose purpose, Showcase showcase) {
        return templates.defaultFor(client.getLocale(), purpose)
                .map(template -> {
                    try {
                        return composer.compose(template.getBody(), client, current, link(showcase));
                    } catch (ApiException e) {
                        return null;
                    }
                })
                .orElse(null);
    }

    /** {{link}}: vazio enquanto a vitrine só existe neste PC (o PNG vai no lugar). */
    private String link(Showcase showcase) {
        return showcase != null && publishTarget.isPublic() ? publishTarget.urlOf(showcase) : "";
    }

    private Client findClient(UUID id) {
        return clients.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
    }

}
