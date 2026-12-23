package com.joao.vitrify.search;

import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.outreach.phone.PhoneInfo;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Um lugar devolvido pelo Google numa busca. Dado do Google: apagado em 30 dias se não for
 * importado (termos, §9) — só o place_id fica para sempre, em known_place.
 */
@Entity
@Table(name = "search_result")
public class SearchResult {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "search_id", nullable = false, updatable = false)
    private UUID searchId;

    @Column(name = "place_id", nullable = false, updatable = false)
    private String placeId;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "formatted_address")
    private String formattedAddress;

    @Column(name = "phone_international")
    private String phoneInternational;

    @Column(name = "website_uri")
    private String websiteUri;

    @Enumerated(EnumType.STRING)
    @Column(name = "website_kind", nullable = false)
    private LeadScore.WebsiteKind websiteKind;

    @Column(name = "primary_type")
    private String primaryType;

    private BigDecimal rating;

    @Column(name = "rating_count")
    private Integer ratingCount;

    @Column(name = "business_status")
    private String businessStatus;

    @Column(name = "google_maps_uri")
    private String googleMapsUri;

    @Column(nullable = false)
    private short score;

    @Column(name = "imported_client_id")
    private UUID importedClientId;

    @Column(nullable = false)
    private boolean discarded;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    private String locality;

    private String region;

    /** O DNS diz que o domínio do link do Google não existe mais ({@link DeadSites}). */
    @Column(name = "site_dead", nullable = false)
    private boolean siteDead;

    @Column(name = "site_checked_at")
    private Instant siteCheckedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "opening_hours")
    private Map<Weekday, List<TimeRange>> openingHours;

    protected SearchResult() {
        // JPA
    }

    SearchResult(UUID searchId, String placeId, String displayName, String formattedAddress, String phoneInternational,
                 String websiteUri, LeadScore.WebsiteKind websiteKind, String primaryType, BigDecimal rating,
                 Integer ratingCount, String businessStatus, String googleMapsUri, int score, String locality,
                 String region, Map<Weekday, List<TimeRange>> openingHours, Instant fetchedAt, Instant expiresAt) {
        this.searchId = searchId;
        this.placeId = placeId;
        this.displayName = displayName;
        this.formattedAddress = formattedAddress;
        this.phoneInternational = phoneInternational;
        this.websiteUri = websiteUri;
        this.websiteKind = websiteKind;
        this.primaryType = primaryType;
        this.rating = rating;
        this.ratingCount = ratingCount;
        this.businessStatus = businessStatus;
        this.googleMapsUri = googleMapsUri;
        this.score = (short) score;
        this.locality = locality;
        this.region = region;
        this.openingHours = openingHours;
        this.fetchedAt = fetchedAt;
        this.expiresAt = expiresAt;
    }

    void markImported(UUID clientId) {
        this.importedClientId = clientId;
    }

    /** O que a ficha do Google diz do site, sem a verificação na web. */
    LeadScore.WebsiteKind googleKind() {
        LeadScore.WebsiteKind kind = LeadScore.classify(websiteUri);
        return kind == LeadScore.WebsiteKind.SITE && siteDead ? LeadScore.WebsiteKind.DEAD : kind;
    }

    /** @return se mudou (saiu do ar ou voltou): aí é preciso classificar de novo */
    boolean siteChecked(boolean dead, Instant now) {
        boolean changed = siteDead != dead;
        this.siteDead = dead;
        this.siteCheckedAt = now;
        return changed;
    }

    /** O link que a ficha do Google tem agora (null = tiraram). */
    void linkOnGoogle(String uri) {
        this.websiteUri = SearchWriter.cut(uri, 2048);
    }

    /**
     * Junta tudo o que se sabe do site (o link do Google, o DNS e a verificação na web) e refaz os pontos.
     *
     * @param check o que a verificação na web achou deste lugar (null = nada ainda)
     */
    void classify(WebChecks.Check check, PhoneInfo phone) {
        this.websiteKind = check == null ? googleKind() : check.kindWith(googleKind(), websiteUri);
        this.score = (short) LeadScore.score(websiteKind, phone.valid() && phone.whatsappLikely(), ratingCount);
    }

    void setDiscarded(boolean discarded) {
        this.discarded = discarded;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSearchId() {
        return searchId;
    }

    public String getPlaceId() {
        return placeId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getFormattedAddress() {
        return formattedAddress;
    }

    public String getPhoneInternational() {
        return phoneInternational;
    }

    public String getWebsiteUri() {
        return websiteUri;
    }

    public LeadScore.WebsiteKind getWebsiteKind() {
        return websiteKind;
    }

    public boolean isSiteDead() {
        return siteDead;
    }

    public String getPrimaryType() {
        return primaryType;
    }

    public BigDecimal getRating() {
        return rating;
    }

    public Integer getRatingCount() {
        return ratingCount;
    }

    public String getBusinessStatus() {
        return businessStatus;
    }

    public String getGoogleMapsUri() {
        return googleMapsUri;
    }

    public int getScore() {
        return score;
    }

    public UUID getImportedClientId() {
        return importedClientId;
    }

    public boolean isDiscarded() {
        return discarded;
    }

    public Instant getFetchedAt() {
        return fetchedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public String getLocality() {
        return locality;
    }

    public String getRegion() {
        return region;
    }

    public Map<Weekday, List<TimeRange>> getOpeningHours() {
        return openingHours;
    }

    /** A ficha do Google não mostrava o horário no dia da busca. */
    public boolean isWithoutHours() {
        return openingHours == null;
    }
}
