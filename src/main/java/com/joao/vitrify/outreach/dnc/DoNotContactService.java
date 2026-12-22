package com.joao.vitrify.outreach.dnc;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.outreach.phone.PhoneInfo;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.shared.error.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DoNotContactService {

    private final DoNotContactRepository entries;
    private final PhoneNumbers phones;
    private final ClientRepository clients;

    DoNotContactService(DoNotContactRepository entries, PhoneNumbers phones, ClientRepository clients) {
        this.entries = entries;
        this.phones = phones;
        this.clients = clients;
    }

    /** true se o telefone OU o place_id está na lista. */
    @Transactional(readOnly = true)
    public boolean isBlocked(String phoneE164, String placeId) {
        return (phoneE164 != null && entries.existsByPhoneE164(phoneE164))
                || (placeId != null && entries.existsByPlaceId(placeId));
    }

    @Transactional(readOnly = true)
    public List<DoNotContact> list() {
        return entries.findAllByOrderByCreatedAtDesc();
    }

    /**
     * Adiciona telefone (normalizado para E.164 pelo país) e/ou place_id. Já existindo,
     * devolve o que existe — adicionar duas vezes não é erro.
     */
    @Transactional
    public List<DoNotContact> add(String rawPhone, String countryCode, String placeId, String reason) {
        String phoneE164 = null;
        if (rawPhone != null && !rawPhone.isBlank()) {
            PhoneInfo info = phones.inspect(rawPhone, countryCode == null ? "ZZ" : countryCode);
            if (!info.valid()) {
                throw ApiException.invalidFields(Map.of("phone",
                        "Telefone inválido. Inclua o DDD, ou o +DDI se for de outro país."));
            }
            phoneE164 = info.e164();
        }
        String place = placeId == null || placeId.isBlank() ? null : placeId.trim();
        if (phoneE164 == null && place == null) {
            throw ApiException.invalidFields(Map.of("phone", "Informe o telefone (ou o place_id)."));
        }
        String why = reason == null || reason.isBlank() ? null : reason.trim();
        List<DoNotContact> result = new ArrayList<>();
        if (phoneE164 != null) {
            String e164 = phoneE164;
            result.add(entries.findByPhoneE164(e164).orElseGet(() -> entries.save(new DoNotContact(e164, null, why))));
        }
        if (place != null) {
            result.add(entries.findByPlaceId(place).orElseGet(() -> entries.save(new DoNotContact(null, place, why))));
        }
        return result;
    }

    /** Atalho do cadastro: bloqueia o telefone e o place_id do cliente de uma vez. */
    @Transactional
    public List<DoNotContact> addClient(UUID clientId, String reason) {
        Client client = clients.findById(clientId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
        return add(client.getPhoneE164(), client.getCountryCode(), client.getPlaceId(), reason);
    }

    /** O resultado que bloqueou o cliente foi desfeito: saem o telefone e o place_id dele. */
    @Transactional
    public void removeClient(UUID clientId) {
        Client client = clients.findById(clientId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
        entries.findByPhoneE164(client.getPhoneE164()).ifPresent(entries::delete);
        if (client.getPlaceId() != null) {
            entries.findByPlaceId(client.getPlaceId()).ifPresent(entries::delete);
        }
    }

    @Transactional
    public void remove(UUID id) {
        DoNotContact entry = entries.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Registro não encontrado."));
        entries.delete(entry);
    }
}
