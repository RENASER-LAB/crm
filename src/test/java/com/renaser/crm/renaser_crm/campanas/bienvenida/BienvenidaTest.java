package com.renaser.crm.renaser_crm.campanas.bienvenida;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.campanas.bienvenida.PasoBienvenida.Archivo;
import com.renaser.crm.renaser_crm.campanas.bienvenida.PasoBienvenida.Tipo;

/** Las reglas de la bienvenida (specs/019), sin Spring: pasos válidos para WhatsApp, en orden y de 1 a 5. */
class BienvenidaTest {

    private static final long MB = 1024L * 1024;

    @Test
    void unVideoYUnTextoEnOrdenAntesDeLaEntradaPorDefecto() {
        Bienvenida b = new Bienvenida(UUID.randomUUID(), Bienvenida.Dueno.CAMPANA, UUID.randomUUID(), null, List.of(
                new PasoBienvenida(2, Tipo.TEXTO, "¡Bienvenida al taller!", null, null),
                new PasoBienvenida(1, Tipo.VIDEO, "Mira esto", video(10 * MB), "bienvenida_video")));

        assertThat(b.orden()).isEqualTo(Bienvenida.Orden.ANTES_DE_LA_ENTRADA);
        assertThat(b.pasos()).extracting(PasoBienvenida::tipo).containsExactly(Tipo.VIDEO, Tipo.TEXTO);
        assertThat(b.pasos().getFirst().plantillaRespaldo()).isEqualTo("bienvenida_video");
    }

    @Test
    void losLimitesDeWhatsAppSeRespetanAlGuardar() {
        assertThatThrownBy(() -> new PasoBienvenida(1, Tipo.VIDEO, null, video(17 * MB), null))
                .hasMessageContaining("16 MB");
        assertThatThrownBy(() -> new PasoBienvenida(1, Tipo.IMAGEN, null, new Archivo("k", "a.gif", "image/gif", MB), null))
                .hasMessageContaining("formato");
        assertThatThrownBy(() -> new PasoBienvenida(1, Tipo.DOCUMENTO, null, null, null))
                .hasMessageContaining("Falta el archivo");
        assertThat(new PasoBienvenida(1, Tipo.DOCUMENTO, null,
                new Archivo("k", "guia.pdf", "application/pdf", 90 * MB), null).archivo().nombre()).isEqualTo("guia.pdf");
    }

    @Test
    void unTextoNecesitaTextoYNoLlevaArchivo() {
        assertThatThrownBy(() -> new PasoBienvenida(1, Tipo.TEXTO, "  ", null, null)).hasMessageContaining("texto");
        assertThatThrownBy(() -> new PasoBienvenida(1, Tipo.TEXTO, "Hola", video(MB), null))
                .hasMessageContaining("no lleva archivo");
        assertThatThrownBy(() -> new PasoBienvenida(1, Tipo.TEXTO, "x".repeat(1025), null, null))
                .hasMessageContaining("1024");
    }

    @Test
    void deUnoACincoMensajesSinHuecos() {
        UUID dueno = UUID.randomUUID();
        assertThatThrownBy(() -> new Bienvenida(UUID.randomUUID(), Bienvenida.Dueno.EVENTO, dueno, null, List.of()))
                .hasMessageContaining("de 1 a 5");
        assertThatThrownBy(() -> new Bienvenida(UUID.randomUUID(), Bienvenida.Dueno.EVENTO, dueno, null, List.of(
                new PasoBienvenida(1, Tipo.TEXTO, "a", null, null), new PasoBienvenida(3, Tipo.TEXTO, "b", null, null))))
                .hasMessageContaining("sin huecos");
        assertThatThrownBy(() -> new PasoBienvenida(6, Tipo.TEXTO, "a", null, null)).hasMessageContaining("de 1 a 5");
    }

    private static Archivo video(long bytes) {
        return new Archivo("bienvenidas/x/video.mp4", "video.mp4", "video/mp4", bytes);
    }
}
