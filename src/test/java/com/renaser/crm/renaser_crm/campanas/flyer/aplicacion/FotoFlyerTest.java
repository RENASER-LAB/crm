package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** El tipo de la foto por sus primeros bytes y por qué se rechaza (specs/003, T030). */
class FotoFlyerTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1};
    static final byte[] WEBP = ascii("RIFF$\u0000\u0000\u0000WEBPVP8 ");

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    @DisplayName("los tres tipos válidos se reconocen por su firma")
    void validos() {
        assertThat(FotoFlyer.tipoPorFirma(PNG)).contains("image/png");
        assertThat(FotoFlyer.tipoPorFirma(JPEG)).contains("image/jpeg");
        assertThat(FotoFlyer.tipoPorFirma(WEBP)).contains("image/webp");
    }

    @Test
    @DisplayName("un PDF renombrado a .png no pasa, y se dice que es un PDF")
    void pdfRenombrado() {
        byte[] pdf = ascii("%PDF-1.7\n%âãÏÓ\n1 0 obj");
        assertThat(FotoFlyer.tipoPorFirma(pdf)).isEmpty();
        assertThat(FotoFlyer.porQueNo(pdf)).startsWith("Es un PDF");
    }

    @Test
    @DisplayName("una foto HEIC del iPhone no pasa, y se dice cómo arreglarlo")
    void heic() {
        byte[] heic = ascii("\u0000\u0000\u0000\u0018ftypheic\u0000\u0000\u0000\u0000mif1heic");
        assertThat(FotoFlyer.tipoPorFirma(heic)).isEmpty();
        assertThat(FotoFlyer.porQueNo(heic)).contains("HEIC").contains("JPEG");
    }

    @Test
    @DisplayName("un RIFF que no es WebP (un WAV), un GIF o unos pocos bytes no pasan")
    void otros() {
        assertThat(FotoFlyer.tipoPorFirma(ascii("RIFF$\u0000\u0000\u0000WAVEfmt "))).isEmpty();
        assertThat(FotoFlyer.tipoPorFirma(ascii("GIF89a\u0001\u0000\u0001\u0000"))).isEmpty();
        assertThat(FotoFlyer.tipoPorFirma(new byte[] {(byte) 0x89, 'P'})).isEmpty();
        assertThat(FotoFlyer.tipoPorFirma(ascii("RIFF"))).isEmpty();
        assertThat(FotoFlyer.porQueNo(ascii("GIF89a"))).contains("PNG, JPEG ni WebP").contains("no su nombre");
    }

    @Test
    @DisplayName("la clave sale del contenido: la misma foto, la misma clave, bajo campanas/<campaña>/flyer/")
    void clave() {
        UUID campana = UUID.fromString("0190a1b2-0000-7000-8000-000000000001");
        String clave = FotoFlyer.clave(campana, PNG, "image/png");
        assertThat(clave).matches("campanas/" + campana + "/flyer/foto-[0-9a-f]{16}\\.png");
        assertThat(FotoFlyer.clave(campana, PNG, "image/png")).isEqualTo(clave);
        assertThat(FotoFlyer.clave(campana, JPEG, "image/jpeg")).endsWith(".jpg").isNotEqualTo(clave);
        assertThat(FotoFlyer.clave(campana, WEBP, "image/webp")).endsWith(".webp");
    }

    @Test
    @DisplayName("el peso se redondea hacia arriba: 7 MB y 1 byte no parecen 7 MB")
    void peso() {
        assertThat(FotoFlyer.mb(7_340_033)).isEqualTo("7.1 MB");
        assertThat(FotoFlyer.mb(1_048_576)).isEqualTo("1.0 MB");
        assertThat(FotoFlyer.mb(1)).isEqualTo("0.1 MB");
    }
}
