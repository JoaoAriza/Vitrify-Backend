package com.joao.vitrify.client.photo;

import com.joao.vitrify.shared.error.ApiException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Map;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Foto enviada → JPEG novo (HANDOFF §4.3):
 * <ol>
 *   <li>formato pelos magic bytes (JPEG, PNG ou WebP);</li>
 *   <li>dimensões lidas do cabeçalho ANTES de decodificar — barra "bomba de descompressão"
 *       (um PNG de poucos KB que vira 50.000×50.000 pixels na memória);</li>
 *   <li>decodifica aplicando a orientação EXIF (foto de celular não fica deitada),
 *       reduz para no máximo 1920 px e achata transparência sobre branco;</li>
 *   <li>re-encoda em JPEG do zero: EXIF (inclusive GPS), ICC e qualquer payload anexado
 *       ao arquivo original ficam para trás.</li>
 * </ol>
 */
@Component
public class PhotoProcessor {

    public static final long MAX_BYTES = 5L * 1024 * 1024;
    public static final int MAX_SIDE = 1920;
    static final long MAX_PIXELS = 40_000_000L;
    private static final float JPEG_QUALITY = 0.86f;

    public PhotoProcessor() {
        // Registra o leitor de WebP (TwelveMonkeys) mesmo se o ImageIO já foi
        // inicializado por outro classloader antes.
        ImageIO.scanForPlugins();
    }

    /** Resultado: bytes do JPEG novo e as dimensões finais. */
    public record Processed(byte[] jpeg, int width, int height) {
    }

    public Processed process(byte[] original) {
        return process(original, MAX_SIDE);
    }

    /** O mesmo, reduzindo para no máximo {@code maxSide} px (as fotos da galeria são menores). */
    public Processed process(byte[] original, int maxSide) {
        if (original.length == 0) {
            throw invalid("Envie uma imagem.");
        }
        if (original.length > MAX_BYTES) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "A foto pode ter no máximo 5 MB.",
                    Map.of("photo", "A foto pode ter no máximo 5 MB."));
        }
        if (ImageFormat.detect(original).isEmpty()) {
            throw invalid("Formato não suportado. Envie JPEG, PNG ou WebP.");
        }

        checkDimensions(original);

        try {
            var builder = Thumbnails.of(new ByteArrayInputStream(original));
            BufferedImage decoded = builder.scale(1.0).useExifOrientation(true).asBufferedImage();
            BufferedImage resized = fitWithin(decoded, maxSide);
            BufferedImage rgb = flattenOnWhite(resized);
            return new Processed(encodeJpeg(rgb), rgb.getWidth(), rgb.getHeight());
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException api) {
                throw api;
            }
            throw invalid("Não foi possível ler a imagem. O arquivo pode estar corrompido.");
        }
    }

    private static void checkDimensions(byte[] bytes) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw invalid("Não foi possível ler a imagem. O arquivo pode estar corrompido.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                long width = reader.getWidth(0);
                long height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width * height > MAX_PIXELS) {
                    throw invalid("Imagem grande demais (máximo de 40 megapixels).");
                }
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw invalid("Não foi possível ler a imagem. O arquivo pode estar corrompido.");
        }
    }

    private static BufferedImage fitWithin(BufferedImage image, int maxSide) throws IOException {
        if (Math.max(image.getWidth(), image.getHeight()) <= maxSide) {
            return image; // nunca amplia
        }
        return Thumbnails.of(image).size(maxSide, maxSide).keepAspectRatio(true).asBufferedImage();
    }

    /** JPEG não tem transparência: o fundo transparente de um PNG viraria preto. */
    private static BufferedImage flattenOnWhite(BufferedImage image) {
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return rgb;
    }

    private static byte[] encodeJpeg(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(output);
            ImageWriteParam params = writer.getDefaultWriteParam();
            params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            params.setCompressionQuality(JPEG_QUALITY);
            writer.write(null, new IIOImage(image, null, null), params);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message, Map.of("photo", message));
    }
}
