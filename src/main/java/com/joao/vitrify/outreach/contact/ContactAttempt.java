package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.settings.FirstContactMode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Todo envio gera um registro (HANDOFF §5): qual vitrine (versão), qual template, em que
 * idioma e o texto exato que saiu. kind = AMOSTRA é o que conta no limite diário.
 */
@Entity
@Table(name = "contact_attempt")
public class ContactAttempt {

    /** "Desfazer" por 10 s depois de abrir o WhatsApp (HANDOFF §4.5 e §4.9). */
    public static final Duration UNDO_WINDOW = Duration.ofSeconds(10);
    /** Folga do lado do servidor para a latência do clique. */
    static final Duration UNDO_GRACE = Duration.ofSeconds(3);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false, updatable = false)
    private UUID clientId;

    @Column(name = "showcase_id", updatable = false)
    private UUID showcaseId;

    @Column(name = "queue_item_id", updatable = false)
    private UUID queueItemId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ContactKind kind;

    @Column(nullable = false, updatable = false)
    private String channel;

    @Column(name = "phone_e164", nullable = false, updatable = false)
    private String phoneE164;

    @Column(nullable = false, updatable = false)
    private String locale;

    @Column(name = "template_id", updatable = false)
    private UUID templateId;

    @Column(name = "message_rendered", nullable = false, updatable = false)
    private String messageRendered;

    /** Frase de benefícios preparada para depois da mídia (imagem ou vídeo); nula sem template. */
    @Column(name = "follow_up_message", updatable = false)
    private String followUpMessage;

    /** De que jeito saiu o primeiro contato (imagem, só texto ou vídeo); nulo nos outros envios. */
    @Enumerated(EnumType.STRING)
    @Column(name = "first_contact_mode", updatable = false)
    private FirstContactMode firstContactMode;

    /* O que foi proposto; só em PROPOSTA. */
    @Column(name = "proposal_tier", updatable = false)
    private Integer proposalTier;

    @Column(name = "proposal_setup", updatable = false)
    private BigDecimal proposalSetup;

    @Column(name = "proposal_monthly", updatable = false)
    private BigDecimal proposalMonthly;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "proposal_currency", length = 3, updatable = false)
    private String proposalCurrency;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    @Column(nullable = false)
    private boolean undone;

    protected ContactAttempt() {
        // JPA
    }

    ContactAttempt(UUID clientId, UUID showcaseId, ContactKind kind, String phoneE164, String locale,
                   UUID templateId, String messageRendered, Instant sentAt) {
        this(clientId, showcaseId, null, kind, phoneE164, locale, templateId, messageRendered, sentAt);
    }

    ContactAttempt(UUID clientId, UUID showcaseId, UUID queueItemId, ContactKind kind, String phoneE164,
                   String locale, UUID templateId, String messageRendered, Instant sentAt) {
        this.clientId = clientId;
        this.queueItemId = queueItemId;
        this.showcaseId = showcaseId;
        this.kind = kind;
        this.channel = "WHATSAPP";
        this.phoneE164 = phoneE164;
        this.locale = locale;
        this.templateId = templateId;
        this.messageRendered = messageRendered;
        this.sentAt = sentAt;
    }

    /** A frase que vai depois da mídia; só antes de gravar (a coluna não muda depois). */
    ContactAttempt withFollowUp(String followUp) {
        this.followUpMessage = followUp;
        return this;
    }

    /** De que jeito saiu o primeiro contato; só antes de gravar. */
    ContactAttempt withFirstContactMode(FirstContactMode mode) {
        this.firstContactMode = mode;
        return this;
    }

    /** O que foi proposto; só antes de gravar. */
    ContactAttempt withProposal(ProposalTerms terms) {
        this.proposalTier = terms.tier();
        this.proposalSetup = terms.setup();
        this.proposalMonthly = terms.monthly();
        this.proposalCurrency = terms.currency();
        return this;
    }

    /** Nulo em qualquer envio que não seja PROPOSTA. */
    public ProposalTerms getProposal() {
        return proposalTier == null ? null
                : new ProposalTerms(proposalTier, proposalSetup, proposalMonthly, proposalCurrency);
    }

    public Instant undoDeadline() {
        return sentAt.plus(UNDO_WINDOW);
    }

    boolean canUndo(Instant now) {
        return !undone && !now.isAfter(undoDeadline().plus(UNDO_GRACE));
    }

    void undo() {
        this.undone = true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getClientId() {
        return clientId;
    }

    public UUID getShowcaseId() {
        return showcaseId;
    }

    public UUID getQueueItemId() {
        return queueItemId;
    }

    public ContactKind getKind() {
        return kind;
    }

    public String getPhoneE164() {
        return phoneE164;
    }

    public String getLocale() {
        return locale;
    }

    public UUID getTemplateId() {
        return templateId;
    }

    public String getMessageRendered() {
        return messageRendered;
    }

    public String getFollowUpMessage() {
        return followUpMessage;
    }

    public FirstContactMode getFirstContactMode() {
        return firstContactMode;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public boolean isUndone() {
        return undone;
    }
}
