package com.joao.vitrify.showcase.video;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Um processo do FFmpeg/ffprobe. O stderr é drenado numa thread à parte (senão o buffer
 * do SO enche e o FFmpeg trava) e o final dele fica guardado para a mensagem de erro.
 */
final class FfmpegProcess implements AutoCloseable {

    private static final int ERROR_TAIL_CHARS = 1500;

    /** Processos vivos: no Windows o filho não morre com o pai, então o shutdown mata estes. */
    private static final Set<Process> LIVE = ConcurrentHashMap.newKeySet();

    private final Process process;
    private final StringBuilder stderr = new StringBuilder();
    private final Thread stderrReader;
    private final String program;

    private FfmpegProcess(Process process, String program) {
        this.process = process;
        this.program = program;
        LIVE.add(process);
        this.stderrReader = Thread.ofPlatform().daemon().name("ffmpeg-stderr").start(this::drainStderr);
    }

    /** Encerra todo FFmpeg ainda rodando (shutdown do app no meio de um vídeo). */
    static void killAll() {
        LIVE.forEach(Process::destroyForcibly);
        LIVE.clear();
    }

    static FfmpegProcess start(List<String> command) {
        try {
            return new FfmpegProcess(new ProcessBuilder(command).start(), command.getFirst());
        } catch (IOException e) {
            throw new VideoException("Não foi possível executar \"" + command.getFirst()
                    + "\". Instale o FFmpeg completo (winget install Gyan.FFmpeg) e confira FFMPEG_PATH no .env.", e);
        }
    }

    /** Roda até o fim e devolve o stdout. Falha (código ≠ 0 ou tempo esgotado) vira VideoException. */
    static String run(List<String> command, Duration timeout) {
        try (FfmpegProcess p = start(command)) {
            p.process.getOutputStream().close();
            byte[] out = p.process.getInputStream().readAllBytes();
            p.awaitSuccess(timeout);
            return new String(out, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new VideoException("Falha de E/S ao executar " + command.getFirst(), e);
        }
    }

    OutputStream stdin() {
        return process.getOutputStream();
    }

    void awaitSuccess(Duration timeout) {
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new VideoException(program + " passou de " + timeout.toMinutes() + " min e foi interrompido.");
            }
            stderrReader.join(Duration.ofSeconds(5));
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new VideoException("Geração do vídeo interrompida.", e);
        }
        if (process.exitValue() != 0) {
            throw new VideoException(program + " falhou (código " + process.exitValue() + "): " + errorTail());
        }
    }

    String errorTail() {
        synchronized (stderr) {
            String text = stderr.toString().strip();
            return text.length() <= ERROR_TAIL_CHARS ? text : "…" + text.substring(text.length() - ERROR_TAIL_CHARS);
        }
    }

    private void drainStderr() {
        try (InputStream err = process.getErrorStream()) {
            byte[] buffer = new byte[4096];
            int n;
            while ((n = err.read(buffer)) > 0) {
                synchronized (stderr) {
                    stderr.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
                    if (stderr.length() > ERROR_TAIL_CHARS * 4) {
                        stderr.delete(0, stderr.length() - ERROR_TAIL_CHARS * 2);
                    }
                }
            }
        } catch (IOException ignored) {
            // processo encerrado
        }
    }

    @Override
    public void close() {
        if (process.isAlive()) {
            process.destroyForcibly();
        }
        LIVE.remove(process);
    }
}
