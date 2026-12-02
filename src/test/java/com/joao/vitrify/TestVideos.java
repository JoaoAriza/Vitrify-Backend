package com.joao.vitrify;

import com.joao.vitrify.showcase.video.VideoSettings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Vídeos de verdade para os testes de upload, gerados pelo FFmpeg da máquina (nada baixado). */
public final class TestVideos {

    private TestVideos() {
    }

    public static boolean ffmpegInstalled(VideoSettings settings) {
        try {
            run(List.of(settings.ffmpegCommand(), "-version"));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** MP4 H.264 640×360 com som (o upload tem que tirar o som). */
    public static byte[] mp4(VideoSettings settings, Path dir, int seconds) {
        try {
            Files.createDirectories(dir);
            Path out = dir.resolve("teste-" + System.nanoTime() + ".mp4");
            run(List.of(settings.ffmpegCommand(), "-v", "error", "-y",
                    "-f", "lavfi", "-i", "testsrc=size=640x360:rate=25",
                    "-f", "lavfi", "-i", "sine=frequency=440",
                    "-t", Integer.toString(seconds), "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset", "ultrafast",
                    "-c:a", "aac", "-shortest", out.toString()));
            byte[] bytes = Files.readAllBytes(out);
            Files.deleteIfExists(out);
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Os tipos das trilhas do arquivo ("video", "audio"…), pelo ffprobe. */
    public static List<String> streamTypes(VideoSettings settings, Path file) {
        String out = run(List.of(settings.ffprobeCommand(), "-v", "error", "-show_entries", "stream=codec_type",
                "-of", "csv=p=0", file.toString()));
        return Arrays.stream(out.split("\\R")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static String run(List<String> command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IllegalStateException("falhou: " + command.getFirst() + "\n" + output);
            }
            return output;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
