package com.joao.vitrify.showcase;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.media.ClientMedia;
import com.joao.vitrify.client.media.ClientMediaRepository;
import com.joao.vitrify.outreach.phone.PhoneNumbers;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.render.RenderAssets;
import com.joao.vitrify.showcase.render.RenderMode;
import com.joao.vitrify.showcase.render.ShowcaseData;
import com.joao.vitrify.showcase.render.ShowcaseMedia;
import com.joao.vitrify.showcase.render.ShowcaseRenderer;
import java.awt.Dimension;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Year;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cria uma versão nova com os 3 modelos (só banco + HTML; PNG e ZIP vêm depois do commit). */
@Service
public class ShowcaseService {

    private final ClientRepository clients;
    private final ClientMediaRepository media;
    private final ShowcaseRepository showcases;
    private final ShowcaseRenderer renderer;
    private final PhoneNumbers phones;
    private final Storage storage;
    private final Clock clock = Clock.systemDefaultZone();

    ShowcaseService(ClientRepository clients, ClientMediaRepository media, ShowcaseRepository showcases,
                    ShowcaseRenderer renderer, PhoneNumbers phones, Storage storage) {
        this.clients = clients;
        this.media = media;
        this.showcases = showcases;
        this.renderer = renderer;
        this.phones = phones;
        this.storage = storage;
    }

    /** Sem vídeo: o dono olha os 3 modelos e escolhe qual vira vídeo ("Gerar vídeo"). */
    @Transactional
    public List<Showcase> createVersion(UUID clientId) {
        Client client = clients.findByIdForUpdate(clientId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
        int version = showcases.maxVersion(clientId) + 1;
        storage.deleteOnRollback(ShowcaseFiles.versionDir(client.getFolder(), version));

        byte[] photo = copyPhoto(client, version);
        Dimension size = photo == null ? new Dimension(0, 0) : dimensions(photo);
        CopiedMedia copied = copyMedia(client, version, photo != null);
        ShowcaseData data = snapshot(client, photo != null, size, copied.media());

        List<Showcase> created = new ArrayList<>();
        for (TemplateCode template : TemplateCode.values()) {
            String slug = Slugs.next(client.getBusinessName(), template);
            // Vídeo da mídia no INLINE: relativo a /preview/{slug} → /preview/{slug}/media/{arquivo}.
            String html = renderer.renderWith(template, data, RenderMode.INLINE,
                    new RenderAssets(photo, copied.stills(), slug + "/media/"));
            created.add(new Showcase(clientId, template, version, slug, data, html));
        }
        client.markShowcaseGenerated();
        return showcases.saveAll(created);
    }

    @Transactional(readOnly = true)
    public List<Showcase> listByClient(UUID clientId) {
        if (!clients.existsById(clientId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado.");
        }
        return showcases.findByClientIdOrderByVersionDesc(clientId);
    }

    /**
     * A vitrine que vai no primeiro contato quando o dono não escolhe, sempre da versão mais nova:
     * a que ele escolheu para o vídeo; sem vídeo ainda, a do modelo preferido do cadastro; sem
     * preferência, a {@linkplain #suggestedTemplate que combina com as imagens do cliente}.
     */
    @Transactional(readOnly = true)
    public Optional<Showcase> defaultForContact(UUID clientId) {
        List<Showcase> all = showcases.findByClientIdOrderByVersionDesc(clientId);
        if (all.isEmpty()) {
            return Optional.empty();
        }
        int latest = all.getFirst().getVersion();
        List<Showcase> latestVersion = all.stream().filter(s -> s.getVersion() == latest).toList();
        TemplateCode suggested = clients.findById(clientId).map(Client::getPreferredTemplate)
                .orElseGet(() -> suggestedTemplate(latestVersion.getFirst().getDataSnapshot()));
        return latestVersion.stream().filter(Showcase::hasVideo).findFirst()
                .or(() -> latestVersion.stream().filter(s -> s.getTemplateCode() == suggested).findFirst())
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
    Showcase savePngs(UUID id, byte[] desktop, byte[] mobile) {
        Showcase showcase = get(id);
        String folder = lockFolder(showcase.getClientId());
        String desktopPath = ShowcaseFiles.png(folder, showcase, ShowcaseScreenshotter.Device.DESKTOP);
        String mobilePath = ShowcaseFiles.png(folder, showcase, ShowcaseScreenshotter.Device.MOBILE);
        storage.write(desktopPath, desktop);
        storage.write(mobilePath, mobile);
        showcase.setPngPaths(desktopPath, mobilePath);
        return showcase;
    }

    @Transactional
    Showcase saveZip(UUID id, byte[] zip) {
        Showcase showcase = get(id);
        String path = ShowcaseFiles.zip(lockFolder(showcase.getClientId()), showcase);
        storage.write(path, zip);
        showcase.setZipPath(path);
        return showcase;
    }

    /** A pasta do cliente, que não muda de nome até o fim da transação. */
    private String lockFolder(UUID clientId) {
        return clients.findByIdForUpdate(clientId).map(Client::getFolder)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
    }

    private String folder(Showcase showcase) {
        return clients.findFolder(showcase.getClientId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado."));
    }

    /** Foto da versão: a do cliente, se houver. Nunca uma foto do Google (regra 7). */
    byte[] photoOf(Showcase showcase) {
        if (!showcase.getDataSnapshot().hasPhoto()) {
            return null;
        }
        return storage.read(ShowcaseFiles.photo(folder(showcase), showcase.getVersion()));
    }

    /**
     * Mídia de cada arquivo da versão (fundo do topo e galeria), para o ZIP. Só nomes do
     * snapshot; arquivo que sumiu do disco fica de fora.
     */
    Map<String, Path> mediaOf(Showcase showcase) {
        Map<String, Path> files = new LinkedHashMap<>();
        String folder = folder(showcase);
        for (String file : showcase.getDataSnapshot().mediaOrNone().files()) {
            String path = ShowcaseFiles.media(folder, showcase.getVersion(), file);
            if (storage.exists(path)) {
                files.put(file, storage.resolve(path));
            }
        }
        return files;
    }

    /** Um arquivo de mídia da versão para a prévia: só se o nome está no snapshot dela. */
    Optional<Path> mediaFile(Showcase showcase, String file) {
        if (!showcase.getDataSnapshot().mediaOrNone().files().contains(file)) {
            return Optional.empty();
        }
        String path = ShowcaseFiles.media(folder(showcase), showcase.getVersion(), file);
        return storage.exists(path) ? Optional.of(storage.resolve(path)) : Optional.empty();
    }

    /**
     * Clássico se a versão tem foto ou fundo do topo próprio (o topo dele é a imagem); minimal se
     * não tem (é o que melhor funciona sem foto).
     */
    private static TemplateCode suggestedTemplate(ShowcaseData data) {
        return data.hasPhoto() || data.mediaOrNone().hero() != null ? TemplateCode.CLASSICO : TemplateCode.MINIMAL;
    }

    /**
     * @param media  o que vai no snapshot
     * @param stills bytes das fotos e capas (viram data URI no HTML INLINE)
     */
    private record CopiedMedia(ShowcaseMedia media, Map<String, byte[]> stills) {
    }

    /**
     * Copia para a pasta da versão só a mídia das partes ligadas no cadastro: fundo do topo,
     * fotos e vídeos da galeria. Fundo ligado sem mídia própria usa a foto principal.
     */
    private CopiedMedia copyMedia(Client client, int version, boolean hasPhoto) {
        List<ClientMedia> all = media.findForClient(client.getId());
        Map<String, byte[]> stills = new HashMap<>();
        ShowcaseMedia.Item hero = null;
        if (client.isHeroMediaEnabled()) {
            hero = all.stream().filter(m -> m.getSlot() == ClientMedia.Slot.HERO).findFirst()
                    .map(m -> copyMedia(m, client.getFolder(), "hero", version, stills)).orElse(null);
        }
        List<ShowcaseMedia.Item> gallery = new ArrayList<>();
        for (ClientMedia m : all) {
            boolean enabled = m.isVideo() ? client.isGalleryVideosEnabled() : client.isGalleryPhotosEnabled();
            if (m.getSlot() == ClientMedia.Slot.GALLERY && enabled) {
                ShowcaseMedia.Item item = copyMedia(m, client.getFolder(),
                        "gallery-" + (gallery.size() + 1), version, stills);
                if (item != null) {
                    gallery.add(item);
                }
            }
        }
        boolean heroFromPhoto = client.isHeroMediaEnabled() && hero == null && hasPhoto;
        return new CopiedMedia(new ShowcaseMedia(hero, heroFromPhoto, List.copyOf(gallery)), stills);
    }

    private ShowcaseMedia.Item copyMedia(ClientMedia m, String folder, String name, int version,
                                         Map<String, byte[]> stills) {
        if (!storage.exists(m.getFilePath()) || (m.isVideo() && !storage.exists(m.getPosterPath()))) {
            return null; // arquivo sumiu do disco: a versão sai sem ele, em vez de não sair
        }
        if (!m.isVideo()) {
            String file = name + ".jpg";
            byte[] jpeg = storage.read(m.getFilePath());
            storage.write(ShowcaseFiles.media(folder, version, file), jpeg);
            stills.put(file, jpeg);
            return new ShowcaseMedia.Item(false, file, null, m.getWidth(), m.getHeight());
        }
        String file = name + ".mp4";
        String poster = name + "-poster.jpg";
        storage.copy(m.getFilePath(), ShowcaseFiles.media(folder, version, file));
        byte[] posterJpeg = storage.read(m.getPosterPath());
        storage.write(ShowcaseFiles.media(folder, version, poster), posterJpeg);
        stills.put(poster, posterJpeg);
        return new ShowcaseMedia.Item(true, file, poster, m.getWidth(), m.getHeight());
    }

    private byte[] copyPhoto(Client client, int version) {
        if (client.getPhotoPath() == null || !storage.exists(client.getPhotoPath())) {
            return null;
        }
        byte[] photo = storage.read(client.getPhotoPath());
        storage.write(ShowcaseFiles.photo(client.getFolder(), version), photo);
        return photo;
    }

    private ShowcaseData snapshot(Client c, boolean hasPhoto, Dimension size, ShowcaseMedia media) {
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
                c.getGoogleMapsUri(),
                media,
                List.copyOf(c.getTestimonials()),
                c.getLegalInfo(),
                c.isServesAtCustomer());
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
