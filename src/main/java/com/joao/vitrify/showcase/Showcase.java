package com.joao.vitrify.showcase;

import com.joao.vitrify.showcase.render.ShowcaseData;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Uma vitrine = um modelo numa versão. "Gerar vitrines" cria as 3 de uma vez com a mesma
 * versão; regerar cria a versão seguinte e nunca altera as anteriores (o envio registra
 * qual versão foi mandada).
 */
@Entity
@Table(name = "showcase")
public class Showcase {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false, updatable = false)
    private UUID clientId;

    @Column(name = "template_code", nullable = false, updatable = false)
    private TemplateCode templateCode;

    @Column(nullable = false, updatable = false)
    private int version;

    @Column(nullable = false, unique = true, updatable = false)
    private String slug;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "data_snapshot", nullable = false, updatable = false)
    private ShowcaseData dataSnapshot;

    /** HTML no modo INLINE (autocontido): preview, PNG e vídeo leem daqui. */
    @Column(nullable = false, updatable = false)
    private String html;

    @Column(name = "png_desktop_path")
    private String pngDesktopPath;

    @Column(name = "png_mobile_path")
    private String pngMobilePath;

    @Column(name = "zip_path")
    private String zipPath;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "video_status")
    private VideoStatus videoStatus;

    @Column(name = "video_attempts", nullable = false)
    private int videoAttempts;

    @Column(name = "video_error")
    private String videoError;

    @Column(name = "video_master_path")
    private String videoMasterPath;

    @Column(name = "video_send_path")
    private String videoSendPath;

    @Column(name = "video_poster_path")
    private String videoPosterPath;

    @Column(name = "video_duration_ms")
    private Integer videoDurationMs;

    /** Quando a limpeza apagou o vídeo (o cliente saiu do funil); nulo se nunca apagou. */
    @Column(name = "video_discarded_at")
    private Instant videoDiscardedAt;

    protected Showcase() {
        // JPA
    }

    public Showcase(UUID clientId, TemplateCode templateCode, int version, String slug, ShowcaseData dataSnapshot,
                    String html) {
        this.clientId = clientId;
        this.templateCode = templateCode;
        this.version = version;
        this.slug = slug;
        this.dataSnapshot = dataSnapshot;
        this.html = html;
        this.createdAt = Instant.now();
    }

    public void setPngPaths(String desktop, String mobile) {
        this.pngDesktopPath = desktop;
        this.pngMobilePath = mobile;
    }

    public void setZipPath(String zipPath) {
        this.zipPath = zipPath;
    }

    // ── Vídeo (§4.4.1): nasce sem; só existe na vitrine que o dono escolheu ──

    public boolean hasVideo() {
        return videoStatus != null;
    }

    /** PENDENTE/ERRO (ou GERANDO interrompido) → GERANDO, contando a tentativa. */
    public void startVideo() {
        this.videoStatus = VideoStatus.GERANDO;
        this.videoAttempts++;
        this.videoError = null;
    }

    /** O master.mp4 não fica guardado (ver VideoGenerator): pronto é o envio e a capa. */
    public void videoReady(String sendPath, String posterPath, long durationMillis) {
        this.videoStatus = VideoStatus.PRONTO;
        this.videoMasterPath = null;
        this.videoSendPath = sendPath;
        this.videoPosterPath = posterPath;
        this.videoDurationMs = (int) durationMillis;
        this.videoError = null;
        this.videoDiscardedAt = null;
    }

    public void videoFailed(String error) {
        this.videoStatus = VideoStatus.ERRO;
        this.videoError = error == null ? "Erro desconhecido." : error.length() > 2000 ? error.substring(0, 2000) : error;
    }

    /** "Gerar vídeo" (ou gerar de novo): entra na fila com as tentativas zeradas. */
    public void requestVideo() {
        this.videoStatus = VideoStatus.PENDENTE;
        this.videoAttempts = 0;
        this.videoError = null;
        this.videoDiscardedAt = null;
    }

    /** O dono escolheu outra vitrine desta versão para o vídeo: esta volta a não ter. */
    public void dropVideo() {
        this.videoStatus = null;
        this.videoAttempts = 0;
        this.videoError = null;
        this.videoMasterPath = null;
        this.videoSendPath = null;
        this.videoPosterPath = null;
        this.videoDurationMs = null;
        this.videoDiscardedAt = null;
    }

    /**
     * A limpeza apagou os arquivos (o cliente saiu do funil): volta a não ter vídeo, guardando
     * quando, para a tela explicar. "Gerar vídeo" faz de novo, igual (mesmo HTML = mesmo vídeo).
     */
    public void discardVideo(Instant at) {
        dropVideo();
        this.videoDiscardedAt = at;
    }

    /** Vídeos de antes da mudança guardavam o master: a limpeza tira o arquivo e o caminho. */
    public void dropMaster() {
        this.videoMasterPath = null;
    }

    public UUID getId() {
        return id;
    }

    public UUID getClientId() {
        return clientId;
    }

    public TemplateCode getTemplateCode() {
        return templateCode;
    }

    public int getVersion() {
        return version;
    }

    public String getSlug() {
        return slug;
    }

    public ShowcaseData getDataSnapshot() {
        return dataSnapshot;
    }

    public String getHtml() {
        return html;
    }

    public String getPngDesktopPath() {
        return pngDesktopPath;
    }

    public String getPngMobilePath() {
        return pngMobilePath;
    }

    public String getZipPath() {
        return zipPath;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public VideoStatus getVideoStatus() {
        return videoStatus;
    }

    public int getVideoAttempts() {
        return videoAttempts;
    }

    public String getVideoError() {
        return videoError;
    }

    public String getVideoMasterPath() {
        return videoMasterPath;
    }

    public String getVideoSendPath() {
        return videoSendPath;
    }

    public String getVideoPosterPath() {
        return videoPosterPath;
    }

    public Integer getVideoDurationMs() {
        return videoDurationMs;
    }

    public Instant getVideoDiscardedAt() {
        return videoDiscardedAt;
    }
}
