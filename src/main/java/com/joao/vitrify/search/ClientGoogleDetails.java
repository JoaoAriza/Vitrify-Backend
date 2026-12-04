package com.joao.vitrify.search;

import com.joao.vitrify.client.Amenity;
import com.joao.vitrify.client.ClientDtos.ClientResponse;
import com.joao.vitrify.client.ClientService;
import com.joao.vitrify.client.GoogleFacts;
import com.joao.vitrify.search.places.PlaceDetails;
import com.joao.vitrify.search.places.PlacesClient;
import com.joao.vitrify.shared.error.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/clients/{id}/google-details — "Buscar no Google" do cadastro: consulta de novo as
 * comodidades e a nota do lugar (1 consulta de detalhes, com a trava dela), para quem foi importado
 * sem elas ou há muito tempo.
 *
 * <p>A nota e o link do Maps são gravados na hora (não se editam no cadastro). As comodidades só
 * voltam: a tela marca no formulário e quem salva sou eu, para não apagar as que marquei à mão.
 */
@RestController
class ClientGoogleDetails {

    record Response(ClientResponse client, List<Amenity> amenities) {
    }

    private final ClientService clients;
    private final PlacesClient places;

    ClientGoogleDetails(ClientService clients, PlacesClient places) {
        this.clients = clients;
        this.places = places;
    }

    @PostMapping("/api/clients/{id}/google-details")
    Response refresh(@PathVariable UUID id) {
        ClientResponse client = clients.get(id);
        if (client.placeId() == null) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Este cliente foi cadastrado à mão: não há lugar do Google para consultar.");
        }
        if (!places.isConfigured()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "A chave do Google não está configurada: preencha GOOGLE_MAPS_API_KEY no .env do backend e reinicie.");
        }
        PlaceDetails details = fetch(client.placeId());
        Amenity.Family family = Amenity.Family.of(client.category());
        return new Response(clients.refreshGoogle(id, facts(details)),
                details.amenities().stream().filter(a -> a.appliesTo(family)).toList());
    }

    private PlaceDetails fetch(String placeId) {
        try {
            return places.details(placeId, null);
        } catch (PlacesClient.PlacesException e) {
            if (e.status() == 404) {
                throw new ApiException(HttpStatus.CONFLICT,
                        "O Google não acha mais este lugar (pode ter fechado ou mudado de cadastro).");
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    private static GoogleFacts facts(PlaceDetails details) {
        return new GoogleFacts(
                details.rating() == null ? null
                        : BigDecimal.valueOf(details.rating()).setScale(1, RoundingMode.HALF_UP),
                details.userRatingCount(), SearchWriter.cut(details.googleMapsUri(), 2048));
    }
}
