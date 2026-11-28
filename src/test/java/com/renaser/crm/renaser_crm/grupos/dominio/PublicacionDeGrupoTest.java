package com.renaser.crm.renaser_crm.grupos.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 044, G1, C-02: lo que vale y lo que no vale en una publicación, con un mensaje en llano por campo. */
class PublicacionDeGrupoTest {

    private static final Instant HORA = Instant.parse("2026-12-01T14:00:00Z");
    private static final UUID PIEZA = UUID.randomUUID();

    private static java.util.Map<String, String> errores(TipoDePublicacion tipo, List<String> redacciones, UUID material, Instant hora) {
        return PublicacionDeGrupo.errores(tipo, redacciones, material, hora);
    }

    @Test
    @DisplayName("un texto con una redacción y sin pieza vale")
    void textoValido() {
        assertThat(errores(TipoDePublicacion.TEXTO, List.of("Hola grupo"), null, HORA)).isEmpty();
    }

    @Test
    @DisplayName("hasta 1 024 letras por redacción: 1 024 vale y 1 025 no")
    void largoDeLaRedaccion() {
        assertThat(errores(TipoDePublicacion.TEXTO, List.of("a".repeat(1024)), null, HORA)).isEmpty();
        assertThat(errores(TipoDePublicacion.TEXTO, List.of("a".repeat(1025)), null, HORA)).containsKey("redacciones");
    }

    @Test
    @DisplayName("de 1 a 3 redacciones, ninguna en blanco")
    void cantidadDeRedacciones() {
        assertThat(errores(TipoDePublicacion.TEXTO, List.of(), null, HORA)).containsKey("redacciones");
        assertThat(errores(TipoDePublicacion.TEXTO, List.of("a", "b", "c", "d"), null, HORA)).containsKey("redacciones");
        assertThat(errores(TipoDePublicacion.TEXTO, List.of("a", " "), null, HORA)).containsKey("redacciones");
        assertThat(errores(TipoDePublicacion.TEXTO, List.of("a", "b", "c"), null, HORA)).isEmpty();
    }

    @Test
    @DisplayName("la imagen y el audio exigen una pieza; el texto no la lleva")
    void piezaSegunElTipo() {
        assertThat(errores(TipoDePublicacion.IMAGEN, List.of("Mira"), null, HORA)).containsKey("materialId");
        assertThat(errores(TipoDePublicacion.AUDIO, List.of("Escucha"), null, HORA)).containsKey("materialId");
        assertThat(errores(TipoDePublicacion.IMAGEN, List.of("Mira"), PIEZA, HORA)).isEmpty();
        assertThat(errores(TipoDePublicacion.TEXTO, List.of("Hola"), PIEZA, HORA)).containsKey("materialId");
    }

    @Test
    @DisplayName("falta la fecha y hora")
    void faltaLaHora() {
        assertThat(errores(TipoDePublicacion.TEXTO, List.of("Hola"), null, null)).containsKey("programadaPara");
    }

    @Test
    @DisplayName("el audio no lleva pie: WhatsApp no admite texto en un audio")
    void elAudioNoLlevaPie() {
        assertThat(TipoDePublicacion.AUDIO.llevaPie()).isFalse();
        assertThat(TipoDePublicacion.IMAGEN.llevaPie()).isTrue();
        assertThat(TipoDePublicacion.TEXTO.llevaPie()).isTrue();
    }

    // ------------------------------------------------------------------ el avance que informa el bot

    private static PublicacionDeGrupo en(EstadoDePublicacion estado) {
        return new PublicacionDeGrupo(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), HORA, TipoDePublicacion.TEXTO,
                List.of("Hola"), null, estado, null, null, null, null, null, "consola", 1);
    }

    private static final Instant DESPUES = HORA.plusSeconds(60);

    @Test
    @DisplayName("ENTREGADA pasa lo programado a entregado y se repite sin cambiar nada")
    void entregada() {
        var nueva = en(EstadoDePublicacion.PROGRAMADA).avanzar(AvanceDePublicacion.ENTREGADA, DESPUES, null).orElseThrow();
        assertThat(nueva.estado()).isEqualTo(EstadoDePublicacion.ENTREGADA);
        assertThat(nueva.entregadaEn()).isEqualTo(DESPUES);
        assertThat(nueva.revision()).isEqualTo(2);
        assertThat(nueva.avanzar(AvanceDePublicacion.ENTREGADA, DESPUES.plusSeconds(5), null)).isEmpty();
    }

    @Test
    @DisplayName("RECORDADA y AVISADA_JEFE solo sellan la hora y piden que ya esté entregada")
    void recordadaYAviso() {
        var entregada = en(EstadoDePublicacion.PROGRAMADA).avanzar(AvanceDePublicacion.ENTREGADA, HORA, null).orElseThrow();
        var recordada = entregada.avanzar(AvanceDePublicacion.RECORDADA, DESPUES, null).orElseThrow();
        assertThat(recordada.estado()).isEqualTo(EstadoDePublicacion.ENTREGADA);
        assertThat(recordada.recordadaEn()).isEqualTo(DESPUES);
        assertThat(recordada.avanzar(AvanceDePublicacion.RECORDADA, DESPUES, null)).isEmpty();
        assertThat(recordada.avanzar(AvanceDePublicacion.AVISADA_JEFE, DESPUES, null).orElseThrow().avisadaJefeEn()).isEqualTo(DESPUES);
        assertThatThrownBy(() -> en(EstadoDePublicacion.PROGRAMADA).avanzar(AvanceDePublicacion.RECORDADA, DESPUES, null))
                .isInstanceOf(PublicacionDeGrupo.TransicionInvalida.class);
    }

    @Test
    @DisplayName("PUBLICADA queda con quien la marcó y no vuelve a ENTREGADA")
    void publicada() {
        var entregada = en(EstadoDePublicacion.ENTREGADA);
        var publicada = entregada.avanzar(AvanceDePublicacion.PUBLICADA, DESPUES, "Ana").orElseThrow();
        assertThat(publicada.estado()).isEqualTo(EstadoDePublicacion.PUBLICADA);
        assertThat(publicada.publicadaPor()).isEqualTo("Ana");
        assertThat(publicada.avanzar(AvanceDePublicacion.PUBLICADA, DESPUES, "Ana")).isEmpty();
        assertThatThrownBy(() -> publicada.avanzar(AvanceDePublicacion.ENTREGADA, DESPUES, null))
                .isInstanceOf(PublicacionDeGrupo.TransicionInvalida.class);
        assertThatThrownBy(() -> en(EstadoDePublicacion.PROGRAMADA).avanzar(AvanceDePublicacion.PUBLICADA, DESPUES, "Ana"))
                .isInstanceOf(PublicacionDeGrupo.TransicionInvalida.class);
    }

    @Test
    @DisplayName("una cancelada no recibe avances")
    void canceladaNoAvanza() {
        assertThatThrownBy(() -> en(EstadoDePublicacion.CANCELADA).avanzar(AvanceDePublicacion.ENTREGADA, DESPUES, null))
                .isInstanceOf(PublicacionDeGrupo.TransicionInvalida.class);
    }

    @Test
    @DisplayName("FALLIDA vale desde programada o entregada")
    void fallida() {
        assertThat(en(EstadoDePublicacion.ENTREGADA).avanzar(AvanceDePublicacion.FALLIDA, DESPUES, null).orElseThrow().estado())
                .isEqualTo(EstadoDePublicacion.FALLIDA);
        assertThat(en(EstadoDePublicacion.PROGRAMADA).avanzar(AvanceDePublicacion.FALLIDA, DESPUES, null).orElseThrow().estado())
                .isEqualTo(EstadoDePublicacion.FALLIDA);
    }
}
