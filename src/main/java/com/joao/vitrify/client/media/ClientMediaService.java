package com.joao.vitrify.client.media;

import com.joao.vitrify.client.Client;
import com.joao.vitrify.client.ClientRepository;
import com.joao.vitrify.client.photo.ImageFormat;
import com.joao.vitrify.client.photo.PhotoProcessor;
import com.joao.vitrify.shared.error.ApiException;
import com.joao.vitrify.shared.storage.Storage;
import com.joao.vitrify.showcase.video.ClipEncoder;
import com.joao.vitrify.showcase.video.VideoException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Fotos e vídeos do cliente para a vitrine: o fundo do topo (1, foto ou vídeo) e a galeria
 * (até {@value #MAX_GALLERY_PHOTOS} fotos e {@value #MAX_GALLERY_VIDEOS} vídeos). Nunca usar
 * foto do Google (regra 7).
 *
 * <p>O tipo sai dos magic bytes. Foto: o mesmo tratamento da foto principal (JPEG novo, sem
 * EXIF/GPS). Vídeo: re-encodado pelo FFmpeg ({@link ClipEncoder}) — sem som, sem metadados,
 * cortado, com capa. O processamento (que pode levar alguns segundos) roda fora da transação;
 * só a gravação trava o cliente, para dois envios ao mesmo tempo não passarem do limite.
 */
@Service
public class ClientMediaService {

    public static final int MAX_GALLERY_PHOTOS = 8;
    public static final int MAX_GALLERY_VIDEOS = 3;
    public static final long MAX_VIDEO_BYTES = 200L * 1024 * 1024;
    /** Fundo do topo: um trecho curto em loop. */
    public static final int HERO_VIDEO_SECONDS = 20;
    public static final int GALLERY_VIDEO_SECONDS = 30;
    /** A galeria mostra as fotos em grade: 1200 px bastam e a vitrine fica mais leve. */
    static final int GALLERY_PHOTO_SIDE = 1200;

    private static final Logger log = LoggerFactory.getLogger(ClientMediaService.class);

    private final ClientRepository clients;
    private final ClientMediaRepository media;
    private final PhotoProcessor photos;
    private final ClipEncoder clips;
    private final Storage storage;
    private final TransactionTemplate tx;

    ClientMediaService(ClientRepository clients, ClientMediaRepository media, PhotoProcessor photos,
                       ClipEncoder clips, Storage storage, PlatformTransactionManager transactions) {
        this.clients = clients;
        this.media = media;
        this.photos = photos;
        this.clips = clips;
        this.storage = storage;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Pasta da mídia de um cliente (apagada junto com ele). */
    public static String clientDir(UUID clientId) {
        return Storage.UPLOADS + "/media/" + clientId;
    }

    @Transactional(readOnly = true)
    public List<ClientMedia> list(UUID clientId) {
        return media.findForClient(clientId);
    }

    /** Uma foto ou um vídeo para o fundo do topo (troca o anterior) ou para a galeria. */
    public void upload(UUID clientId, ClientMedia.Slot slot, MultipartFile file) {
        if (!clients.existsById(clientId)) {
            throw notFound();
        }
        if (slot == null) {
            throw invalid("Escolha onde a mídia aparece (fundo do topo ou galeria).");
        }
        if (file == null || file.isEmpty()) {
            throw invalid("Envie uma foto ou um vídeo.");
        }
        byte[] head = head(file);
        if (ImageFormat.detect(head).isPresent()) {
            uploadPhoto(clientId, slot, file);
        } else if (VideoFormat.detect(head).isPresent()) {
            uploadVideo(clientId, slot, file);
        } else {
            throw invalid("Formato não suportado. Envie foto (JPEG, PNG ou WebP) ou vídeo (MP4, MOV ou WebM).");
        }
    }

    public void remove(UUID clientId, UUID mediaId) {
        tx.executeWithoutResult(status -> {
            Client client = clients.findByIdForUpdate(clientId).orElseThrow(ClientMediaService::notFound);
            ClientMedia item = media.findByIdAndClientId(mediaId, clientId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Mídia não encontrada."));
            media.delete(item);
            deleteFilesAfterCommit(item);
            client.markMediaChanged();
        });
    }

    /** O arquivo (re-encodado) ou a capa de um vídeo, para mostrar no cadastro. */
    @Transactional(readOnly = true)
    public Stored load(UUID clientId, UUID mediaId, boolean poster) {
        ClientMedia item = media.findByIdAndClientId(mediaId, clientId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Mídia não encontrada."));
        if (poster && !item.isVideo()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Foto não tem capa.");
        }
        String relative = poster ? item.getPosterPath() : item.getFilePath();
        if (!storage.exists(relative)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Arquivo da mídia não encontrado.");
        }
        return new Stored(storage.resolve(relative), poster || !item.isVideo() ? "image/jpeg" : "video/mp4");
    }

    /** Caminho no disco e o tipo para a resposta. */
    public record Stored(Path path, String contentType) {
    }

    // ── Foto ──────────────────────────────────────────────────────────────────

    private void uploadPhoto(UUID clientId, ClientMedia.Slot slot, MultipartFile file) {
        if (file.getSize() > PhotoProcessor.MAX_BYTES) {
            throw tooLarge("A foto pode ter no máximo 5 MB.");
        }
        checkRoom(clientId, slot, ClientMedia.Kind.PHOTO);
        PhotoProcessor.Processed processed = photos.process(bytes(file),
                slot == ClientMedia.Slot.HERO ? PhotoProcessor.MAX_SIDE : GALLERY_PHOTO_SIDE);
        save(clientId, slot, ClientMedia.Kind.PHOTO, base -> {
            String path = base + ".jpg";
            storage.write(path, processed.jpeg());
            storage.deleteOnRollback(path);
            return new Written(path, null, processed.width(), processed.height(), null);
        });
    }

    // ── Vídeo ─────────────────────────────────────────────────────────────────

    private void uploadVideo(UUID clientId, ClientMedia.Slot slot, MultipartFile file) {
        if (file.getSize() > MAX_VIDEO_BYTES) {
            throw tooLarge("O vídeo pode ter no máximo 200 MB.");
        }
        checkRoom(clientId, slot, ClientMedia.Kind.VIDEO);
        Path work = tempDir();
        try {
            Path original = work.resolve("original");
            file.transferTo(original);
            ClipEncoder.Clip clip = encode(clientId, original, work,
                    slot == ClientMedia.Slot.HERO ? HERO_VIDEO_SECONDS : GALLERY_VIDEO_SECONDS);
            save(clientId, slot, ClientMedia.Kind.VIDEO, base -> {
                String video = base + ".mp4";
                String poster = base + "-poster.jpg";
                storage.copyFrom(clip.video(), video);
                storage.deleteOnRollback(video);
                storage.copyFrom(clip.poster(), poster);
                storage.deleteOnRollback(poster);
                return new Written(video, poster, clip.width(), clip.height(),
                        (int) Math.min(Integer.MAX_VALUE, clip.durationMillis()));
            });
        } catch (IOException e) {
            throw new UncheckedIOException("falha ao receber o vídeo", e);
        } finally {
            deleteQuietly(work);
        }
    }

    private ClipEncoder.Clip encode(UUID clientId, Path original, Path work, int maxSeconds) {
        try {
            return clips.encode(original, work, maxSeconds);
        } catch (VideoException e) {
            if (e.getCause() instanceof IOException) {
                // FFmpeg fora do PATH / FFMPEG_PATH errado: a mensagem diz como instalar.
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
            }
            log.warn("Vídeo recusado (cliente {}): {}", clientId, e.getMessage());
            throw invalid("Não foi possível ler o vídeo. Envie um MP4, MOV ou WebM gravado pela câmera ou pelo celular.");
        }
    }

    // ── Gravação ──────────────────────────────────────────────────────────────

    /** Os arquivos gravados (vídeo: com a capa e a duração). */
    private record Written(String file, String poster, int width, int height, Integer durationMs) {
    }

    private interface Writer {
        /** Grava os arquivos com o prefixo dado ({pasta do cliente}/{uuid}). */
        Written write(String basePath);
    }

    private void save(UUID clientId, ClientMedia.Slot slot, ClientMedia.Kind kind, Writer writer) {
        tx.executeWithoutResult(status -> {
            Client client = clients.findByIdForUpdate(clientId).orElseThrow(ClientMediaService::notFound);
            checkRoom(clientId, slot, kind); // de novo, agora com o cliente travado
            if (slot == ClientMedia.Slot.HERO) {
                // Um fundo só: o anterior sai antes do insert (o índice único é por cliente).
                media.findForClient(clientId).stream().filter(m -> m.getSlot() == ClientMedia.Slot.HERO)
                        .forEach(old -> {
                            media.delete(old);
                            deleteFilesAfterCommit(old);
                        });
                media.flush();
            }
            Written w = writer.write(clientDir(clientId) + "/" + UUID.randomUUID());
            int position = slot == ClientMedia.Slot.HERO ? 0 : media.maxPosition(clientId, slot) + 1;
            media.save(kind == ClientMedia.Kind.VIDEO
                    ? ClientMedia.video(clientId, slot, w.file(), w.poster(), w.width(), w.height(), w.durationMs(),
                            position)
                    : ClientMedia.photo(clientId, slot, w.file(), w.width(), w.height(), position));
            client.markMediaChanged();
        });
    }

    /** Limites da galeria (o fundo do topo é trocado, não acumula). */
    private void checkRoom(UUID clientId, ClientMedia.Slot slot, ClientMedia.Kind kind) {
        if (slot != ClientMedia.Slot.GALLERY) {
            return;
        }
        long count = media.countByClientIdAndSlotAndKind(clientId, slot, kind);
        if (kind == ClientMedia.Kind.PHOTO && count >= MAX_GALLERY_PHOTOS) {
            throw new ApiException(HttpStatus.CONFLICT, "A galeria já tem " + MAX_GALLERY_PHOTOS
                    + " fotos (o máximo). Remova uma para enviar outra.");
        }
        if (kind == ClientMedia.Kind.VIDEO && count >= MAX_GALLERY_VIDEOS) {
            throw new ApiException(HttpStatus.CONFLICT, "A galeria já tem " + MAX_GALLERY_VIDEOS
                    + " vídeos (o máximo). Remova um para enviar outro.");
        }
    }

    private void deleteFilesAfterCommit(ClientMedia item) {
        storage.deleteAfterCommit(item.getFilePath());
        if (item.getPosterPath() != null) {
            storage.deleteAfterCommit(item.getPosterPath());
        }
    }

    // ── Apoio ─────────────────────────────────────────────────────────────────

    private static byte[] head(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(16);
        } catch (IOException e) {
            throw invalid("Não foi possível ler o arquivo enviado.");
        }
    }

    private static byte[] bytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw invalid("Não foi possível ler o arquivo enviado.");
        }
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("vitrify-media-");
        } catch (IOException e) {
            throw new UncheckedIOException("sem pasta temporária para o vídeo", e);
        }
    }

    private static void deleteQuietly(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // temporário: o SO limpa
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Cliente não encontrado.");
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message, Map.of("file", message));
    }

    private static ApiException tooLarge(String message) {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, message, Map.of("file", message));
    }
}
