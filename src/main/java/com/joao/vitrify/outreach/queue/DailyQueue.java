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
import java.time.LocalDate;
import java.util.UUID;

/**
 * A Fila do dia (HANDOFF §4.9): uma por data, no MEU fuso. GERADA → "Iniciar dia" →
 * EM_ANDAMENTO ⇄ PAUSADA → FECHADA à meia-noite (os não enviados viram ADIADO).
 */
@Entity
@Table(name = "daily_queue")
public class DailyQueue {

    public enum Status { GERADA, EM_ANDAMENTO, PAUSADA, FECHADA }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "queue_date", nullable = false, updatable = false)
    private LocalDate queueDate;

    /** O limite do dia na geração (já com o freio); a trava recalcula na hora do envio. */
    @Column(name = "cap_applied", nullable = false)
    private int capApplied;

    @Column(name = "brake_active", nullable = false)
    private boolean brakeActive;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    protected DailyQueue() {
        // JPA
    }

    void recordGeneration(int capApplied, boolean brakeActive, Instant now) {
        this.capApplied = capApplied;
        this.brakeActive = brakeActive;
        this.generatedAt = now;
    }

    void start(Instant now) {
        if (status == Status.GERADA) {
            status = Status.EM_ANDAMENTO;
            startedAt = now;
        }
    }

    void pause() {
        if (status == Status.EM_ANDAMENTO) {
            status = Status.PAUSADA;
        }
    }

    void resume() {
        if (status == Status.PAUSADA) {
            status = Status.EM_ANDAMENTO;
        }
    }

    void close(Instant now) {
        status = Status.FECHADA;
        closedAt = now;
    }

    boolean isOpen() {
        return status != Status.FECHADA;
    }

    public UUID getId() {
        return id;
    }

    public LocalDate getQueueDate() {
        return queueDate;
    }

    public int getCapApplied() {
        return capApplied;
    }

    public boolean isBrakeActive() {
        return brakeActive;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }
}
