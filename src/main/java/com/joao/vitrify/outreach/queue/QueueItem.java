package com.joao.vitrify.outreach.queue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Um cliente na fila de um dia. NA_FILA → LIBERADO (a vez dele, um por vez) → ENVIADO;
 * ou PULADO (eu tirei hoje) ou ADIADO (o dia acabou antes — volta amanhã com prioridade).
 */
@Entity
@Table(name = "daily_queue_item")
public class QueueItem {

    public enum Status { NA_FILA, LIBERADO, ENVIADO, PULADO, ADIADO }

    public enum Reason { ADIADO, SCORE, FIXADO, SUBSTITUTO }

    /** Ainda pode sair hoje (ocupa vaga do dia). */
    static final Set<Status> PENDING = EnumSet.of(Status.NA_FILA, Status.LIBERADO);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "queue_id", nullable = false, updatable = false)
    private UUID queueId;

    @Column(name = "client_id", nullable = false, updatable = false)
    private UUID clientId;

    @Column(name = "showcase_id", nullable = false)
    private UUID showcaseId;

    @Column(nullable = false)
    private int position;

    @Column(name = "priority_score", nullable = false)
    private int priorityScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "selection_reason", nullable = false)
    private Reason selectionReason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    /** Quantas vezes este cliente já foi adiado (vem do dia anterior; +1 a cada virada). */
    @Column(name = "postpone_count", nullable = false)
    private int postponeCount;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "skip_reason")
    private String skipReason;

    protected QueueItem() {
        // JPA
    }

    QueueItem(UUID queueId, UUID clientId, UUID showcaseId, int position, int priorityScore, Reason reason,
              int postponeCount) {
        this.queueId = queueId;
        this.clientId = clientId;
        this.showcaseId = showcaseId;
        this.position = position;
        this.priorityScore = priorityScore;
        this.selectionReason = reason;
        this.status = Status.NA_FILA;
        this.postponeCount = postponeCount;
    }

    boolean isPending() {
        return PENDING.contains(status);
    }

    void release(Instant now) {
        status = Status.LIBERADO;
        releasedAt = now;
    }

    void markSent(UUID showcaseId, Instant now) {
        this.showcaseId = showcaseId;
        status = Status.ENVIADO;
        sentAt = now;
    }

    /** "Desfazer": volta a ser a vez dele (ou volta para a fila, se nem tinha sido liberado). */
    void undoSent() {
        status = releasedAt != null ? Status.LIBERADO : Status.NA_FILA;
        sentAt = null;
    }

    void skip(String reason) {
        status = Status.PULADO;
        skipReason = reason;
    }

    /** Fixado por mim: volta para a fila mesmo se eu tinha pulado. */
    void pin(int position) {
        this.selectionReason = Reason.FIXADO;
        this.position = position;
        if (status == Status.PULADO) {
            status = Status.NA_FILA;
            skipReason = null;
        }
    }

    void postpone() {
        status = Status.ADIADO;
        postponeCount++;
    }

    void moveTo(int position) {
        this.position = position;
    }

    public UUID getId() {
        return id;
    }

    public UUID getQueueId() {
        return queueId;
    }

    public UUID getClientId() {
        return clientId;
    }

    public UUID getShowcaseId() {
        return showcaseId;
    }

    public int getPosition() {
        return position;
    }

    public int getPriorityScore() {
        return priorityScore;
    }

    public Reason getSelectionReason() {
        return selectionReason;
    }

    public Status getStatus() {
        return status;
    }

    public int getPostponeCount() {
        return postponeCount;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public String getSkipReason() {
        return skipReason;
    }
}
