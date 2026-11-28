package com.joao.vitrify.search;

import java.util.List;
import java.util.Optional;

/**
 * Lista curada de tipos (label → tipo do Places (New)), HANDOFF §4.2. Conferida contra a
 * "Table A" de tipos do Places (New) em 28/11/2026: todos aceitos como includedType.
 * Texto livre também vale — aí a busca vai sem includedType.
 */
public final class PlaceTypes {

    public record PlaceType(String label, String type) {
    }

    public static final List<PlaceType> CURATED = List.of(
            new PlaceType("Restaurante", "restaurant"),
            new PlaceType("Pizzaria", "pizza_restaurant"),
            new PlaceType("Hamburgueria", "hamburger_restaurant"),
            new PlaceType("Padaria", "bakery"),
            new PlaceType("Cafeteria", "cafe"),
            new PlaceType("Sorveteria", "ice_cream_shop"),
            new PlaceType("Barbearia", "barber_shop"),
            new PlaceType("Salão de beleza", "beauty_salon"),
            new PlaceType("Cabeleireiro", "hair_salon"),
            new PlaceType("Manicure", "nail_salon"),
            new PlaceType("Academia", "gym"),
            new PlaceType("Dentista", "dentist"),
            new PlaceType("Clínica veterinária", "veterinary_care"),
            new PlaceType("Pet shop", "pet_store"),
            new PlaceType("Oficina mecânica", "car_repair"),
            new PlaceType("Lava-rápido", "car_wash"),
            new PlaceType("Floricultura", "florist"),
            new PlaceType("Loja de roupas", "clothing_store"),
            new PlaceType("Imobiliária", "real_estate_agency"),
            new PlaceType("Contabilidade", "accounting"),
            new PlaceType("Advocacia", "lawyer"),
            new PlaceType("Eletricista", "electrician"),
            new PlaceType("Encanador", "plumber"));

    private PlaceTypes() {
    }

    public static Optional<PlaceType> byType(String type) {
        return CURATED.stream().filter(t -> t.type().equals(type)).findFirst();
    }
}
