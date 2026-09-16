package com.renaser.crm.renaser_crm.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * El PNG que sale de aquí acaba en un correo y se lee con la cámara de la puerta. Lo único que
 * de verdad importa es que <b>lo que entra es lo que se lee</b>: un QR que se dibuja bonito pero
 * devuelve otro token deja a alguien fuera.
 */
class QrPngTest {

    /** Token real de 289 caracteres: el tamaño que el ticket tiene de verdad. */
    private static final String TOKEN =
            "eyJ2IjoxLCJ0IjoiNmE5OTQwMjgtMTFmNC00NzMxLThiMmMtZjhkMGM1MTJhYmY3IiwiYSI6ImZhNWI0"
            + "MjhjLTA1M2MtNDZmZi04YTBhLWEwZTdhNmM1MTIxOSIsImQiOiIxNzVjZGFmMy04MjFlLTRlNzQtYWNi"
            + "NC1hODAwNDE5ZjhlODEiLCJlIjoxNzg5NjEwNDAwfQ.aOgAISYRLI0X6Af6v1NYfwC0JEDJBSUw2jShO"
            + "NI5wIGTYHw4Vz0IU6Y-zTf1C-It1ReKUBy-vO1dYRa3SIrOBw";

    private final QrPng qr = new QrPng();

    @Test
    @DisplayName("el token que entra es exactamente el que se lee del PNG")
    void loQueEntraEsLoQueSeLee() throws Exception {
        assertThat(leer(qr.de(TOKEN))).isEqualTo(TOKEN);
    }

    @Test
    @DisplayName("es un PNG de verdad, no bytes sueltos")
    void esUnPngValido() throws IOException {
        byte[] png = qr.de(TOKEN);

        assertThat(png).hasSizeGreaterThan(100);
        // Firma PNG: 89 50 4E 47. Es lo que mira un cliente de correo antes de pintarlo.
        assertThat(png[0] & 0xFF).isEqualTo(0x89);
        assertThat(new String(png, 1, 3, java.nio.charset.StandardCharsets.US_ASCII))
                .isEqualTo("PNG");
        assertThat(ImageIO.read(new ByteArrayInputStream(png))).isNotNull();
    }

    @Test
    @DisplayName("sin token no hay imagen, y no se revienta")
    void sinTokenDevuelveNulo() {
        assertThat(qr.de(null)).isNull();
        assertThat(qr.de("")).isNull();
        assertThat(qr.de("   ")).isNull();
    }

    @Test
    @DisplayName("un token imposible de codificar avisa en vez de devolver un PNG roto")
    void tokenDesmesuradoFalla() {
        assertThatThrownBy(() -> qr.de("x".repeat(10_000)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("QR");
    }

    private static String leer(byte[] png) throws IOException, NotFoundException {
        BufferedImage imagen = ImageIO.read(new ByteArrayInputStream(png));
        BinaryBitmap mapa = new BinaryBitmap(
                new HybridBinarizer(new BufferedImageLuminanceSource(imagen)));
        return new MultiFormatReader().decode(mapa).getText();
    }
}
