package com.joao.vitrify.search;

import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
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

    /** A verificação na web achou (ou eu desmenti) um site: muda a classificação e os pontos. */
    void reclassify(LeadScore.WebsiteKind kind, int score) {
        this.websiteKind = kind;
        this.score = (short) score;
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
}
