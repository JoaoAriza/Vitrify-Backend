package com.joao.vitrify.outreach.dnc;

import com.joao.vitrify.outreach.phone.PhoneNumbers;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class DoNotContactController {

    record AddRequest(String phone, String countryCode, String placeId, String reason) {
    }

    record ClientRequest(String reason) {
    }

    record EntryResponse(UUID id, String phoneE164, String phoneInternational, String placeId, String reason,
                         Instant createdAt) {
    }

    private final DoNotContactService service;
    private final PhoneNumbers phones;

    DoNotContactController(DoNotContactService service, PhoneNumbers phones) {
        this.service = service;
        this.phones = phones;
    }

    @GetMapping("/api/do-not-contact")
    List<EntryResponse> list() {
        return service.list().stream().map(this::toResponse).toList();
    }

    @PostMapping("/api/do-not-contact")
    @ResponseStatus(HttpStatus.CREATED)
    List<EntryResponse> add(@RequestBody AddRequest request) {
        return service.add(request.phone(), request.countryCode(), request.placeId(), request.reason()).stream()
                .map(this::toResponse).toList();
    }

    /** "Não contatar" a partir do cadastro: telefone + place_id do cliente. */
    @PostMapping("/api/clients/{clientId}/do-not-contact")
    @ResponseStatus(HttpStatus.CREATED)
    List<EntryResponse> addClient(@PathVariable UUID clientId, @RequestBody(required = false) ClientRequest request) {
        return service.addClient(clientId, request == null ? null : request.reason()).stream()
                .map(this::toResponse).toList();
    }

    @DeleteMapping("/api/do-not-contact/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID id) {
        service.remove(id);
    }

    private EntryResponse toResponse(DoNotContact e) {
        return new EntryResponse(e.getId(), e.getPhoneE164(),
                e.getPhoneE164() == null ? null : phones.formatInternational(e.getPhoneE164()),
                e.getPlaceId(), e.getReason(), e.getCreatedAt());
    }
}
