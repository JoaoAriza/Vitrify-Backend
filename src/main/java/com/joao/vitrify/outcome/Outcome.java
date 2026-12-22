package com.joao.vitrify.outcome;

import com.joao.vitrify.showcase.TemplateCode;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Um resultado registrado (HANDOFF §4.6). Cada registro é uma linha: o histórico fica, e o
 * freio de qualidade da Fila do dia (§4.9) conta as recusas daqui.
 */
@Entity
@Table(name = "outcome")
public class Outcome {

    /**
     * SEM_WHATSAPP: o número não tem WhatsApp e a mensagem não saiu. Não é resposta nem recusa:
     * fica fora das taxas dos relatórios e do freio de qualidade.
     */
    public enum Result { AMOSTRA_ACEITA, FECHADO, RECUSOU, SEM_RESPOSTA, SEM_WHATSAPP }

    public enum RefusalReason {
        JA_TEM_SITE, PRECO, SEM_INTERESSE, RECEBE_MUITAS_OFERTAS, FAZ_COM_IA, SEM_TEMPO_AGORA, NAO_E_O_DONO,
        BLOQUEOU_OU_DENUNCIOU, OUTRO
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false, updatable = false)
    private UUID clientId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Result result;

    @Enumerated(EnumType.STRING)
    @Column(name = "refusal_reason", updatable = false)
    private RefusalReason refusalReason;

    @Column(name = "refusal_note", updatable = false)
    private String refusalNote;

    @Column(name = "deal_value", updatable = false)
    private BigDecimal dealValue;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 3, updatable = false)
    private String currency;

    /* Só em FECHADO: o nível vendido (1 a 5) e a mensalidade, na mesma moeda da criação. */
    @Column(updatable = false)
    private Integer tier;

    @Column(name = "monthly_value", updatable = false)
    private BigDecimal monthlyValue;

    @Column(name = "chosen_template", updatable = false)
    private TemplateCode chosenTemplate;

    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    @Column(updatable = false)
    private String notes;

    @Embedded
    private Registration registration;

    @Column(name = "added_do_not_contact", nullable = false, updatable = false)
    private boolean addedDoNotContact;

    protected Outcome() {
        // JPA
    }

    Outcome(UUID clientId, Result result, RefusalReason refusalReason, String refusalNote, BigDecimal dealValue,
            String currency, TemplateCode chosenTemplate, Instant decidedAt, String notes) {
        this.clientId = clientId;
        this.result = result;
        this.refusalReason = refusalReason;
        this.refusalNote = refusalNote;
        this.dealValue = dealValue;
        this.currency = currency;
        this.chosenTemplate = chosenTemplate;
        this.decidedAt = decidedAt;
        this.notes = notes;
    }

    /** O nível e a mensalidade do fechamento; só antes de gravar. */
    Outcome withPlan(Integer tier, BigDecimal monthlyValue) {
        this.tier = tier;
        this.monthlyValue = monthlyValue;
        return this;
    }

    /** O clique que registrou, para desfazer; só antes de gravar. O automático não passa por aqui. */
    Outcome registered(Registration registration, boolean addedDoNotContact) {
        this.registration = registration;
        this.addedDoNotContact = addedDoNotContact;
        return this;
    }

    public UUID getId() {
        return id;
    }

    public UUID getClientId() {
        return clientId;
    }

    public Result getResult() {
        return result;
    }

    public RefusalReason getRefusalReason() {
        return refusalReason;
    }

    public String getRefusalNote() {
        return refusalNote;
    }

    public BigDecimal getDealValue() {
        return dealValue;
    }

    public String getCurrency() {
        return currency;
    }

    public Integer getTier() {
        return tier;
    }

    public BigDecimal getMonthlyValue() {
        return monthlyValue;
    }

    public TemplateCode getChosenTemplate() {
        return chosenTemplate;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public String getNotes() {
        return notes;
    }

    public Registration getRegistration() {
        return registration;
    }

    public boolean isAddedDoNotContact() {
        return addedDoNotContact;
    }
}
