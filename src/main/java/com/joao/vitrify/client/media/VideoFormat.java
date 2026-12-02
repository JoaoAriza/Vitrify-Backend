package com.joao.vitrify.client.media;

import java.util.Optional;
import java.util.Set;

/**
 * Vídeo pelos magic bytes (o Content-Type e a extensão vêm do navegador e não provam nada):
 * MP4/MOV (caixa ISO BMFF no início: ftyp, ou moov/mdat/free/wide/skip em arquivos de
 * câmera mais antigos) e WebM/Matroska (cabeçalho EBML). Quem confirma que é vídeo de verdade
 * é o ffprobe, depois.
 */
enum VideoFormat {
    MP4,
    WEBM;

    private static final Set<String> ISO_BOXES = Set.of("ftyp", "moov", "mdat", "free", "wide", "skip");

    static Optional<VideoFormat> detect(byte[] head) {
        if (head.length >= 4 && (head[0] & 0xFF) == 0x1A && (head[1] & 0xFF) == 0x45 && (head[2] & 0xFF) == 0xDF
                && (head[3] & 0xFF) == 0xA3) {
            return Optional.of(WEBM);
        }
        if (head.length >= 8) {
            String box = new String(head, 4, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            if (ISO_BOXES.contains(box)) {
                return Optional.of(MP4);
            }
        }
        return Optional.empty();
    }
}
