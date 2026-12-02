package com.joao.vitrify.showcase.video;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * Vídeo enviado pelo dono para a vitrine (fundo do topo ou galeria) → um MP4 novo, feito do
 * zero pelo FFmpeg — o arquivo original nunca é guardado nem servido:
 * <ul>
 *   <li>H.264 yuv420p com +faststart (toca no navegador enquanto baixa), até 30 fps;</li>
 *   <li>no máximo {@value #MAX_SIDE} px no lado maior (nunca amplia), de pé se o celular
 *       gravou "deitado com rotação" (o FFmpeg aplica a rotação ao re-encodar);</li>
 *   <li>sem som e sem metadados: o celular grava GPS, data e modelo do aparelho no MP4;</li>
 *   <li>cortado nos primeiros {@code maxSeconds};</li>
 *   <li>mais a capa (poster.jpg): um quadro representativo, que é o que aparece no PNG, no
 *       vídeo de rolagem e enquanto o vídeo carrega.</li>
 * </ul>
 */
@Component
public class ClipEncoder {

    public static final int MAX_SIDE = 1280;
    private static final Duration ENCODE_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration QUICK_TIMEOUT = Duration.ofMinutes(1);
    /** Um de cada vez: dois uploads de vídeo ao mesmo tempo disputariam a CPU com o vídeo da vitrine. */
    private static final Semaphore ONE_AT_A_TIME = new Semaphore(1);

    private final VideoSettings settings;
    private final Ffmpeg ffmpeg;

    ClipEncoder(VideoSettings settings, Ffmpeg ffmpeg) {
        this.settings = settings;
        this.ffmpeg = ffmpeg;
    }

    /** O MP4 e a capa, com as dimensões e a duração do resultado. */
    public record Clip(Path video, Path poster, int width, int height, long durationMillis) {
    }

    /**
     * @param input      o arquivo enviado (já conferido pelos magic bytes)
     * @param outputDir  pasta temporária onde ficam clip.mp4 e poster.jpg
     * @param maxSeconds corte: só os primeiros N segundos
     * @throws VideoException se não houver trilha de vídeo legível, ou se o FFmpeg falhar
     */
    public Clip encode(Path input, Path outputDir, int maxSeconds) {
        acquire();
        try {
            Ffmpeg.Probe source = ffmpeg.probe(input);
            if (source.video().isEmpty()) {
                throw new VideoException("o arquivo não tem trilha de vídeo");
            }
            Path video = outputDir.resolve("clip.mp4");
            Path poster = outputDir.resolve("poster.jpg");
            FfmpegProcess.run(List.of(settings.ffmpegCommand(), "-hide_banner", "-loglevel", "error", "-y",
                    "-i", input.toString(), "-t", Integer.toString(maxSeconds),
                    "-map", "0:v:0", "-an", "-sn", "-dn", "-map_metadata", "-1", "-map_chapters", "-1",
                    "-vf", "scale=w='min(" + MAX_SIDE + ",iw)':h='min(" + MAX_SIDE + ",ih)'"
                            + ":force_original_aspect_ratio=decrease:force_divisible_by=2:flags=lanczos,format=yuv420p",
                    "-fpsmax", "30", "-c:v", "libx264", "-preset", "veryfast", "-crf", "26",
                    "-movflags", "+faststart", video.toString()), ENCODE_TIMEOUT);
            // thumbnail: o quadro mais "típico" do começo, em vez de um primeiro quadro preto.
            FfmpegProcess.run(List.of(settings.ffmpegCommand(), "-hide_banner", "-loglevel", "error", "-y",
                    "-i", video.toString(), "-vf", "thumbnail=60", "-frames:v", "1", "-q:v", "3",
                    poster.toString()), QUICK_TIMEOUT);

            Ffmpeg.Probe result = ffmpeg.probe(video);
            if (result.video().isEmpty() || result.durationSeconds() <= 0) {
                throw new VideoException("o FFmpeg não gerou um vídeo legível");
            }
            Ffmpeg.Probe.Stream stream = result.video().getFirst();
            return new Clip(video, poster, stream.width(), stream.height(),
                    Math.max(1, Math.round(result.durationSeconds() * 1000)));
        } finally {
            ONE_AT_A_TIME.release();
        }
    }

    private static void acquire() {
        try {
            if (!ONE_AT_A_TIME.tryAcquire(ENCODE_TIMEOUT.toMinutes(), TimeUnit.MINUTES)) {
                throw new VideoException("outro vídeo está sendo processado; tente de novo em instantes");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VideoException("processamento do vídeo interrompido", e);
        }
    }
}
