package com.joao.vitrify.outreach.dnc;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * "Não contatar" (HANDOFF §4.5, LGPD): telefone em E.164 e/ou place_id do Google. Bloqueia
 * link, envio e (fase 5) importação. Pedido de parada entra aqui na hora.
 */
@Entity
@Table(name = "do_not_contact")
public class DoNotContact {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "phone_e164")
    private String phoneE164;

    @Column(name = "place_id")
    private String placeId;

    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DoNotContact() {
        // JPA
    }

    DoNotContact(String phoneE164, String placeId, String reason) {
        this.phoneE164 = phoneE164;
        this.placeId = placeId;
        this.reason = reason;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getPhoneE164() {
        return phoneE164;
    }

    public String getPlaceId() {
        return placeId;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
