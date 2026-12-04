package com.joao.vitrify.shared.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RegionTimeZonesTest {

    @ParameterizedTest
    @CsvSource({
            "QLD, Australia/Brisbane", "queensland, Australia/Brisbane",
            "WA, Australia/Perth", "Western Australia, Australia/Perth",
            "SA, Australia/Adelaide", "South Australia, Australia/Adelaide",
            "NT, Australia/Darwin", "Northern Territory, Australia/Darwin",
            "VIC, Australia/Melbourne", "Victoria, Australia/Melbourne",
            "TAS, Australia/Hobart", "Tasmania, Australia/Hobart",
            "NSW, Australia/Sydney", "' new  south wales ', Australia/Sydney",
            "ACT, Australia/Sydney", "Australian Capital Territory, Australia/Sydney"})
    void naAustraliaOEstadoDizOFuso(String region, String zone) {
        assertThat(RegionTimeZones.find("AU", region)).contains(zone);
        assertThat(ZoneId.of(zone)).isNotNull();
    }

    @Test
    void semEstadoConhecidoNaoChuta() {
        assertThat(RegionTimeZones.find("AU", null)).isEmpty();
        assertThat(RegionTimeZones.find("AU", "Brisbane")).isEmpty();
        // "SA" e "VIC" existem em outros países.
        assertThat(RegionTimeZones.find("BR", "SA")).isEmpty();
        assertThat(RegionTimeZones.find(null, "QLD")).isEmpty();
    }
}
