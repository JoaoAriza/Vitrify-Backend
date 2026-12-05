package com.joao.vitrify.outreach.contact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.settings.AppSettings;
import com.joao.vitrify.settings.AppSettings.Slot;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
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

    // ── Horário de funcionamento do cadastro ──────────────────────────────────

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final Instant WEDNESDAY = Instant.parse("2026-12-02T03:00:00Z"); // 00:00 em SP

    /** Como a do dono hoje: seg–sex, o dia inteiro. */
    private static AppSettings anyTimeOnWeekdays() {
        AppSettings settings = defaults();
        when(settings.getOwnerAvailability()).thenReturn(new AppSettings.OwnerAvailability("America/Sao_Paulo",
                WEEKDAYS, List.of(new Slot("00:00", "23:59"))));
        return settings;
    }

    private static TimeRange range(String open, String close) {
        return new TimeRange(open, close);
    }

    @Test
    void comHorarioDeFuncionamentoAJanelaEOHorarioDoClienteENaoAPadrao() {
        SendWindows windows = SendWindows.of(defaults(), SAO_PAULO,
                Map.of(Weekday.WED, List.of(range("10:00", "12:00"), range("13:00", "18:00"))));

        assertThat(windows.fromOpeningHours()).isTrue();
        // A pausa do almoço fica de fora; a janela padrão (09:00–11:30 e 14:00–17:30) não conta.
        assertThat(windows.between(WEDNESDAY, WEDNESDAY.plus(Duration.ofDays(1)))).containsExactly(
                new SendWindows.Interval(Instant.parse("2026-12-02T13:00:00Z"), Instant.parse("2026-12-02T15:00:00Z")),
                new SendWindows.Interval(Instant.parse("2026-12-02T16:00:00Z"), Instant.parse("2026-12-02T21:00:00Z")));
    }

    @Test
    void diaSemHorarioEDiaFechado() {
        SendWindows windows = SendWindows.of(defaults(), SAO_PAULO, Map.of(Weekday.MON, List.of(range("09:00", "18:00"))));

        assertThat(windows.between(WEDNESDAY, WEDNESDAY.plus(Duration.ofDays(1)))).isEmpty();
        assertThat(windows.next(WEDNESDAY, Duration.ofDays(8))).map(SendWindows.Interval::start)
                .contains(Instant.parse("2026-12-07T12:00:00Z"));
    }

    @Test
    void semNenhumaFaixaValeAJanelaPadrao() {
        List<SendWindows.Interval> padrao = windows("America/Sao_Paulo")
                .between(WEDNESDAY, WEDNESDAY.plus(Duration.ofDays(1)));

        for (Map<Weekday, List<TimeRange>> none : List.of(Map.<Weekday, List<TimeRange>>of(),
                Map.of(Weekday.MON, List.<TimeRange>of()))) {
            SendWindows windows = SendWindows.of(defaults(), SAO_PAULO, none);
            assertThat(windows.fromOpeningHours()).isFalse();
            assertThat(windows.between(WEDNESDAY, WEDNESDAY.plus(Duration.ofDays(1)))).isEqualTo(padrao);
        }
        assertThat(SendWindows.of(defaults(), SAO_PAULO, null).fromOpeningHours()).isFalse();
    }

    @Test
    void horarioQueViraAMeiaNoiteContinuaAbertoDepoisDela() {
        SendWindows windows = SendWindows.of(anyTimeOnWeekdays(), SAO_PAULO,
                Map.of(Weekday.WED, List.of(range("18:00", "02:00"))));
        Instant thursday1am = Instant.parse("2026-12-03T04:00:00Z");

        assertThat(windows.openAt(thursday1am)).map(SendWindows.Interval::end)
                .contains(Instant.parse("2026-12-03T05:00:00Z"));
        assertThat(windows.openAt(Instant.parse("2026-12-03T06:00:00Z"))).isEmpty();
    }

    @Test
    void barbeariaDeBrisbaneAbreNaMinhaNoite() {
        // O caso real: aberta de 09:00 às 17:00 lá é das 20:00 às 04:00 em São Paulo.
        Instant monday = Instant.parse("2026-11-30T03:00:00Z");
        SendWindows windows = SendWindows.of(anyTimeOnWeekdays(), ZoneId.of("Australia/Brisbane"),
                Map.of(Weekday.TUE, List.of(range("09:00", "17:00"))));

        assertThat(windows.between(monday, monday.plus(Duration.ofDays(2)))).containsExactly(
                new SendWindows.Interval(Instant.parse("2026-11-30T23:00:00Z"), Instant.parse("2026-12-01T02:59:00Z")),
                new SendWindows.Interval(Instant.parse("2026-12-01T03:00:00Z"), Instant.parse("2026-12-01T07:00:00Z")));
    }

    @Test
    void diaDaSemanaAceitaOCodigoDoJsonb() {
        assertThat(SendWindows.day("mon")).isEqualTo(java.time.DayOfWeek.MONDAY);
        assertThat(SendWindows.day("SUN")).isEqualTo(java.time.DayOfWeek.SUNDAY);
    }
}
