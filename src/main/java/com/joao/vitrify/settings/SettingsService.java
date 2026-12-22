package com.joao.vitrify.settings;

import com.joao.vitrify.shared.error.ApiException;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {

    /** Os tetos do .env: em Configurações dá para baixar deles, nunca passar. */
    public record HardLimits(int search, int geocoding, int details, int webSearch, int exa) {
    }

    private final AppSettingsRepository settings;
    private final HardLimits hardLimits;

    SettingsService(AppSettingsRepository settings,
                    @Value("${app.places.monthly-limit-enterprise:900}") int search,
                    @Value("${app.places.monthly-limit-essentials:9000}") int geocoding,
                    @Value("${app.places.monthly-limit-details:900}") int details,
                    @Value("${app.web-search.monthly-limit:900}") int webSearch,
                    @Value("${app.exa.monthly-limit:2000}") int exa) {
        this.settings = settings;
        this.hardLimits = new HardLimits(search, geocoding, details, webSearch, exa);
    }

    @Transactional(readOnly = true)
    public AppSettings get() {
        return load();
    }

    @Transactional
    public AppSettings update(SettingsController.SettingsRequest request) {
        AppSettings current = load();
        current.updateSender(blankToNull(request.senderName()), blankToNull(request.senderCompany()),
                blankToNull(request.signature()));
        current.updateSendLimits(request.dailySendCap(), request.minSendIntervalMinutes() * 60);
        if (request.hourlySendCap() != null) {
            current.updateHourlySendCap(request.hourlySendCap());
        }
        if (request.noResponseDays() != null) {
            current.updateNoResponseDays(request.noResponseDays());
        }
        if (request.firstContactMode() != null) {
            current.updateFirstContact(request.firstContactMode());
        }
        return current;
    }

    /** Janelas, geração, diversificação e freio da Fila do dia. 400 com o erro de cada campo. */
    @Transactional
    public AppSettings updateQueue(QueueSettingsRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        List<String> clientDays = days(request.clientWindow() == null ? null : request.clientWindow().days(),
                "clientWindow.days", errors);
        List<AppSettings.Slot> clientSlots = slots(request.clientWindow() == null ? null : request.clientWindow().slots(),
                "clientWindow.slots", errors);
        QueueSettingsRequest.Availability owner = request.ownerAvailability();
        String zone = owner == null || owner.timeZone() == null ? "" : owner.timeZone().trim();
        try {
            ZoneId.of(zone);
        } catch (DateTimeException e) {
            errors.put("ownerAvailability.timeZone", "Fuso inválido (use o nome IANA, ex.: America/Sao_Paulo).");
        }
        List<String> ownerDays = days(owner == null ? null : owner.days(), "ownerAvailability.days", errors);
        List<AppSettings.Slot> ownerSlots = slots(owner == null ? null : owner.slots(), "ownerAvailability.slots", errors);
        LocalTime generation = time(request.queueGenerationTime());
        if (generation == null) {
            errors.put("queueGenerationTime", "Use o formato HH:mm (ex.: 07:00).");
        }
        between(request.diversityMaxPct(), 1, 100, "diversityMaxPct", errors);
        between(request.brakeRefusalPct(), 0, 100, "brakeRefusalPct", errors); // 0 = recusa não conta no freio
        between(request.brakeBlockCount(), 1, 20, "brakeBlockCount", errors);
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Verifique os campos destacados.", errors);
        }
        AppSettings current = load();
        current.updateQueue(new AppSettings.ClientWindow(clientDays, clientSlots),
                new AppSettings.OwnerAvailability(zone, ownerDays, ownerSlots), generation,
                request.diversityMaxPct(), request.brakeRefusalPct(), request.brakeBlockCount());
        return current;
    }

    private static final List<String> WEEK = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
    static final int MAX_SLOTS = 4;

    /** Dias "MON"…"SUN", sem repetição, na ordem da semana. */
    private static List<String> days(List<String> days, String field, Map<String, String> errors) {
        if (days == null || days.isEmpty()) {
            errors.put(field, "Escolha pelo menos um dia.");
            return List.of();
        }
        List<String> normalized = days.stream().map(d -> d == null ? "" : d.trim().toUpperCase(Locale.ROOT)).toList();
        if (!WEEK.containsAll(normalized)) {
            errors.put(field, "Dia inválido (use MON, TUE, WED, THU, FRI, SAT, SUN).");
            return List.of();
        }
        return WEEK.stream().filter(normalized::contains).toList();
    }

    /** De 1 a 4 faixas "HH:mm"–"HH:mm", cada uma com início antes do fim, sem se sobrepor. */
    private static List<AppSettings.Slot> slots(List<AppSettings.Slot> slots, String field, Map<String, String> errors) {
        if (slots == null || slots.isEmpty()) {
            errors.put(field, "Inclua pelo menos uma faixa de horário.");
            return List.of();
        }
        if (slots.size() > MAX_SLOTS) {
            errors.put(field, "No máximo " + MAX_SLOTS + " faixas.");
            return List.of();
        }
        List<AppSettings.Slot> parsed = new ArrayList<>();
        for (AppSettings.Slot slot : slots) {
            LocalTime start = slot == null ? null : time(slot.start());
            LocalTime end = slot == null ? null : time(slot.end());
            if (start == null || end == null) {
                errors.put(field, "Use o formato HH:mm em todas as faixas.");
                return List.of();
            }
            if (!start.isBefore(end)) {
                errors.put(field, "Cada faixa precisa começar antes de terminar (" + slot.start() + "–" + slot.end() + ").");
                return List.of();
            }
            parsed.add(new AppSettings.Slot(HH_MM.format(start), HH_MM.format(end)));
        }
        parsed.sort(Comparator.comparing(AppSettings.Slot::start));
        for (int i = 1; i < parsed.size(); i++) {
            if (parsed.get(i).start().compareTo(parsed.get(i - 1).end()) < 0) {
                errors.put(field, "As faixas não podem se sobrepor.");
                return List.of();
            }
        }
        return List.copyOf(parsed);
    }

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private static LocalTime time(String value) {
        if (value == null || !value.trim().matches("\\d{2}:\\d{2}")) {
            return null;
        }
        try {
            return LocalTime.parse(value.trim(), HH_MM);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static void between(Integer value, int min, int max, String field, Map<String, String> errors) {
        if (value == null || value < min || value > max) {
            errors.put(field, "Entre " + min + " e " + max + ".");
        }
    }

    /**
     * Limites locais por mês, de 0 até o teto de cada um no .env: buscas no Google (Text Search) e,
     * opcionais (null = não muda), Geocoding, detalhes do lugar e verificação na web (Tavily e a Exa de reserva).
     */
    @Transactional
    public AppSettings updateMapsLimits(SettingsController.MapsLimitRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (request.mapsMonthlyLimitEnterprise() == null) {
            errors.put("mapsMonthlyLimitEnterprise", "Informe o limite.");
        }
        upTo(request.mapsMonthlyLimitEnterprise(), hardLimits.search(), "mapsMonthlyLimitEnterprise",
                "MAPS_MONTHLY_LIMIT_ENTERPRISE", errors);
        upTo(request.mapsMonthlyLimitEssentials(), hardLimits.geocoding(), "mapsMonthlyLimitEssentials",
                "MAPS_MONTHLY_LIMIT_ESSENTIALS", errors);
        upTo(request.mapsMonthlyLimitDetails(), hardLimits.details(), "mapsMonthlyLimitDetails",
                "MAPS_MONTHLY_LIMIT_DETAILS", errors);
        upTo(request.webSearchMonthlyLimit(), hardLimits.webSearch(), "webSearchMonthlyLimit",
                "WEB_SEARCH_MONTHLY_LIMIT", errors);
        upTo(request.exaMonthlyLimit(), hardLimits.exa(), "exaMonthlyLimit", "EXA_MONTHLY_LIMIT", errors);
        if (!errors.isEmpty()) {
            throw ApiException.invalidFields(errors);
        }
        AppSettings current = load();
        current.updateMapsLimit(request.mapsMonthlyLimitEnterprise());
        if (request.mapsMonthlyLimitEssentials() != null) {
            current.updateGeocodingLimit(request.mapsMonthlyLimitEssentials());
        }
        if (request.mapsMonthlyLimitDetails() != null) {
            current.updateDetailsLimit(request.mapsMonthlyLimitDetails());
        }
        if (request.webSearchMonthlyLimit() != null) {
            current.updateWebSearchLimit(request.webSearchMonthlyLimit());
        }
        if (request.exaMonthlyLimit() != null) {
            current.updateExaLimit(request.exaMonthlyLimit());
        }
        return current;
    }

    private static void upTo(Integer value, int hardLimit, String field, String env, Map<String, String> errors) {
        if (value != null && (value < 0 || value > hardLimit)) {
            errors.put(field, "Entre 0 e " + hardLimit + " (o teto vem de " + env + " no .env).");
        }
    }

    public HardLimits hardLimits() {
        return hardLimits;
    }

    private AppSettings load() {
        return settings.findById(AppSettings.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("app_settings sem a linha id = 1 (V1 não aplicada?)"));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
