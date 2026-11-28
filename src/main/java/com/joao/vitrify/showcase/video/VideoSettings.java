package com.joao.vitrify.showcase.video;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param ffmpeg        FFMPEG_PATH do .env — o FFmpeg completo (winget install Gyan.FFmpeg),
 *                      nunca o que vem com o Playwright (só serve à gravação nativa dele)
 * @param ffprobe       vazio = o ffprobe da mesma pasta do ffmpeg (ou do PATH)
 * @param workerEnabled liga a fila automática (os testes desligam e chamam direto)
 */
@ConfigurationProperties(prefix = "app.video")
public record VideoSettings(String ffmpeg, String ffprobe, boolean workerEnabled) {

    /** Tentativas automáticas (geração + retomadas no boot) antes de desistir: §4.4.1. */
    public static final int MAX_ATTEMPTS = 3;

    public String ffmpegCommand() {
        return ffmpeg == null || ffmpeg.isBlank() ? "ffmpeg" : ffmpeg.trim();
    }

    public String ffprobeCommand() {
        if (ffprobe != null && !ffprobe.isBlank()) {
            return ffprobe.trim();
        }
        String ffmpegCmd = ffmpegCommand();
        if (ffmpegCmd.contains("/") || ffmpegCmd.contains("\\")) {
            Path dir = Path.of(ffmpegCmd).getParent();
            String exe = ffmpegCmd.toLowerCase(java.util.Locale.ROOT).endsWith(".exe") ? "ffprobe.exe" : "ffprobe";
            return dir == null ? exe : dir.resolve(exe).toString();
        }
        return "ffprobe";
    }
}
