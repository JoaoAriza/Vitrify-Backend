package com.joao.vitrify.search;

import com.joao.vitrify.outreach.phone.PhoneInfo;
import com.joao.vitrify.search.web.WebPresence;
import com.joao.vitrify.search.web.WebSearchClient;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** O que entra e sai da API de busca. */
public final class SearchDtos {

    private SearchDtos() {
    }

    /**
     * POST /api/searches (e /estimate). placesType null = texto livre (sem includedType).
     * mode GRADE = a cidade inteira; requestBudget = o teto confirmado na estimativa.
     */
    public record CreateRequest(
            String countryCode,
            String region,
            String city,
            String district,
            String categoryLabel,
            String placesType,
            Search.Filters filters,
            Search.Mode mode,
            Integer requestBudget) {
    }

    /**
     * POST /api/searches/estimate: a grade inicial e quanto ela pode custar, antes de executar.
     *
     * @param minRequests     uma página por célula
     * @param maxWithoutSplit três páginas por célula, sem dividir nenhuma
     * @param suggestedBudget o teto sugerido (o dobro, para dividir as áreas cheias), até o que sobra no mês
     * @param geocodingCached a cidade veio do cache (não gastou consulta de Geocoding agora)
     */
    public record Estimate(
            String formattedAddress,
            double widthKm,
            double heightKm,
            int initialCells,
            double cellKm,
            int minRequests,
            int maxWithoutSplit,
            int suggestedBudget,
            long remainingThisMonth,
            int monthlyLimit,
            boolean geocodingCached,
            int maxDepth) {
    }

    /** Uma cidade de onde vieram resultados que ficaram de fora, e quantos. */
    public record OutsideCity(String name, int count) {
    }

    public record SearchView(
            UUID id,
            String countryCode,
            String countryName,
            String region,
            String city,
            String district,
            String categoryLabel,
            String placesType,
            String textQuery,
            Search.Filters filters,
            Search.Status status,
            int requestsUsed,
            int resultsCount,
            long importedCount,
            /* em aberto, com o link do Google levando a um domínio que não existe mais */
            long deadSites,
            /* em aberto, sem site e com a ficha do Google sem horário */
            long withoutHours,
            String error,
            Instant createdAt,
            Instant finishedAt,
            Search.Mode mode,
            Integer requestBudget,
            int cellsPlanned,
            int cellsDone,
            int cellsSplit,
            int outsideCity,
            /* as 5 mais comuns, para eu reconhecer a cidade com outro nome */
            List<OutsideCity> outsideCities,
            /* a verificação na web desta busca; null na lista de buscas */
            WebChecker.Progress webCheck) {

        private static final int OUTSIDE_SHOWN = 5;

        static SearchView of(Search s, String countryName, long imported, long deadSites,
                             long withoutHours, WebChecker.Progress webCheck) {
            return new SearchView(s.getId(), s.getCountryCode(), countryName, s.getRegion(), s.getCity(),
                    s.getDistrict(), s.getCategoryLabel(), s.getPlacesType(), s.getTextQuery(), s.getFilters(),
                    s.getStatus(), s.getRequestsUsed(), s.getResultsCount(), imported, deadSites, withoutHours,
                    s.getError(), s.getCreatedAt(), s.getFinishedAt(), s.getMode(), s.getRequestBudget(),
                    s.getCellsPlanned(), s.getCellsDone(), s.getCellsSplit(), s.getOutsideCity(), outsideCities(s), webCheck);
        }

        private static List<OutsideCity> outsideCities(Search s) {
            return s.getOutsideCities().entrySet().stream()
                    .map(e -> new OutsideCity(e.getKey(), e.getValue()))
                    .sorted(Comparator.comparingInt(OutsideCity::count).reversed().thenComparing(OutsideCity::name))
                    .limit(OUTSIDE_SHOWN)
                    .toList();
        }
    }

    /**
     * O que já aconteceu com o negócio antes desta busca: CONTATADO/IMPORTADO (com o cliente)
     * ou VISTO/DESCARTADO em outra busca.
     */
    public record KnownView(KnownPlaces.Status status, Instant since, UUID clientId) {
    }

    /** O que a verificação na web achou (null em cada um = nada). sure = dá para afirmar que é dele. */
    public record WebView(WebPresence.Link website, WebPresence.Link instagram, WebPresence.Link facebook,
                          Instant checkedAt) {

        static WebView of(WebChecks.Check check) {
            return check == null ? null
                    : new WebView(check.website(), check.instagram(), check.facebook(), check.checkedAt());
        }
    }

    public record ResultView(
            UUID id,
            String placeId,
            String displayName,
            String formattedAddress,
            String phone,
            String phoneType,
            boolean whatsappLikely,
            String websiteUri,
            LeadScore.WebsiteKind websiteKind,
            BigDecimal rating,
            Integer ratingCount,
            String primaryType,
            String googleMapsUri,
            /* a ficha do Google não mostra o horário */
            boolean withoutHours,
            int score,
            boolean discarded,
            UUID importedClientId,
            boolean doNotContact,
            KnownView known,
            /* null = ainda não verificado na web */
            WebView web) {

        static ResultView of(SearchResult r, PhoneInfo phone, boolean doNotContact, KnownView known,
                             WebChecks.Check check) {
            boolean valid = phone != null && phone.valid();
            return new ResultView(r.getId(), r.getPlaceId(), r.getDisplayName(), r.getFormattedAddress(),
                    valid ? phone.international() : r.getPhoneInternational(), valid ? phone.type() : null,
                    valid && phone.whatsappLikely(), r.getWebsiteUri(), r.getWebsiteKind(), r.getRating(),
                    r.getRatingCount(), r.getPrimaryType(), r.getGoogleMapsUri(), r.isWithoutHours(), r.getScore(),
                    r.isDiscarded(), r.getImportedClientId(), doNotContact, known, WebView.of(check));
        }
    }

    /**
     * GET /api/searches/{id}/results?semSite=&comTelefone=&notaMin=&minAvaliacoes=&semHorario=&descartados=
     * "Sem site" inclui quem só tem rede social ou o site fora do ar (também precisa de site).
     */
    public record ResultFilters(Boolean semSite, Boolean comTelefone, Double notaMin, Integer minAvaliacoes,
                                Boolean semHorario, Boolean descartados) {

        boolean matches(SearchResult r) {
            if (!Boolean.TRUE.equals(descartados) && r.isDiscarded()) {
                return false;
            }
            if (Boolean.TRUE.equals(semSite) && r.getWebsiteKind() == LeadScore.WebsiteKind.SITE) {
                return false;
            }
            if (Boolean.TRUE.equals(semHorario) && !r.isWithoutHours()) {
                return false;
            }
            if (Boolean.TRUE.equals(comTelefone) && r.getPhoneInternational() == null) {
                return false;
            }
            if (notaMin != null && (r.getRating() == null || r.getRating().doubleValue() < notaMin)) {
                return false;
            }
            return minAvaliacoes == null || (r.getRatingCount() != null && r.getRatingCount() >= minAvaliacoes);
        }
    }

    public record ImportRequest(List<UUID> resultIds) {
    }

    public record ImportResponse(UUID clientId, boolean alreadyImported) {
    }

    public record BatchImportResponse(List<SearchImporter.Outcome> imported, List<SearchImporter.Outcome> skipped) {
    }

    public record DiscardRequest(Boolean discarded) {
    }

    /** GET /api/usage/maps — o widget do painel. */
    public record UsageView(
            String month,
            long used,
            int freeTier,
            int limit,
            int hardLimit,
            long remaining,
            double estimatedCostUsd,
            boolean blocked,
            Instant resetsAt,
            boolean keyConfigured,
            long geocodingUsed,
            int geocodingFreeTier,
            int geocodingLimit,
            long detailsUsed,
            int detailsFreeTier,
            int detailsLimit,
            long webUsed,
            int webFreeTier,
            int webLimit,
            WebChecker.State webState,
            // Exa, a reserva da Tavily: o contador dela e se a chave está no .env.
            long exaUsed,
            int exaFreeTier,
            int exaLimit,
            boolean exaConfigured,
            // Quem responde a próxima verificação (null = desligada).
            WebSearchClient.Provider webVia) {
    }
}
