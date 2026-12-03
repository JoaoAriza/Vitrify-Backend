package com.joao.vitrify.client.photo;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.shared.error.ApiException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Foto opcional do cliente (HANDOFF §4.3). Nunca usar foto do Google Places (regra 7). */
@Service
public class ClientPhotoService {

    private final ClientRepository clients;
    private final PhotoProcessor processor;
    private final PhotoFiles files;

    ClientPhotoService(ClientRepository clients, PhotoProcessor processor, PhotoFiles files) {
        this.clients = clients;
        this.processor = processor;
        this.files = files;
    }

    @Transactional
    public void upload(UUID clientId, byte[] original) {
        PhotoProcessor.Processed processed = processor.process(original);
        // Travado: a pasta dele não muda de nome enquanto a foto é gravada.
        Client client = clients.findByIdForUpdate(clientId).orElseThrow(ClientPhotoService::notFound);
        String previous = client.replacePhoto(files.save(client.getFolder(), processed.jpeg()));
        files.deleteAfterCommit(previous);
    }

    @Transactional
    public void remove(UUID clientId) {
        Client client = find(clientId);
        files.deleteAfterCommit(client.replacePhoto(null));
    }

    /** Sempre o JPEG re-encodado — o arquivo original nunca é guardado nem servido. */
    @Transactional(readOnly = true)
    public byte[] load(UUID clientId) {
        Client client = find(clientId);
        if (client.getPhotoPath() == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Este cliente não tem foto.");
        }
        return files.read(client.getPhotoPath());
    }

    private Client find(UUID id) {
        return clients.findById(id).orElseThrow(ClientPhotoService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado.");
    }
}
