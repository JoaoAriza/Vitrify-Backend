package com.joao.vitrify.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.client.TimeRange;
import com.joao.vitrify.client.Weekday;
import com.joao.vitrify.search.places.PlacesResponse.OpeningHours;
import com.joao.vitrify.search.places.PlacesResponse.Period;
import com.joao.vitrify.search.places.PlacesResponse.Point;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Do horário do Google para o do cadastro (sem subir o Spring). Dia do Google: 0 = domingo … 6 = sábado. */
class GoogleHoursTest {

    /** Cada período é "dia hora:minuto-dia hora:minuto"; sem o segundo lado = sem close. */
    @ParameterizedTest(name = "{0}")
    @CsvSource(nullValues = "null", value = {
        // o comum
        "'1 09:00-1 18:00',                 'MON 09:00-18:00'",
        "'1 09:00-1 12:00;1 14:00-1 18:00', 'MON 09:00-12:00,14:00-18:00'",
        // vira a meia-noite, mas não chega a um dia: fica no dia em que abre
        "'5 18:00-6 02:00',                 'FRI 18:00-02:00'",
        "'6 10:00-0 00:00',                 'SAT 10:00-00:00'",
        // 24 horas todos os dias: o Google manda um período só, sem close
        "'0 00:00',                         'MON 00:00-23:59 TUE 00:00-23:59 WED 00:00-23:59 THU 00:00-23:59 FRI 00:00-23:59 SAT 00:00-23:59 SUN 00:00-23:59'",
        // 24 horas de segunda a sábado: também um período só, e fecha na mesma hora em que abre
        "'1 00:00-0 00:00',                 'MON 00:00-23:59 TUE 00:00-23:59 WED 00:00-23:59 THU 00:00-23:59 FRI 00:00-23:59 SAT 00:00-23:59'",
        // atravessa o fim da semana (fecha na quarta)
        "'4 00:00-3 00:00',                 'MON 00:00-23:59 TUE 00:00-23:59 THU 00:00-23:59 FRI 00:00-23:59 SAT 00:00-23:59 SUN 00:00-23:59'",
        // 24 horas num dia só, com horário comum nos outros
        "'1 09:00-1 18:00;6 00:00-0 00:00', 'MON 09:00-18:00 SAT 00:00-23:59'",
        // dias seguidos que não começam nem acabam à meia-noite
        "'1 08:00-3 20:00',                 'MON 08:00-23:59 TUE 00:00-23:59 WED 00:00-20:00'",
        "'1 08:00-2 08:00',                 'MON 08:00-23:59 TUE 00:00-08:00'",
        // abre e fecha no mesmo instante: não dá para saber o que é
        "'1 09:00-1 09:00',                 null",
    })
    void cadaPeriodoCaiNoDiaCerto(String periods, String expected) {
        assertThat(text(SearchWriter.openingHours(new OpeningHours(
                Arrays.stream(periods.split(";")).map(GoogleHoursTest::period).toList())))).isEqualTo(expected);
    }

    @Test
    void semPeriodosNaoTemHorario() {
        assertThat(SearchWriter.openingHours(null)).isNull();
        assertThat(SearchWriter.openingHours(new OpeningHours(null))).isNull();
        assertThat(SearchWriter.openingHours(new OpeningHours(List.of()))).isNull();
    }

    /** O Google pode omitir a hora ou o minuto que é zero. */
    @Test
    void horaOmitidaEMeiaNoite() {
        Period week = new Period(new Point(1, null, null), new Point(0, null, null));

        assertThat(SearchWriter.openingHours(new OpeningHours(List.of(week))))
                .hasSize(6).doesNotContainKey(Weekday.SUN)
                .containsEntry(Weekday.SAT, List.of(new TimeRange("00:00", "23:59")));
    }

    private static Period period(String text) {
        String[] sides = text.split("-");
        return new Period(point(sides[0]), sides.length == 1 ? null : point(sides[1]));
    }

    private static Point point(String text) {
        String[] parts = text.split("[ :]");
        return new Point(Integer.valueOf(parts[0]), Integer.valueOf(parts[1]), Integer.valueOf(parts[2]));
    }

    private static String text(Map<Weekday, List<TimeRange>> hours) {
        return hours == null ? null : hours.entrySet().stream()
                .map(day -> day.getKey() + " " + day.getValue().stream()
                        .map(range -> range.open() + "-" + range.close()).collect(Collectors.joining(",")))
                .collect(Collectors.joining(" "));
    }
}
