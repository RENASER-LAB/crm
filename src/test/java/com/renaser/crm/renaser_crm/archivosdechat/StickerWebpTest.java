package com.renaser.crm.renaser_crm.archivosdechat;

import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.webp;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.webpAnimado;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.InspectorDeArchivos.NoValido;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.StickerWebp;
import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 055: lo que WhatsApp exige de un sticker, por sus bytes. */
class StickerWebpTest {

    /** Hechos con un codificador de verdad. */
    static byte[] deVerdad(String nombre) {
        try (var in = StickerWebpTest.class.getResourceAsStream("/stickers/" + nombre + ".webp")) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void rechaza(String codigo, byte[] b) {
        assertThatThrownBy(() -> StickerWebp.animado(b)).isInstanceOfSatisfying(NoValido.class, e -> assertThat(e.codigo()).isEqualTo(codigo));
    }

    @Test
    @DisplayName("uno fijo, uno sin pérdida y uno animado de verdad pasan, y se sabe cuál se mueve")
    void deVerdad() throws Exception {
        assertThat(StickerWebp.animado(deVerdad("fijo"))).isFalse();
        assertThat(StickerWebp.animado(deVerdad("sin-perdida"))).isFalse();
        assertThat(StickerWebp.animado(deVerdad("animado"))).isTrue();
    }

    @Test
    @DisplayName("cortado en cualquier parte, o con algo de más, no pasa")
    void cortado() {
        for (String n : new String[] {"fijo", "sin-perdida", "animado"}) {
            byte[] b = deVerdad(n);
            for (int largo = 0; largo < b.length; largo++) rechaza("contenido_distinto", Arrays.copyOf(b, largo));
            rechaza("contenido_distinto", Arrays.copyOf(b, b.length + 2));
        }
    }

    @Test
    @DisplayName("sin las sobras queda el sticker entero; a uno cortado o con sobras de otra cosa no lo arregla")
    void sinSobras() throws Exception {
        byte[] b = deVerdad("fijo");
        assertThat(StickerWebp.sinSobras(Arrays.copyOf(b, b.length + 5))).isEqualTo(b);
        assertThat(StickerWebp.sinSobras(b)).isSameAs(b);
        assertThat(StickerWebp.sinSobras(new byte[7])).hasSize(7);
        rechaza("contenido_distinto", StickerWebp.sinSobras(Arrays.copyOf(b, b.length - 5)));
        // Declara menos de lo que ocupa su imagen.
        b[4] -= 2;
        rechaza("contenido_distinto", StickerWebp.sinSobras(b));
    }

    @Test
    @DisplayName("un tamaño que miente en cualquier trozo no pasa ni se sale del archivo")
    void tamanosMentirosos() {
        for (String n : new String[] {"fijo", "sin-perdida", "animado"}) {
            byte[] bueno = deVerdad(n);
            for (int i = 4; i + 4 <= Math.min(bueno.length, 400); i++) {
                byte[] b = bueno.clone();
                b[i] = b[i + 1] = b[i + 2] = b[i + 3] = (byte) 0xff;
                try {
                    StickerWebp.animado(b);
                } catch (NoValido esperado) {
                    // Se rechaza con su motivo; lo que no puede es reventar.
                }
            }
            for (int i : new int[] {4, 16}) {
                byte[] b = bueno.clone();
                b[i] += 2;
                rechaza("contenido_distinto", b);
            }
        }
    }

    @Test
    @DisplayName("un JPG, un PNG, una página o un RIFF de otra cosa no son un sticker")
    void otraCosa() {
        byte[] wav = webp(512, 512, 200);
        System.arraycopy("WAVE".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, wav, 8, 4);
        for (byte[] b : new byte[][] {ArchivosDePrueba.jpeg(512, 512, 3), ArchivosDePrueba.png(512, 512, 8, 6), "<html>".getBytes(), new byte[0], wav}) {
            rechaza("contenido_distinto", b);
        }
    }

    @Test
    @DisplayName("solo 512 × 512, y hasta 100 KB si es fijo o 500 KB si se mueve")
    void medidasYPeso() throws Exception {
        rechaza("sticker_medidas", webp(512, 511, 200));
        rechaza("sticker_medidas", webp(1024, 1024, 200));
        int cabecera = webp(512, 512, 10).length - 10;
        assertThat(StickerWebp.animado(webp(512, 512, StickerWebp.TOPE_FIJO - cabecera))).isFalse();
        rechaza("sticker_pesado", webp(512, 512, StickerWebp.TOPE_FIJO - cabecera + 2));
        assertThat(StickerWebp.animado(webpAnimado(4, 120 * 1024))).isTrue();
        rechaza("sticker_pesado", webpAnimado(5, 120 * 1024));
        // Dice que se mueve pero no trae ningún cuadro: no sirve para pesar más.
        rechaza("contenido_distinto", webpAnimado(0, 0));
    }
}
