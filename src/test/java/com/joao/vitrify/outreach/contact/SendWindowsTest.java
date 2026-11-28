package com.joao.vitrify.outreach.contact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.settings.AppSettings.Slot;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Janela do cliente (fuso dele) × minha disponibilidade (meu fuso) — HANDOFF §4.9. */
class SendWindowsTest {

    private static final List<String> WEEKDAYS = List.of("MON", "TUE", "WED", "THU", "FRI");

    private static AppSettings defaults() {
        AppSettings settings = mock(AppSettings.class);
        when(settings.getClientWindow()).thenReturn(new AppSettings.ClientWindow(WEEKDAYS,
                List.of(new Slot("09:00", "11:30"), new Slot("14:00", "17:30"))));
        when(settings.getOwnerAvailability()).thenReturn(new AppSettings.OwnerAvailability("America/Sao_Paulo",
                WEEKDAYS, List.of(new Slot("08:00", "19:00"))));
        when(settings.ownerZone()).thenReturn(ZoneId.of("America/Sao_Paulo"));
        return settings;
    }

    private static SendWindows windows(String clientZone) {
        return SendWindows.of(defaults(), ZoneId.of(clientZone));
    }

    @Test
    void clienteNoMeuFusoAbreNasDuasFaixasDoDiaUtil() {
        Instant wednesday = Instant.parse("2026-12-02T03:00:00Z"); // 00:00 em SP

        List<SendWindows.Interval> day = windows("America/Sao_Paulo").between(wednesday, wednesday.plus(Duration.ofDays(1)));

        assertThat(day).containsExactly(
                new SendWindows.Interval(Instant.parse("2026-12-02T12:00:00Z"), Instant.parse("2026-12-02T14:30:00Z")),
                new SendWindows.Interval(Instant.parse("2026-12-02T17:00:00Z"), Instant.parse("2026-12-02T20:30:00Z")));
    }

    @Test
    void portugalCruzaComOMeuHorarioDeManhaCedoEDeTarde() {
        Instant wednesday = Instant.parse("2026-12-02T03:00:00Z");

        List<SendWindows.Interval> day = windows("Europe/Lisbon").between(wednesday, wednesday.plus(Duration.ofDays(1)));

        // 09:00–11:30 em Lisboa só cruza a partir das 08:00 em SP (11:00Z); 14:00–17:30 inteiro.
        assertThat(day).containsExactly(
                new SendWindows.Interval(Instant.parse("2026-12-02T11:00:00Z"), Instant.parse("2026-12-02T11:30:00Z")),
                new SendWindows.Interval(Instant.parse("2026-12-02T14:00:00Z"), Instant.parse("2026-12-02T17:30:00Z")));
    }

    @Test
    void japaoNaoCruzaComOMeuHorario() {
        Instant monday = Instant.parse("2026-11-30T03:00:00Z");

        assertThat(windows("Asia/Tokyo").between(monday, monday.plus(Duration.ofDays(5)))).isEmpty();
    }

    @Test
    void abertaAgoraDizQuandoFechaEFechadaDizQuandoAbre() {
        SendWindows br = windows("America/Sao_Paulo");
        Instant tenAm = Instant.parse("2026-12-02T13:00:00Z");
        Instant noon = Instant.parse("2026-12-02T15:00:00Z");
        Instant friday18h = Instant.parse("2026-12-04T21:00:00Z");

        assertThat(br.openAt(tenAm)).map(SendWindows.Interval::end).contains(Instant.parse("2026-12-02T14:30:00Z"));
        assertThat(br.openAt(noon)).isEmpty();
        assertThat(br.next(noon, Duration.ofDays(8))).map(SendWindows.Interval::start)
                .contains(Instant.parse("2026-12-02T17:00:00Z"));
        // Sexta 18h: o próximo é segunda 09:00 (fim de semana não é dia útil).
        assertThat(br.next(friday18h, Duration.ofDays(8))).map(SendWindows.Interval::start)
                .contains(Instant.parse("2026-12-07T12:00:00Z"));
    }

    @Test
    void diaDaSemanaAceitaOCodigoDoJsonb() {
        assertThat(SendWindows.day("mon")).isEqualTo(java.time.DayOfWeek.MONDAY);
        assertThat(SendWindows.day("SUN")).isEqualTo(java.time.DayOfWeek.SUNDAY);
    }
}
