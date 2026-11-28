package com.joao.vitrify.showcase.video;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os comandos do FFmpeg do HANDOFF §4.4.1, sem invenção:
 * <ul>
 *   <li><b>master.mp4</b>: quadros PNG pelo stdin, 60 fps, 1080 px (lanczos), libx264 slow
 *       CRF 14, yuv420p, +faststart, sem áudio;</li>
 *   <li><b>envio.mp4</b>: do master, 30 fps, 2 passadas com bitrate para caber em 15 MB,
 *       perfil Main sem B-frames (o WhatsApp no Android não toca High com B-frames);</li>
 *   <li><b>poster.jpg</b>: o primeiro quadro, para a tela.</li>
 * </ul>
 */
@Component
class Ffmpeg {

    static final long MAX_SEND_BYTES = 15L * 1024 * 1024;
    static final int WIDTH = 1080;
    /** Piso do envio: abaixo disso o texto de 1080 px começa a borrar. */
    static final long MIN_SEND_KBPS = 2500;
    private static final Duration ENCODE_TIMEOUT = Duration.ofMinutes(20);
    private static final Duration QUICK_TIMEOUT = Duration.ofMinutes(2);

    private final VideoSettings settings;
    private final JsonMapper json = JsonMapper.builder().build();

    Ffmpeg(VideoSettings settings) {
        this.settings = settings;
    }

    /** Inicia o encoder do master; os quadros PNG vão pelo stdin do processo devolvido. */
    FfmpegProcess startMasterEncoder(Path master) {
        return FfmpegProcess.start(List.of(settings.ffmpegCommand(), "-hide_banner", "-loglevel", "error", "-y",
                "-f", "image2pipe", "-framerate", Integer.toString(ScrollPlan.FPS), "-c:v", "png", "-i", "-",
                "-vf", "scale=" + WIDTH + ":-2:flags=lanczos,format=yuv420p",
                "-c:v", "libx264", "-preset", "slow", "-crf", "14",
                "-an", "-movflags", "+faststart", master.toString()));
    }

    void awaitMaster(FfmpegProcess encoder) {
        encoder.awaitSuccess(ENCODE_TIMEOUT);
    }

    /**
     * envio.mp4 em 2 passadas. B (kbps) = floor(0.95 × 15 × 8388.608 / duração em s), o teto
     * para caber em 15 MB (HANDOFF §4.4.1).
     *
     * <p>Limitado ao bitrate do próprio master: o envio sai DO master, então gastar mais bits
     * que ele não deixa nada mais nítido — só deixa o upload mais pesado. Uma vitrine quase
     * estática dá um master de ~2 Mbps; sem o limite, o envio teria ~15 Mbps à toa. Em 30 fps,
     * o mesmo bitrate ainda é o dobro de bits por quadro do master.
     *
     * <p>Se mesmo assim passar de 15 MB (raro no 2-pass), refaz uma vez com 85% do bitrate.
     */
    void encodeSend(Path master, Path send, long durationMillis) {
        double seconds = durationMillis / 1000.0;
        long ceiling = (long) Math.floor(0.95 * 15 * 8388.608 / seconds);
        long masterKbps = (long) Math.ceil(size(master) * 8 / seconds / 1000);
        long bitrate = Math.min(ceiling, Math.max(MIN_SEND_KBPS, masterKbps));
        twoPass(master, send, bitrate);
        if (size(send) > MAX_SEND_BYTES) {
            twoPass(master, send, (long) Math.floor(bitrate * 0.85));
        }
    }

    void extractPoster(Path master, Path poster) {
        FfmpegProcess.run(List.of(settings.ffmpegCommand(), "-hide_banner", "-loglevel", "error", "-y",
                "-i", master.toString(), "-frames:v", "1", "-q:v", "2", poster.toString()), QUICK_TIMEOUT);
    }

    Probe probe(Path file) {
        String out = FfmpegProcess.run(List.of(settings.ffprobeCommand(), "-v", "error",
                "-show_entries", "stream=codec_type,codec_name,profile,has_b_frames,width,height,pix_fmt"
                        + ":format=duration,size",
                "-of", "json", file.toString()), QUICK_TIMEOUT);
        JsonNode root = json.readTree(out);
        List<Probe.Stream> streams = new ArrayList<>();
        for (JsonNode s : root.path("streams")) {
            streams.add(new Probe.Stream(
                    s.path("codec_type").asString(""),
                    s.path("codec_name").asString(""),
                    s.path("profile").asString(""),
                    s.path("has_b_frames").asInt(-1),
                    s.path("width").asInt(0),
                    s.path("height").asInt(0),
                    s.path("pix_fmt").asString("")));
        }
        JsonNode format = root.path("format");
        return new Probe(streams, format.path("duration").asDouble(0), format.path("size").asLong(0));
    }

    private void twoPass(Path master, Path send, long bitrateKbps) {
        Path passDir;
        try {
            passDir = Files.createTempDirectory("vitrify-2pass-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String passLog = passDir.resolve("p").toString();
        String b = bitrateKbps + "k";
        try {
            FfmpegProcess.run(sendCommand(master, b, "1", passLog, List.of("-f", "null", "-")), ENCODE_TIMEOUT);
            FfmpegProcess.run(sendCommand(master, b, "2", passLog,
                    List.of("-movflags", "+faststart", send.toString())), ENCODE_TIMEOUT);
        } finally {
            deleteQuietly(passDir);
        }
    }

    private List<String> sendCommand(Path master, String bitrate, String pass, String passLog, List<String> output) {
        List<String> command = new ArrayList<>(List.of(settings.ffmpegCommand(), "-hide_banner", "-loglevel", "error",
                "-y", "-i", master.toString(), "-vf", "fps=30",
                "-c:v", "libx264", "-preset", "slow", "-profile:v", "main", "-bf", "0", "-pix_fmt", "yuv420p",
                "-b:v", bitrate, "-pass", pass, "-passlogfile", passLog, "-an"));
        command.addAll(output);
        return command;
    }

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteQuietly(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // temporário: o SO limpa
        }
    }

    /** Saída do ffprobe. */
    record Probe(List<Stream> streams, double durationSeconds, long sizeBytes) {

        record Stream(String codecType, String codecName, String profile, int hasBFrames, int width, int height,
                      String pixFmt) {
        }

        List<Stream> video() {
            return streams.stream().filter(s -> s.codecType().equals("video")).toList();
        }

        boolean hasAudio() {
            return streams.stream().anyMatch(s -> s.codecType().equals("audio"));
        }

        /** Problemas do envio.mp4 (§4.4.1): vazio = passou. */
        List<String> sendProblems() {
            List<String> problems = new ArrayList<>(commonProblems());
            if (!video().isEmpty()) {
                Stream v = video().getFirst();
                if (!v.profile().toLowerCase(Locale.ROOT).equals("main")) {
                    problems.add("perfil " + v.profile() + " (esperado Main)");
                }
                if (v.hasBFrames() != 0) {
                    problems.add("tem B-frames (has_b_frames=" + v.hasBFrames() + ")");
                }
            }
            if (sizeBytes > MAX_SEND_BYTES) {
                problems.add(String.format(Locale.ROOT, "%.1f MB (máximo 15 MB)", sizeBytes / 1048576.0));
            }
            return problems;
        }

        /** Problemas do master.mp4. */
        List<String> commonProblems() {
            List<String> problems = new ArrayList<>();
            if (video().size() != 1) {
                problems.add(video().size() + " trilhas de vídeo (esperada 1)");
                return problems;
            }
            Stream v = video().getFirst();
            if (!v.codecName().equals("h264")) {
                problems.add("codec " + v.codecName() + " (esperado h264)");
            }
            if (v.width() != WIDTH) {
                problems.add("largura " + v.width() + " px (esperado " + WIDTH + ")");
            }
            if (!v.pixFmt().equals("yuv420p")) {
                problems.add("pix_fmt " + v.pixFmt() + " (esperado yuv420p)");
            }
            if (hasAudio()) {
                problems.add("tem áudio (esperado sem)");
            }
            return problems;
        }
    }
}
