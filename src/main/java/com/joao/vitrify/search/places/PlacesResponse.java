package com.joao.vitrify.search.places;

import java.util.List;

/**
 * A resposta do Text Search (New), só com os campos do field mask. Tudo pode vir ausente: o
 * Google omite o que o lugar não tem (sem site, sem telefone, sem avaliações).
 */
public record PlacesResponse(List<Place> places, String nextPageToken) {

    public record Place(
            String id,
            LocalizedText displayName,
            String formattedAddress,
            List<AddressComponent> addressComponents,
            String primaryType,
            String businessStatus,
            String internationalPhoneNumber,
            String websiteUri,
            Double rating,
            Integer userRatingCount,
            OpeningHours regularOpeningHours,
            String googleMapsUri) {

        public String name() {
            return displayName == null ? null : displayName.text();
        }

        /** Primeiro componente do endereço com o tipo pedido (ex.: "locality"). */
        public String component(String type, boolean shortText) {
            if (addressComponents == null) {
                return null;
            }
            return addressComponents.stream()
                    .filter(c -> c.types() != null && c.types().contains(type))
                    .map(c -> shortText ? c.shortText() : c.longText())
                    .findFirst()
                    .orElse(null);
        }
    }

    public record LocalizedText(String text, String languageCode) {
    }

    public record AddressComponent(String longText, String shortText, List<String> types) {
    }

    public record OpeningHours(List<Period> periods) {
    }

    /** day: 0 = domingo … 6 = sábado (como no Google). Sem close = aberto 24 h. */
    public record Period(Point open, Point close) {
    }

    public record Point(Integer day, Integer hour, Integer minute) {
    }
}
