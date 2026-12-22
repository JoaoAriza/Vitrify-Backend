package com.joao.vitrify.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.time.format.DateTimeFormatter;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Configurações do dono (linha única, id = 1, criada pela V1): remetente, trava de envio e
 * Fila do dia (janelas, geração, diversificação, freio).
 */
@Entity
@Table(name = "app_settings")
public class AppSettings {

    /**
     * Teto de primeiros contatos por dia FIXO NO CÓDIGO (HANDOFF §4.9): passar disso exige
     * mudar o código, de propósito. A tela aceita de 1 até aqui; o banco também recusa > 50.
     */
    public static final int HARD_DAILY_CAP = 50;

    public static final short SINGLETON_ID = 1;

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    /** Horário do dono ou janela do cliente: dias ("MON"…) e faixas "HH:mm". */
    public record Slot(String start, String end) {
    }

    public record ClientWindow(List<String> days, List<Slot> slots) {
    }

    public record OwnerAvailability(String timeZone, List<String> days, List<Slot> slots) {
    }

    @Id
    private short id;

    @Column(name = "sender_name")
    private String senderName;

    @Column(name = "sender_company")
    private String senderCompany;

    private String signature;

    @Column(name = "no_response_days", nullable = false)
    private int noResponseDays;

    @Column(name = "fallback_locale", nullable = false)
    private String fallbackLocale;

    @Column(name = "maps_monthly_limit_enterprise", nullable = false)
    private int mapsMonthlyLimitEnterprise;

    @Column(name = "maps_monthly_limit_essentials", nullable = false)
    private int mapsMonthlyLimitEssentials;

    @Column(name = "maps_monthly_limit_details", nullable = false)
    private int mapsMonthlyLimitDetails;

    @Column(name = "web_search_monthly_limit", nullable = false)
    private int webSearchMonthlyLimit;

    @Column(name = "exa_monthly_limit", nullable = false)
    private int exaMonthlyLimit;

    @Column(name = "daily_send_cap", nullable = false)
    private int dailySendCap;

    @Column(name = "min_send_interval_s", nullable = false)
    private int minSendIntervalS;

    /** Primeiros contatos em qualquer janela de 60 minutos (0 = sem limite por hora). */
    @Column(name = "hourly_send_cap", nullable = false)
    private int hourlySendCap;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "client_window", nullable = false)
    private ClientWindow clientWindow;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "owner_availability", nullable = false)
    private OwnerAvailability ownerAvailability;

    /**
     * Coluna "time" (hora de parede, sem fuso) lida e gravada como texto HH:mm: com
     * hibernate.jdbc.time_zone=UTC o Hibernate converteria um LocalTime de/para UTC e 07:00
     * viraria 04:00 no fuso da JVM.
     */
    @Column(name = "queue_generation_time", nullable = false, columnDefinition = "time")
    @ColumnTransformer(read = "to_char(queue_generation_time, 'HH24:MI')", write = "cast(? as time)")
    private String queueGenerationTime;

    @Column(name = "diversity_max_pct", nullable = false)
    private int diversityMaxPct;

    /** % de recusas em 7 dias que liga o freio (0 = recusa não conta). */
    @Column(name = "brake_refusal_pct", nullable = false)
    private int brakeRefusalPct;

    @Column(name = "brake_block_count", nullable = false)
    private int brakeBlockCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "first_contact_mode", nullable = false)
    private FirstContactMode firstContactMode;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AppSettings() {
        // JPA
    }

    public void updateSender(String senderName, String senderCompany, String signature) {
        this.senderName = senderName;
        this.senderCompany = senderCompany;
        this.signature = signature;
    }

    /** Dias sem atualização até o cliente virar "sem resposta" (1–90; o banco também confere). */
    public void updateNoResponseDays(int days) {
        this.noResponseDays = Math.clamp(days, 1, 90);
    }

    public void updateSendLimits(int dailySendCap, int minSendIntervalS) {
        this.dailySendCap = Math.clamp(dailySendCap, 1, HARD_DAILY_CAP);
        this.minSendIntervalS = Math.max(0, minSendIntervalS);
    }

    /** Limite por hora (0 = sem; o banco também recusa > 50). */
    public void updateHourlySendCap(int cap) {
        this.hourlySendCap = Math.clamp(cap, 0, HARD_DAILY_CAP);
    }

    /** Primeiro contato: texto + imagem (padrão), só texto pedindo para mandar o vídeo, ou texto + vídeo. */
    public void updateFirstContact(FirstContactMode mode) {
        this.firstContactMode = mode;
    }

    /** Fila do dia (§4.8): já validado pelo SettingsService. */
    public void updateQueue(ClientWindow clientWindow, OwnerAvailability ownerAvailability,
                            LocalTime queueGenerationTime, int diversityMaxPct, int brakeRefusalPct,
                            int brakeBlockCount) {
        this.clientWindow = clientWindow;
        this.ownerAvailability = ownerAvailability;
        this.queueGenerationTime = HH_MM.format(queueGenerationTime);
        this.diversityMaxPct = diversityMaxPct;
        this.brakeRefusalPct = brakeRefusalPct;
        this.brakeBlockCount = brakeBlockCount;
    }

    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    /** Fuso do dono: define o que é "hoje" para o limite diário. */
    public ZoneId ownerZone() {
        String zone = ownerAvailability == null ? null : ownerAvailability.timeZone();
        return ZoneId.of(zone == null || zone.isBlank() ? "America/Sao_Paulo" : zone);
    }

    /** O limite em vigor nunca passa do teto do código, mesmo que alguém mexa no banco. */
    public int effectiveDailyCap() {
        return Math.clamp(dailySendCap, 1, HARD_DAILY_CAP);
    }

    public String getSenderName() {
        return senderName;
    }

    public String getSenderCompany() {
        return senderCompany;
    }

    public String getSignature() {
        return signature;
    }

    /** Limite local de requisições de busca por mês (o teto é MAPS_MONTHLY_LIMIT_ENTERPRISE do .env). */
    public int getMapsMonthlyLimitEnterprise() {
        return mapsMonthlyLimitEnterprise;
    }

    public void updateMapsLimit(int limit) {
        this.mapsMonthlyLimitEnterprise = Math.max(0, limit);
    }

    /** Limite local de consultas de Geocoding por mês (o teto é MAPS_MONTHLY_LIMIT_ESSENTIALS do .env). */
    public int getMapsMonthlyLimitEssentials() {
        return mapsMonthlyLimitEssentials;
    }

    public void updateGeocodingLimit(int limit) {
        this.mapsMonthlyLimitEssentials = Math.max(0, limit);
    }

    /** Limite local de consultas de detalhes por mês (o teto é MAPS_MONTHLY_LIMIT_DETAILS do .env). */
    public int getMapsMonthlyLimitDetails() {
        return mapsMonthlyLimitDetails;
    }

    public void updateDetailsLimit(int limit) {
        this.mapsMonthlyLimitDetails = Math.max(0, limit);
    }

    /** Limite local de verificações na web por mês (0 = não verificar; o teto é WEB_SEARCH_MONTHLY_LIMIT do .env). */
    public int getWebSearchMonthlyLimit() {
        return webSearchMonthlyLimit;
    }

    public void updateWebSearchLimit(int limit) {
        this.webSearchMonthlyLimit = Math.max(0, limit);
    }

    /** Limite local da Exa, a reserva da Tavily, por mês (0 = sem reserva; o teto é EXA_MONTHLY_LIMIT do .env). */
    public int getExaMonthlyLimit() {
        return exaMonthlyLimit;
    }

    public void updateExaLimit(int limit) {
        this.exaMonthlyLimit = Math.max(0, limit);
    }

    public FirstContactMode getFirstContactMode() {
        return firstContactMode;
    }

    public int getNoResponseDays() {
        return noResponseDays;
    }

    public String getFallbackLocale() {
        return fallbackLocale;
    }

    public int getDailySendCap() {
        return dailySendCap;
    }

    public int getMinSendIntervalS() {
        return minSendIntervalS;
    }

    public int getHourlySendCap() {
        return hourlySendCap;
    }

    public ClientWindow getClientWindow() {
        return clientWindow;
    }

    public OwnerAvailability getOwnerAvailability() {
        return ownerAvailability;
    }

    public LocalTime getQueueGenerationTime() {
        return LocalTime.parse(queueGenerationTime, HH_MM);
    }

    public int getDiversityMaxPct() {
        return diversityMaxPct;
    }

    public int getBrakeRefusalPct() {
        return brakeRefusalPct;
    }

    public int getBrakeBlockCount() {
        return brakeBlockCount;
    }
}
