package com.joao.vitrify.search;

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

/** Uma busca no Google Places (HANDOFF §4.2): RUNNING → DONE ou FAILED. */
@Entity
@Table(name = "search")
public class Search {

    public enum Status { RUNNING, DONE, FAILED }

    /** Filtros do formulário: aplicados na tela de resultados (não gastam requisição). */
    public record Filters(Boolean semSite, Boolean comTelefone, Double notaMin, Integer minAvaliacoes) {

        public static final Filters NONE = new Filters(false, false, null, null);
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode;

    private String region;

    @Column(nullable = false)
    private String city;

    private String district;

    @Column(name = "category_label", nullable = false)
    private String categoryLabel;

    @Column(name = "places_type")
    private String placesType;

    @Column(name = "text_query", nullable = false)
    private String textQuery;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Filters filters;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(name = "requests_used", nullable = false)
    private int requestsUsed;

    @Column(name = "results_count", nullable = false)
    private int resultsCount;

    private String error;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected Search() {
        // JPA
    }

    Search(String countryCode, String region, String city, String district, String categoryLabel,
           String placesType, String textQuery, Filters filters, Instant now) {
        this.countryCode = countryCode;
        this.region = region;
        this.city = city;
        this.district = district;
        this.categoryLabel = categoryLabel;
        this.placesType = placesType;
        this.textQuery = textQuery;
        this.filters = filters;
        this.status = Status.RUNNING;
        this.createdAt = now;
    }

    void finish(Status status, String error, int requestsUsed, int resultsCount, Instant now) {
        this.status = status;
        this.error = error;
        this.requestsUsed = requestsUsed;
        this.resultsCount = resultsCount;
        this.finishedAt = now;
    }

    void progress(int requestsUsed, int resultsCount) {
        this.requestsUsed = requestsUsed;
        this.resultsCount = resultsCount;
    }

    public UUID getId() {
        return id;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public String getRegion() {
        return region;
    }

    public String getCity() {
        return city;
    }

    public String getDistrict() {
        return district;
    }

    public String getCategoryLabel() {
        return categoryLabel;
    }

    public String getPlacesType() {
        return placesType;
    }

    public String getTextQuery() {
        return textQuery;
    }

    public Filters getFilters() {
        return filters;
    }

    public Status getStatus() {
        return status;
    }

    public int getRequestsUsed() {
        return requestsUsed;
    }

    public int getResultsCount() {
        return resultsCount;
    }

    public String getError() {
        return error;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
