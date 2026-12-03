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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Uma busca no Google Places (HANDOFF §4.2): RUNNING → DONE ou FAILED. */
@Entity
@Table(name = "search")
public class Search {

    public enum Status { RUNNING, DONE, FAILED }

    /** SIMPLES = uma consulta (até 60); GRADE = a cidade inteira em células (fase 8). */
    public enum Mode { SIMPLES, GRADE }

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

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Mode mode = Mode.SIMPLES;

    /** O teto que eu confirmei na estimativa (só GRADE). */
    @Column(name = "request_budget")
    private Integer requestBudget;

    @Column(name = "cells_planned", nullable = false)
    private int cellsPlanned;

    @Column(name = "cells_done", nullable = false)
    private int cellsDone;

    @Column(name = "cells_split", nullable = false)
    private int cellsSplit;

    /** Quantos o Google devolveu de outra cidade (ficaram de fora da lista). */
    @Column(name = "outside_city", nullable = false)
    private int outsideCity;

    /** De quais cidades eram os que ficaram de fora (nome → quantos). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "outside_cities", nullable = false)
    private Map<String, Integer> outsideCities = Map.of();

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

    void planGrid(int initialCells, int budget) {
        this.mode = Mode.GRADE;
        this.cellsPlanned = initialCells;
        this.requestBudget = budget;
    }

    /** Uma célula terminou; dividida = entraram 4 no lugar dela. */
    void cellDone(boolean split) {
        cellsDone++;
        if (split) {
            cellsSplit++;
            cellsPlanned += 4;
        }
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

    /** Um nome de cidade para cada resultado que ficou de fora. */
    void addOutside(List<String> cities) {
        if (cities.isEmpty()) {
            return;
        }
        Map<String, Integer> counts = new TreeMap<>(outsideCities);
        cities.forEach(city -> counts.merge(city, 1, Integer::sum));
        this.outsideCity += cities.size();
        this.outsideCities = counts;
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

    public Mode getMode() {
        return mode;
    }

    public Integer getRequestBudget() {
        return requestBudget;
    }

    public int getCellsPlanned() {
        return cellsPlanned;
    }

    public int getCellsDone() {
        return cellsDone;
    }

    public int getCellsSplit() {
        return cellsSplit;
    }

    public int getOutsideCity() {
        return outsideCity;
    }

    public Map<String, Integer> getOutsideCities() {
        return outsideCities;
    }
}
