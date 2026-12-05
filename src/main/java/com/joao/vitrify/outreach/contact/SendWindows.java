package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.settings.AppSettings.Slot;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Quando dá para mandar o primeiro contato (HANDOFF §4.9): a janela do cliente (no fuso DELE)
 * cruzada com a minha disponibilidade (dias e faixas no MEU fuso). A janela do cliente é o
 * horário de funcionamento do cadastro, quando há, porque é quando ele está lá para ver; sem
 * horário, a janela padrão das Configurações. Tudo vira intervalos absolutos (Instant) antes de
 * cruzar — horário de verão de um lado ou do outro entra sozinho pelo ZoneId.
 */
public final class SendWindows {

    /** Intervalo [start, end) em que as duas janelas estão abertas. */
    public record Interval(Instant start, Instant end) {

        boolean contains(Instant instant) {
            return !instant.isBefore(start) && instant.isBefore(end);
        }
    }

    /** Uma faixa do dia; end antes de start (ou 00:00) = vira a meia-noite. */
    private record Range(LocalTime start, LocalTime end) {
    }

    private record Schedule(ZoneId zone, Map<DayOfWeek, List<Range>> ranges) {
    }

    private final Schedule client;
    private final Schedule owner;
    private final boolean openingHours;

    private SendWindows(Schedule client, Schedule owner, boolean openingHours) {
        this.client = client;
        this.owner = owner;
        this.openingHours = openingHours;
    }

    /** Com a janela padrão do cliente (cliente sem horário de funcionamento). */
    public static SendWindows of(AppSettings settings, ZoneId clientZone) {
        return of(settings, clientZone, null);
    }

    /**
     * @param openingHours o horário de funcionamento do cadastro; null ou sem nenhuma faixa = a
     *                     janela padrão das Configurações
     */
    public static SendWindows of(AppSettings settings, ZoneId clientZone, Map<Weekday, List<TimeRange>> openingHours) {
        AppSettings.OwnerAvailability availability = settings.getOwnerAvailability();
        Schedule owner = new Schedule(settings.ownerZone(), weekly(availability.days(), availability.slots()));
        if (hasOpeningHours(openingHours)) {
            return new SendWindows(new Schedule(clientZone, opening(openingHours)), owner, true);
        }
        AppSettings.ClientWindow window = settings.getClientWindow();
        return new SendWindows(new Schedule(clientZone, weekly(window.days(), window.slots())), owner, false);
    }

    /** Algum dia com horário. Com horário, um dia sem nenhuma faixa é dia fechado. */
    public static boolean hasOpeningHours(Map<Weekday, List<TimeRange>> openingHours) {
        return openingHours != null && openingHours.values().stream().anyMatch(r -> r != null && !r.isEmpty());
    }

    /** A janela do cliente veio do horário de funcionamento (e não da janela padrão). */
    public boolean fromOpeningHours() {
        return openingHours;
    }

    /** Os trechos em que as duas janelas estão abertas entre from e to, em ordem. */
    public List<Interval> between(Instant from, Instant to) {
        List<Interval> a = intervals(client, from, to);
        List<Interval> b = intervals(owner, from, to);
        List<Interval> both = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < a.size() && j < b.size()) {
            Instant start = max(a.get(i).start(), b.get(j).start());
            Instant end = min(a.get(i).end(), b.get(j).end());
            if (start.isBefore(end)) {
                both.add(new Interval(max(start, from), min(end, to)));
            }
            if (a.get(i).end().isBefore(b.get(j).end())) {
                i++;
            } else {
                j++;
            }
        }
        both.removeIf(interval -> !interval.start().isBefore(interval.end()));
        return both;
    }

    /** O trecho aberto agora, se houver — o end é quando a janela fecha. */
    public Optional<Interval> openAt(Instant now) {
        return between(now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(1))).stream()
                .filter(interval -> interval.contains(now))
                .findFirst();
    }

    /** O próximo trecho aberto (ou o atual) dentro do horizonte. */
    public Optional<Interval> next(Instant now, Duration horizon) {
        return between(now, now.plus(horizon)).stream().findFirst();
    }

    private static List<Interval> intervals(Schedule schedule, Instant from, Instant to) {
        List<Interval> result = new ArrayList<>();
        LocalDate first = from.atZone(schedule.zone()).toLocalDate().minusDays(1);
        LocalDate last = to.atZone(schedule.zone()).toLocalDate().plusDays(1);
        for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
            for (Range range : schedule.ranges().getOrDefault(date.getDayOfWeek(), List.of())) {
                Instant start = date.atTime(range.start()).atZone(schedule.zone()).toInstant();
                LocalDate endDate = range.end().isAfter(range.start()) ? date : date.plusDays(1);
                Instant end = endDate.atTime(range.end()).atZone(schedule.zone()).toInstant();
                if (start.isBefore(end) && end.isAfter(from) && start.isBefore(to)) {
                    result.add(new Interval(start, end));
                }
            }
        }
        result.sort((x, y) -> x.start().compareTo(y.start()));
        return merge(result);
    }

    /** Faixas que se encostam ou se sobrepõem viram uma só (configuração com faixas repetidas). */
    private static List<Interval> merge(List<Interval> sorted) {
        List<Interval> merged = new ArrayList<>();
        for (Interval interval : sorted) {
            if (!merged.isEmpty() && !interval.start().isAfter(merged.getLast().end())) {
                Interval previous = merged.removeLast();
                merged.add(new Interval(previous.start(), max(previous.end(), interval.end())));
            } else {
                merged.add(interval);
            }
        }
        return merged;
    }

    /** As mesmas faixas em todos os dias marcados (nas Configurações a faixa começa antes de terminar). */
    private static Map<DayOfWeek, List<Range>> weekly(List<String> days, List<Slot> slots) {
        List<Range> ranges = slots.stream()
                .map(slot -> new Range(LocalTime.parse(slot.start()), LocalTime.parse(slot.end())))
                .filter(range -> range.start().isBefore(range.end()))
                .toList();
        Map<DayOfWeek, List<Range>> weekly = new EnumMap<>(DayOfWeek.class);
        days(days).forEach(day -> weekly.put(day, ranges));
        return weekly;
    }

    /** Cada dia com as suas faixas; a que fecha às 02:00 continua aberta depois da meia-noite. */
    private static Map<DayOfWeek, List<Range>> opening(Map<Weekday, List<TimeRange>> openingHours) {
        Map<DayOfWeek, List<Range>> opening = new EnumMap<>(DayOfWeek.class);
        openingHours.forEach((day, ranges) -> {
            if (day != null && ranges != null) {
                opening.put(day.toDayOfWeek(), ranges.stream()
                        .map(r -> new Range(LocalTime.parse(r.open()), LocalTime.parse(r.close())))
                        .filter(range -> !range.start().equals(range.end()))
                        .toList());
            }
        });
        return opening;
    }

    /** "MON", "TUE"… (como no jsonb das configurações). */
    static Set<DayOfWeek> days(List<String> codes) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String code : codes) {
            days.add(day(code));
        }
        return days;
    }

    public static DayOfWeek day(String code) {
        String upper = code.trim().toUpperCase(Locale.ROOT);
        for (DayOfWeek day : DayOfWeek.values()) {
            if (day.name().startsWith(upper) && upper.length() >= 3) {
                return day;
            }
        }
        throw new IllegalArgumentException("Dia da semana inválido: " + code);
    }

    private static Instant max(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    private static Instant min(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }
}
