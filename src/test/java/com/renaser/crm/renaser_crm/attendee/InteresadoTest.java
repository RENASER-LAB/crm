package com.renaser.crm.renaser_crm.attendee;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Las reglas de un interesado que no necesitan base: la temperatura solo sube. */
class InteresadoTest {

    private static final Instant T0 = Instant.parse("2026-09-24T15:00:00Z");

    private static Interesado tibio() {
        return new Interesado(UUID.randomUUID(), "+51911222333", UUID.randomUUID(),
                InteresadosSink.ORIGEN_MENU, Temperatura.TIBIO, T0);
    }

    @Test
    @DisplayName("la temperatura sube con el origen que la subio, y nunca baja")
    void soloSube() {
        Interesado i = tibio();

        i.contacto(InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS, Temperatura.CALIENTE, "Ana Pérez", T0.plusSeconds(60));
        assertThat(i.getTemperatura()).isEqualTo(Temperatura.CALIENTE);
        assertThat(i.getOrigen()).isEqualTo(InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS);
        assertThat(i.getNombre()).isEqualTo("Ana Pérez");

        i.contacto(InteresadosSink.ORIGEN_CONSULTA, Temperatura.FRIO, null, T0.plusSeconds(120));
        assertThat(i.getTemperatura()).isEqualTo(Temperatura.CALIENTE);
        assertThat(i.getOrigen()).isEqualTo(InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS);
        assertThat(i.getNombre()).isEqualTo("Ana Pérez"); // null no borra el nombre
        assertThat(i.getUltimoContacto()).isEqualTo(T0.plusSeconds(120));
        assertThat(i.getPrimerContacto()).isEqualTo(T0);
    }

    @Test
    @DisplayName("un contacto con hora anterior no retrocede el ultimo contacto")
    void ultimoContactoNoRetrocede() {
        Interesado i = tibio();
        i.contacto(InteresadosSink.ORIGEN_MENU, Temperatura.TIBIO, null, T0.minusSeconds(60));
        assertThat(i.getUltimoContacto()).isEqualTo(T0);
    }

    @Test
    @DisplayName("sin evento la clave es el centinela; convertir solo cuenta la primera vez")
    void claveYConversion() {
        assertThat(Interesado.clave(null)).isEqualTo(Interesado.SIN_EVENTO);
        UUID evento = UUID.randomUUID();
        assertThat(Interesado.clave(evento)).isEqualTo(evento);

        Interesado i = tibio();
        UUID primero = UUID.randomUUID();
        i.convertir(primero, T0.plusSeconds(10));
        i.convertir(UUID.randomUUID(), T0.plusSeconds(20));
        assertThat(i.getAsistenteId()).isEqualTo(primero);
        assertThat(i.getConvertidoEn()).isEqualTo(T0.plusSeconds(10));
    }

    @Test
    @DisplayName("maxima: la mayor de las dos")
    void maxima() {
        assertThat(Temperatura.FRIO.maxima(Temperatura.CALIENTE)).isEqualTo(Temperatura.CALIENTE);
        assertThat(Temperatura.CALIENTE.maxima(Temperatura.TIBIO)).isEqualTo(Temperatura.CALIENTE);
        assertThat(Temperatura.TIBIO.maxima(null)).isEqualTo(Temperatura.TIBIO);
    }
}
