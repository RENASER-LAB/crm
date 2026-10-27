package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

class ReglasSupresionTest {

    private static final EventConfig CONFIG = Fixtures.eventConfig();

    private final ReglasSupresion reglas = conReglas(true, true);

    private static ReglasSupresion conReglas(boolean recordatorio, boolean encuesta) {
        return new ReglasSupresion(new SchedulingProperties(30, 5,
                new SchedulingProperties.Supresion(recordatorio, encuesta)));
    }

    /**
     * La regla del contrato ({@code docs/P1-canal-y-agenda.md}). Es semánticamente rara —lo
     * natural sería recordar precisamente a quien confirmó— pero se implementa tal cual y se
     * deja documentada, no se «corrige» por intuición.
     */
    @Test
    @DisplayName("CONFIRMADO suprime el recordatorio mas lejano (el -2 h del contrato)")
    void confirmadoSuprimeElRecordatorioLejano() {
        Optional<String> motivo = reglas.motivo(
                fila("recordatorio_evento", -120), CONFIG, Fixtures.contexto(Estado.CONFIRMADO));

        assertThat(motivo).isPresent();
        assertThat(motivo.get()).contains("CONFIRMADO");
    }

    @Test
    @DisplayName("«Confirmo» en la entrada de ese dia suprime su recordatorio lejano aunque la inscripcion siga REGISTRADA")
    void diaConfirmadoSuprimeSuRecordatorioLejano() {
        MessagingContext contexto = conDiasConfirmados(Estado.REGISTRADO, List.of(Fixtures.DIA));

        assertThat(reglas.motivo(fila("recordatorio_evento", -120), CONFIG, contexto)).isPresent();
        assertThat(reglas.motivo(fila("recordatorio_evento", -60), CONFIG, contexto)).isEmpty();
    }

    @Test
    @DisplayName("confirmar otro dia no suprime el recordatorio de este")
    void otroDiaConfirmadoNoSuprime() {
        MessagingContext contexto = conDiasConfirmados(Estado.REGISTRADO, List.of(UUID.randomUUID()));

        assertThat(reglas.motivo(fila("recordatorio_evento", -120), CONFIG, contexto)).isEmpty();
    }

    private static MessagingContext conDiasConfirmados(Estado estado, List<UUID> confirmados) {
        MessagingContext base = Fixtures.contexto(estado);
        return new MessagingContext(base.asistenteId(), base.nombre(), base.telefonoE164(), base.evento(), base.dias(),
                new MessagingContext.Inscripcion(estado, List.of(Fixtures.DIA), confirmados));
    }

    @Test
    @DisplayName("el recordatorio cercano (-1 h) SI se envia a quien confirmo")
    void elRecordatorioCercanoNoSeSuprime() {
        assertThat(reglas.motivo(fila("recordatorio_evento", -60), CONFIG,
                Fixtures.contexto(Estado.CONFIRMADO))).isEmpty();
    }

    /**
     * «El más lejano» y no «120» a propósito: en la demo los offsets son 4 y 3 minutos y la
     * regla tiene que seguir valiendo.
     */
    @Test
    @DisplayName("la regla se expresa por posicion, no por el numero 120: vale tambien en la demo")
    void laReglaValeConOffsetsDeMinutos() {
        EventConfig demo = Fixtures.eventConfig(java.util.List.of(4, 3), 2, 1);

        assertThat(reglas.motivo(fila("recordatorio_evento", -4), demo,
                Fixtures.contexto(Estado.CONFIRMADO))).isPresent();
        assertThat(reglas.motivo(fila("recordatorio_evento", -3), demo,
                Fixtures.contexto(Estado.CONFIRMADO))).isEmpty();
    }

    @Test
    @DisplayName("REGISTRADO recibe todos sus recordatorios")
    void registradoNoSuprimeNada() {
        assertThat(reglas.motivo(fila("recordatorio_evento", -120), CONFIG,
                Fixtures.contexto(Estado.REGISTRADO))).isEmpty();
    }

    @Test
    @DisplayName("NO_SHOW no recibe la encuesta: no se pide feedback de un evento al que no fue")
    void noShowSuprimeLaEncuesta() {
        Optional<String> motivo = reglas.motivo(
                fila("encuesta_post_evento", 60), CONFIG, Fixtures.contexto(Estado.NO_SHOW));

        assertThat(motivo).isPresent();
        assertThat(motivo.get()).contains("NO_SHOW");
    }

    @Test
    @DisplayName("quien asistio si recibe la encuesta")
    void asistioRecibeLaEncuesta() {
        assertThat(reglas.motivo(fila("encuesta_post_evento", 60), CONFIG,
                Fixtures.contexto(Estado.ASISTIO))).isEmpty();
    }

    @Test
    @DisplayName("la regla del NO_SHOW es desactivable: no esta en contracts/ y se deja visible")
    void laReglaDelNoShowSePuedeApagar() {
        assertThat(conReglas(true, false).motivo(fila("encuesta_post_evento", 60), CONFIG,
                Fixtures.contexto(Estado.NO_SHOW))).isEmpty();
    }

    @Test
    @DisplayName("red de seguridad: CANCELADO y BAJA no dejan salir nada, aunque falle la cascada")
    void canceladoYBajaNoDejanSalirNada() {
        assertThat(reglas.motivo(fila("qr_acceso", -30), CONFIG,
                Fixtures.contexto(Estado.CANCELADO))).isPresent();
        assertThat(reglas.motivo(fila("qr_acceso", -30), CONFIG,
                Fixtures.contexto(Estado.BAJA))).isPresent();
    }

    private static EnvioProgramadoEntity fila(String plantilla, int offsetMin) {
        return new EnvioProgramadoEntity(UUID.randomUUID(), Fixtures.ASISTENTE, Fixtures.DIA,
                Fixtures.EVENTO, plantilla, offsetMin, Instant.now(), false);
    }
}
