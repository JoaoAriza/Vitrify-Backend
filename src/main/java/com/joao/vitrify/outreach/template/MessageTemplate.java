package com.joao.vitrify.outreach.template;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "message_template")
public class MessageTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String locale;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TemplatePurpose purpose;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String body;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MessageTemplate() {
        // JPA
    }

    public MessageTemplate(String locale, TemplatePurpose purpose, String name, String body, boolean isDefault) {
        this.locale = locale;
        this.purpose = purpose;
        this.name = name;
        this.body = body;
        this.isDefault = isDefault;
    }

    void edit(String locale, TemplatePurpose purpose, String name, String body) {
        this.locale = locale;
        this.purpose = purpose;
        this.name = name;
        this.body = body;
    }

    void setDefault(boolean isDefault) {
        this.isDefault = isDefault;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getLocale() {
        return locale;
    }

    public TemplatePurpose getPurpose() {
        return purpose;
    }

    public String getName() {
        return name;
    }

    public String getBody() {
        return body;
    }

    public boolean isDefault() {
        return isDefault;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
