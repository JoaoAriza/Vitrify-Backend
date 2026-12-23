package com.joao.vitrify.search;

import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.outreach.phone.PhoneInfo;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.search.places.PlacesResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Grava cada página da busca numa transação própria (o que já veio fica, mesmo se a próxima falhar). */
@Component
class SearchWriter {

    /** Retenção dos resultados não importados (termos do Google, §9). */
    static final Duration RETENTION = Duration.ofDays(30);

    private static final Weekday[] BY_GOOGLE_DAY = {
        Weekday.SUN, Weekday.MON, Weekday.TUE, Weekday.WED, Weekday.THU, Weekday.FRI, Weekday.SAT};

    private static final int MINUTES_OF_DAY = 24 * 60;

    private final SearchRepository searches;
    private final SearchResultRepository results;
    private final KnownPlaces known;
    private final PhoneNumbers phones;
    private final JdbcClient jdbc;
    private final Clock clock;

    SearchWriter(SearchRepository searches, SearchResultRepository results, KnownPlaces known, PhoneNumbers phones,
                 JdbcClient jdbc, Clock clock) {
        this.searches = searches;
        this.results = results;
        this.known = known;
        this.phones = phones;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Só negócios em funcionamento e da cidade pesquisada; o mesmo lugar em duas páginas entra
     * uma vez. Quem é de outra cidade não entra (nem fica marcado como visto) — a busca só
     * guarda quantos foram e de quais cidades, para a tela avisar.
     */
    @Transactional
    public int savePage(UUID searchId, List<PlacesResponse.Place> places, CityMatch city) {
        Search search = searches.findById(searchId).orElseThrow();
        Instant now = clock.instant();
        int saved = 0;
        List<String> outside = new ArrayList<>();
        for (PlacesResponse.Place place : places) {
            if (place.id() == null || place.name() == null
                    || (place.businessStatus() != null && !"OPERATIONAL".equals(place.businessStatus()))
                    || results.existsBySearchIdAndPlaceId(searchId, place.id())) {
                continue;
            }
            String region = CityMatch.regionOf(place, search.getCountryCode());
            if (city.outside(place, region)) {
                outside.add(cut(CityMatch.citiesOf(place).getFirst(), 120));
                continue;
            }
            LeadScore.WebsiteKind kind = LeadScore.classify(place.websiteUri());
            PhoneInfo phone = place.internationalPhoneNumber() == null ? null
                    : phones.inspect(place.internationalPhoneNumber(), search.getCountryCode());
            boolean whatsapp = phone != null && phone.valid() && phone.whatsappLikely();
            results.save(new SearchResult(searchId, place.id(), cut(place.name(), 300),
                    cut(place.formattedAddress(), 500), cut(place.internationalPhoneNumber(), 40),
                    cut(place.websiteUri(), 2048), kind, cut(place.primaryType(), 80), rating(place.rating()),
                    place.userRatingCount(), cut(place.businessStatus(), 40), cut(place.googleMapsUri(), 2048),
                    LeadScore.score(kind, whatsapp, place.userRatingCount()),
                    cut(city.cityOf(place), 120), cut(region, 120),
                    openingHours(place.regularOpeningHours()), now, now.plus(RETENTION)));
            known.seen(place.id());
            saved++;
        }
        search.addOutside(outside);
        results.flush();
        search.progress(requestsOf(searchId), (int) results.countBySearchId(searchId));
        return saved;
    }

    /** Busca em grade: uma célula terminou (split = foi dividida em 4). */
    @Transactional
    public void cellDone(UUID searchId, boolean split) {
        searches.findById(searchId).ifPresent(search -> search.cellDone(split));
    }

    @Transactional
    public void finish(UUID searchId, Search.Status status, String error) {
        searches.findById(searchId).ifPresent(search -> search.finish(status, cut(error, 2000),
                requestsOf(searchId), (int) results.countBySearchId(searchId), clock.instant()));
    }

    /** Requisições feitas (com os retries): o que a trava de cota contou para esta busca. */
    private int requestsOf(UUID searchId) {
        return jdbc.sql("select count(*) from api_usage_log where search_id = :id and sku = 'TEXT_SEARCH_ENTERPRISE'")
                .param("id", searchId)
                .query(Integer.class)
                .single();
    }

    /**
     * Horário do Google → o formato do cadastro (sem fechar = aberto o dia todo). Quem abre 24 h e fecha um dia
     * vem num período só, de vários dias (segunda 00:00 a domingo 00:00): cada dia fica com o seu pedaço.
     */
    static Map<Weekday, List<TimeRange>> openingHours(PlacesResponse.OpeningHours hours) {
        if (hours == null || hours.periods() == null || hours.periods().isEmpty()) {
            return null;
        }
        Map<Weekday, List<TimeRange>> byDay = new EnumMap<>(Weekday.class);
        for (PlacesResponse.Period period : hours.periods()) {
            if (period.open() == null || period.open().day() == null) {
                continue;
            }
            if (period.close() == null) {
                // Aberto 24 h (o Google manda um período só, sem close): todos os dias.
                for (Weekday day : Weekday.values()) {
                    byDay.put(day, List.of(new TimeRange("00:00", "23:59")));
                }
                return byDay;
            }
            int firstDay = Math.floorMod(period.open().day(), 7);
            int lastDay = period.close().day() == null ? firstDay : Math.floorMod(period.close().day(), 7);
            int open = minuteOfDay(period.open());
            int close = minuteOfDay(period.close());
            int days = Math.floorMod(lastDay - firstDay, 7);
            if (days * MINUTES_OF_DAY + close - open < MINUTES_OF_DAY) {
                // Menos de um dia, mesmo virando a meia-noite. Abre e fecha no mesmo instante: não diz nada.
                if (open != close) {
                    add(byDay, firstDay, open, close);
                }
                continue;
            }
            for (int day = 0; day <= days; day++) {
                int from = day == 0 ? open : 0;
                int to = day == days ? close : MINUTES_OF_DAY - 1;
                if (from < to) {
                    add(byDay, firstDay + day, from, to);
                }
            }
        }
        return byDay.isEmpty() ? null : byDay;
    }

    private static void add(Map<Weekday, List<TimeRange>> byDay, int googleDay, int open, int close) {
        TimeRange range = new TimeRange(hhmm(open), hhmm(close));
        List<TimeRange> ranges = byDay.computeIfAbsent(BY_GOOGLE_DAY[googleDay % 7], d -> new ArrayList<>());
        if (ranges.size() < 4 && !ranges.contains(range)) {
            ranges.add(range);
        }
    }

    private static int minuteOfDay(PlacesResponse.Point point) {
        int hour = point.hour() == null ? 0 : Math.clamp(point.hour(), 0, 23);
        int minute = point.minute() == null ? 0 : Math.clamp(point.minute(), 0, 59);
        return hour * 60 + minute;
    }

    private static String hhmm(int minuteOfDay) {
        return "%02d:%02d".formatted(minuteOfDay / 60, minuteOfDay % 60);
    }

    private static BigDecimal rating(Double rating) {
        return rating == null ? null : BigDecimal.valueOf(rating).setScale(1, RoundingMode.HALF_UP);
    }

    static String cut(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
