package com.joao.vitrify.outcome;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** "Respondeu" e notas livres na timeline do cliente (V5). */
@Entity
@Table(name = "client_event")
public class ClientEvent {

    public enum Kind { RESPONDEU, NOTA }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false, updatable = false)
    private UUID clientId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Kind kind;

    @Column(updatable = false)
    private String note;

    @Column(nullable = false, updatable = false)
    private Instant at;

    @Embedded
    private Registration registration;

    protected ClientEvent() {
        // JPA
    }

    ClientEvent(UUID clientId, Kind kind, String note, Instant at) {
        this.clientId = clientId;
        this.kind = kind;
        this.note = note;
        this.at = at;
    }

    /** O clique que registrou o "respondeu", para desfazer; só antes de gravar. */
    ClientEvent registered(Registration registration) {
        this.registration = registration;
        return this;
    }

    public UUID getId() {
        return id;
    }

    public UUID getClientId() {
        return clientId;
    }

    public Kind getKind() {
        return kind;
    }

    public String getNote() {
        return note;
    }

    public Instant getAt() {
        return at;
    }

    public Registration getRegistration() {
        return registration;
    }
}
