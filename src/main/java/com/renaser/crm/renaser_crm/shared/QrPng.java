package com.renaser.crm.renaser_crm.shared;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Component;

/**
 * Dibuja el token de un ticket como PNG.
 *
 * <p>Espejo en Java de {@code crm-ui/src/app/core/qr/qr-svg.ts}, que es el que pinta el QR en la
 * landing y en {@code /entrada}. Los dos codifican <b>exactamente el mismo token</b>, así que un
 * código leído de un correo y otro leído de la pantalla del móvil son indistinguibles para el
 * escáner de la puerta.
 *
 * <p><b>Corrección {@code M}, no {@code L}.</b> La UI usa {@code L} a propósito: allí el código se
 * mira en la pantalla del propio móvil, una fuente de luz limpia, y lo que de verdad lo degrada es
 * el reescalado de una captura. El del correo tiene otra vida: puede acabar impreso, reenviado o
 * fotografiado desde otra pantalla, y ahí la corrección alta sí paga. Ver la nota de
 * {@code docs/P3-landing-y-entrada.md} §5.
 */
@Component
public class QrPng {

    /** Lado del PNG en píxeles. Suficiente para verlo en un móvil y para imprimirlo. */
    private static final int LADO = 720;
    private static final int MARGEN_MODULOS = 2;

    /**
     * @return PNG con el QR del token, o {@code null} si el token es nulo o vacío.
     * @throws IllegalStateException si ZXing no puede codificarlo, que a estas alturas sólo pasa
     *         si el token creció más allá de lo que cabe en un QR.
     */
    public byte[] de(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            BitMatrix matriz = new QRCodeWriter().encode(token, BarcodeFormat.QR_CODE, LADO, LADO,
                    java.util.Map.of(
                            EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                            EncodeHintType.MARGIN, MARGEN_MODULOS,
                            EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name()));
            BufferedImage imagen = new BufferedImage(matriz.getWidth(), matriz.getHeight(),
                    BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < matriz.getWidth(); x++) {
                for (int y = 0; y < matriz.getHeight(); y++) {
                    imagen.setRGB(x, y, matriz.get(x, y) ? 0x000000 : 0xFFFFFF);
                }
            }
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            ImageIO.write(imagen, "png", salida);
            return salida.toByteArray();
        } catch (WriterException | IOException e) {
            throw new IllegalStateException("No se pudo dibujar el QR del ticket", e);
        }
    }
}
