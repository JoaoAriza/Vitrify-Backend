package com.joao.vitrify.showcase.video;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * HTML INLINE → envio.mp4 + poster.jpg, já validados com ffprobe.
 *
 * <p>O master.mp4 (60 fps, CRF 14) é só o passo do meio: o envio e a capa saem dele, e ele é
 * apagado assim que os dois passam na validação. Guardar dobrava o peso de cada vídeo (~11 MB a
 * mais) para servir só de prévia, e com o primeiro contato com vídeo são ~20 por dia (dez/2026).
 *
 * <p>Só roda na thread da fila de vídeo ({@link VideoQueue}): Chromium + FFmpeg pesam, e o
 * {@link FrameCapturer} não é thread-safe.
 */
@Component
class VideoGenerator {

    static final String MASTER = "master.mp4";
    static final String SEND = "envio.mp4";
    static final String POSTER = "poster.jpg";

    /** Resultado: duração e o que o ffprobe viu no envio. */
    record Result(long durationMillis, long sendBytes) {
    }

    private final Ffmpeg ffmpeg;
    private final FrameCapturer capturer = new FrameCapturer();

    VideoGenerator(Ffmpeg ffmpeg) {
        this.ffmpeg = ffmpeg;
    }

    Result generate(String html, Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Path master = dir.resolve(MASTER);
        Path send = dir.resolve(SEND);
        Path poster = dir.resolve(POSTER);

        ScrollPlan plan = encodeMaster(html, master);
        ffmpeg.extractPoster(master, poster);
        ffmpeg.encodeSend(master, send, plan.durationMillis());

        List<String> problems = new ArrayList<>();
        ffmpeg.probe(master).commonProblems().forEach(p -> problems.add("master: " + p));
        Ffmpeg.Probe sendProbe = ffmpeg.probe(send);
        sendProbe.sendProblems().forEach(p -> problems.add("envio: " + p));
        if (!problems.isEmpty()) {
            throw new VideoException("Vídeo fora do padrão — " + String.join("; ", problems));
        }
        deleteMaster(master);
        return new Result(plan.durationMillis(), sendProbe.sizeBytes());
    }

    private static void deleteMaster(Path master) {
        try {
            Files.deleteIfExists(master);
        } catch (IOException e) {
            throw new UncheckedIOException("não foi possível apagar o master " + master, e);
        }
    }

    /** Quadros PNG direto no stdin do FFmpeg: ~900 quadros nunca passam pelo disco (1–2 GB). */
    private ScrollPlan encodeMaster(String html, Path master) {
        try (FfmpegProcess encoder = ffmpeg.startMasterEncoder(master)) {
            ScrollPlan plan;
            try (OutputStream stdin = encoder.stdin()) {
                plan = capturer.capture(html, png -> write(stdin, png, encoder));
            } catch (IOException e) {
                throw new VideoException("FFmpeg encerrou antes do fim: " + encoder.errorTail(), e);
            }
            ffmpeg.awaitMaster(encoder);
            return plan;
        }
    }

    private static void write(OutputStream stdin, byte[] png, FfmpegProcess encoder) {
        try {
            stdin.write(png);
        } catch (IOException e) {
            throw new VideoException("FFmpeg parou de receber quadros: " + encoder.errorTail(), e);
        }
    }

    /**
     * Fecha o Chromium. Chamado pela {@link VideoQueue} na thread dela — não é AutoCloseable
     * de propósito: o Spring fecharia na thread de shutdown, e o Playwright não é thread-safe.
     */
    void releaseBrowser() {
        capturer.close();
    }
}
