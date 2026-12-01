package com.joao.vitrify.showcase;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.render.RenderMode;
import com.joao.vitrify.showcase.render.ShowcaseData;
import com.joao.vitrify.showcase.render.ShowcaseRenderer;
import java.awt.Dimension;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Year;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cria uma versão nova com os 3 modelos (só banco + HTML; PNG e ZIP vêm depois do commit). */
@Service
public class ShowcaseService {

    private final ClientRepository clients;
    private final ShowcaseRepository showcases;
    private final ShowcaseRenderer renderer;
    private final PhoneNumbers phones;
    private final Storage storage;
    private final ApplicationEventPublisher events;
    private final Clock clock = Clock.systemDefaultZone();

    ShowcaseService(ClientRepository clients, ShowcaseRepository showcases, ShowcaseRenderer renderer,
                    PhoneNumbers phones, Storage storage, ApplicationEventPublisher events) {
        this.clients = clients;
        this.showcases = showcases;
        this.renderer = renderer;
        this.phones = phones;
        this.storage = storage;
        this.events = events;
    }

    @Transactional
    public List<Showcase> createVersion(UUID clientId) {
        Client client = clients.findByIdForUpdate(clientId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
        int version = showcases.maxVersion(clientId) + 1;
        storage.deleteOnRollback(ShowcaseFiles.versionDir(clientId, version));

        byte[] photo = copyPhoto(client, version);
        Dimension size = photo == null ? new Dimension(0, 0) : dimensions(photo);
        ShowcaseData data = snapshot(client, photo != null, size);
        TemplateCode videoTemplate = videoTemplate(client);

        List<Showcase> created = new ArrayList<>();
        for (TemplateCode template : TemplateCode.values()) {
            String html = renderer.render(template, data, RenderMode.INLINE, photo);
            created.add(new Showcase(clientId, template, version, Slugs.next(client.getBusinessName(), template),
                    data, html, template == videoTemplate));
        }
        client.markShowcaseGenerated();
        List<Showcase> saved = showcases.saveAll(created);
        saved.stream().filter(Showcase::hasVideo).findFirst().ifPresent(video ->
                events.publishEvent(new ShowcaseVersionCreated(clientId, version, video.getId())));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<Showcase> listByClient(UUID clientId) {
        if (!clients.existsById(clientId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado.");
        }
        return showcases.findByClientIdOrderByVersionDesc(clientId);
    }

    /**
     * A vitrine que vai no primeiro contato quando o dono não escolhe: a da versão mais nova,
     * do modelo do vídeo (o preferido) — ou a primeira da versão, se nenhuma tiver vídeo.
     */
    @Transactional(readOnly = true)
    public Optional<Showcase> defaultForContact(UUID clientId) {
        List<Showcase> all = showcases.findByClientIdOrderByVersionDesc(clientId);
        if (all.isEmpty()) {
            return Optional.empty();
        }
        int latest = all.getFirst().getVersion();
        List<Showcase> latestVersion = all.stream().filter(s -> s.getVersion() == latest).toList();
        return latestVersion.stream().filter(Showcase::hasVideo).findFirst()
                .or(() -> latestVersion.stream().min(Comparator.comparing(Showcase::getTemplateCode)));
    }

    @Transactional(readOnly = true)
    public Showcase get(UUID id) {
        return showcases.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Vitrine não encontrada."));
    }

    @Transactional(readOnly = true)
    public Showcase getBySlug(String slug) {
        return showcases.findBySlug(slug)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Vitrine não encontrada."));
    }

    @Transactional
    public void savePngPaths(UUID id, String desktop, String mobile) {
        get(id).setPngPaths(desktop, mobile);
    }

    @Transactional
    public void saveZipPath(UUID id, String zipPath) {
        get(id).setZipPath(zipPath);
    }

    /** Foto da versão: a do cliente, se houver. Nunca uma foto do Google (regra 7). */
    byte[] photoOf(Showcase showcase) {
        if (!showcase.getDataSnapshot().hasPhoto()) {
            return null;
        }
        return storage.read(ShowcaseFiles.photo(showcase.getClientId(), showcase.getVersion()));
    }

    /**
     * Vídeo só do modelo preferido (§4.4.1). Sem preferência: clássico se há foto (o hero
     * dele é a foto), minimal se não há (é o que melhor funciona sem foto).
     */
    static TemplateCode videoTemplate(Client client) {
        if (client.getPreferredTemplate() != null) {
            return client.getPreferredTemplate();
        }
        return client.getPhotoPath() != null ? TemplateCode.CLASSICO : TemplateCode.MINIMAL;
    }

    private byte[] copyPhoto(Client client, int version) {
        if (client.getPhotoPath() == null || !storage.exists(client.getPhotoPath())) {
            return null;
        }
        byte[] photo = storage.read(client.getPhotoPath());
        storage.write(ShowcaseFiles.photo(client.getId(), version), photo);
        return photo;
    }

    private ShowcaseData snapshot(Client c, boolean hasPhoto, Dimension size) {
        return new ShowcaseData(
                c.getBusinessName(),
                c.getCategory(),
                c.getCity(),
                c.getRegion(),
                c.getCountryCode(),
                c.getAddress(),
                c.getPhoneE164(),
                phones.formatInternational(c.getPhoneE164()),
                c.isWhatsappEnabled(),
                c.getEmail(),
                c.getWebsite(),
                c.getInstagram(),
                c.getFacebook(),
                c.getTagline(),
                c.getAbout(),
                List.copyOf(c.getServices()),
                c.getOpeningHours(),
                c.getLocale(),
                c.getTheme(),
                hasPhoto,
                size.width,
                size.height,
                Year.now(clock).getValue(),
                List.copyOf(c.getAmenities()),
                c.isShowGoogleRating() ? c.getGoogleRating() : null,
                c.isShowGoogleRating() ? c.getGoogleRatingCount() : null,
                c.getGoogleMapsUri());
    }

    /** Largura/altura pelo cabeçalho do JPEG, sem decodificar a imagem inteira. */
    private static Dimension dimensions(byte[] jpeg) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(jpeg))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return new Dimension(0, 0);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                return new Dimension(reader.getWidth(0), reader.getHeight(0));
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            return new Dimension(0, 0);
        }
    }
}
