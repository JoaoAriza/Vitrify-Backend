package com.joao.vitrify.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.client.Amenity.Family;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

/** Comodidades por tipo de negócio: o que é comum fica para todos, o resto só onde faz sentido. */
class AmenityTest {

    @ParameterizedTest
    @CsvSource({
        "Padaria, FOOD", "Pizzaria, FOOD", "Loja de roupas, RETAIL", "Boutique Maria, RETAIL", "Floricultura, RETAIL",
        "Barbearia, BEAUTY", "Manicure, BEAUTY", "Dentista, HEALTH", "Academia, FITNESS", "Pet shop, PET",
        "Clínica veterinária, PET", "Oficina mecânica, AUTO", "Lava-rápido, AUTO", "Imobiliária, OFFICE",
        "Advocacia, OFFICE", "Eletricista, HOME_SERVICES", "Encanador, HOME_SERVICES", "Ótica, OTHER"})
    void categoriaViraTipoDeNegocio(String category, Family family) {
        assertThat(Family.of(category)).isEqualTo(family);
    }

    @Test
    void lojaDeRoupasNaoTemCardapioMasTemProvadorEOComum() {
        assertThat(Amenity.forFamily(Family.RETAIL))
                .contains(Amenity.FITTING_ROOM, Amenity.EXCHANGES, Amenity.IN_STORE_PICKUP, Amenity.DELIVERY,
                        Amenity.PIX, Amenity.INSTALLMENTS, Amenity.WIFI, Amenity.WHEELCHAIR_ENTRANCE,
                        Amenity.FREE_PARKING)
                .doesNotContain(Amenity.DINE_IN, Amenity.BREAKFAST, Amenity.COFFEE, Amenity.LIVE_MUSIC)
                .noneMatch(a -> a.group() == Amenity.Group.MENU);
    }

    @Test
    void comidaTemOCardapioDoGoogleENaoOProvador() {
        assertThat(Amenity.forFamily(Family.FOOD))
                .contains(Amenity.DINE_IN, Amenity.TAKEOUT, Amenity.BREAKFAST, Amenity.KIDS_MENU, Amenity.PIX)
                .doesNotContain(Amenity.FITTING_ROOM, Amenity.APPOINTMENTS, Amenity.INSTALLMENTS);
    }

    @Test
    void acessibilidadePagamentoEEstacionamentoValemParaTodos() {
        for (Family family : Family.values()) {
            assertThat(Amenity.forFamily(family)).as(family.name())
                    .contains(Amenity.WHEELCHAIR_ENTRANCE, Amenity.CREDIT_CARD, Amenity.PIX, Amenity.FREE_PARKING,
                            Amenity.RESTROOM, Amenity.WIFI, Amenity.AIR_CONDITIONING);
        }
    }
}
