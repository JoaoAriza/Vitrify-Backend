package com.joao.vitrify.outreach.contact;

import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.settings.AppSettings.Slot;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Quando dá para mandar o primeiro contato (HANDOFF §4.9): a janela do cliente (dias e faixas
 * no fuso DELE) cruzada com a minha disponibilidade (dias e faixas no MEU fuso). Tudo vira
 * intervalos absolutos (Instant) antes de cruzar — horário de verão de um lado ou do outro
 * entra sozinho pelo ZoneId.
 */
public final class SendWindows {

    /** Intervalo [start, end) em que as duas janelas estão abertas. */
    public record Interval(Instant start, Instant end) {

        boolean contains(Instant instant) {
            return !instant.isBefore(start) && instant.isBefore(end);
        }
    }

    private record Schedule(ZoneId zone, Set<DayOfWeek> days, List<Slot> slots) {
    }

    private final Schedule client;
    private final Schedule owner;

    private SendWindows(Schedule client, Schedule owner) {
        this.client = client;
        this.owner = owner;
    }

    public static SendWindows of(AppSettings settings, ZoneId clientZone) {
        AppSettings.ClientWindow window = settings.getClientWindow();
        AppSettings.OwnerAvailability availability = settings.getOwnerAvailability();
        return new SendWindows(
                new Schedule(clientZone, days(window.days()), window.slots()),
                new Schedule(settings.ownerZone(), days(availability.days()), availability.slots()));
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
            if (!schedule.days().contains(date.getDayOfWeek())) {
                continue;
            }
            for (Slot slot : schedule.slots()) {
                Instant start = date.atTime(LocalTime.parse(slot.start())).atZone(schedule.zone()).toInstant();
                Instant end = date.atTime(LocalTime.parse(slot.end())).atZone(schedule.zone()).toInstant();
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
