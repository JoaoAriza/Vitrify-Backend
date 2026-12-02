package com.joao.vitrify.client.media;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Uma foto ou um vídeo do cliente para a vitrine: o fundo do topo (um só) ou um item da
 * galeria. Os arquivos (storage/uploads/media/…) já são os re-encodados; nada muda depois de
 * gravado — trocar é apagar e enviar de novo.
 */
@Entity
@Table(name = "client_media")
public class ClientMedia {

    /** Onde aparece na vitrine. */
    public enum Slot { HERO, GALLERY }

    public enum Kind { PHOTO, VIDEO }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false, updatable = false)
    private UUID clientId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Slot slot;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Kind kind;

    @Column(name = "file_path", nullable = false, updatable = false)
    private String filePath;

    @Column(name = "poster_path", updatable = false)
    private String posterPath;

    @Column(nullable = false, updatable = false)
    private int width;

    @Column(nullable = false, updatable = false)
    private int height;

    @Column(name = "duration_ms", updatable = false)
    private Integer durationMs;

    @Column(nullable = false)
    private int position;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ClientMedia() {
        // JPA
    }

    private ClientMedia(UUID clientId, Slot slot, Kind kind, String filePath, String posterPath, int width,
                        int height, Integer durationMs, int position) {
        this.clientId = clientId;
        this.slot = slot;
        this.kind = kind;
        this.filePath = filePath;
        this.posterPath = posterPath;
        this.width = width;
        this.height = height;
        this.durationMs = durationMs;
        this.position = position;
        this.createdAt = Instant.now();
    }

    static ClientMedia photo(UUID clientId, Slot slot, String filePath, int width, int height, int position) {
        return new ClientMedia(clientId, slot, Kind.PHOTO, filePath, null, width, height, null, position);
    }

    static ClientMedia video(UUID clientId, Slot slot, String filePath, String posterPath, int width, int height,
                             int durationMs, int position) {
        return new ClientMedia(clientId, slot, Kind.VIDEO, filePath, posterPath, width, height, durationMs, position);
    }

    public boolean isVideo() {
        return kind == Kind.VIDEO;
    }

    public UUID getId() {
        return id;
    }

    public UUID getClientId() {
        return clientId;
    }

    public Slot getSlot() {
        return slot;
    }

    public Kind getKind() {
        return kind;
    }

    public String getFilePath() {
        return filePath;
    }

    public String getPosterPath() {
        return posterPath;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public Integer getDurationMs() {
        return durationMs;
    }

    public int getPosition() {
        return position;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
