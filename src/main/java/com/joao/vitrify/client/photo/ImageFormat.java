package com.joao.vitrify.client.photo;

import java.util.Optional;

/**
 * Formato pelos magic bytes — o Content-Type e a extensão vêm do navegador e não valem
 * nada como prova (HANDOFF §4.3: "validar magic bytes, não confiar no Content-Type").
 */
public enum ImageFormat {
    JPEG,
    PNG,
    WEBP;

    public static Optional<ImageFormat> detect(byte[] bytes) {
        if (startsWith(bytes, 0xFF, 0xD8, 0xFF)) {
            return Optional.of(JPEG);
        }
        if (startsWith(bytes, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return Optional.of(PNG);
        }
        // RIFF <tamanho:4> WEBP
        if (startsWith(bytes, 'R', 'I', 'F', 'F') && bytes.length >= 12
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    private static boolean startsWith(byte[] bytes, int... signature) {
        if (bytes.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if ((bytes[i] & 0xFF) != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
