package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;
import com.renaser.crm.renaser_crm.shared.ports.LeccionesDe;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;

/** Spec 044, G5, G6, C-08, C-10: qué filas de agenda deja una inscripción confirmada. */
class AgendaLeccionesTest {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    /** Cinco días antes del evento de las pruebas (20 de octubre), 09:00 en Lima. */
    private static final Instant AHORA = Instant.parse("2026-10-15T14:00:00Z");

    private ProgramacionEscritor escritor;
    private EnvioProgramadoRepository agenda;
    private MessagingContextSource contextos;
    private LeccionesDe lecciones;

    private AgendaLecciones agendaDe(Instant ahora) {
        StaticListableBeanFactory fabrica = new StaticListableBeanFactory();
        fabrica.addBean("lecciones", lecciones);
        return new AgendaLecciones(escritor, agenda, contextos, fabrica.getBeanProvider(LeccionesDe.class), LIMA,
                Clock.fixed(ahora, ZoneOffset.UTC));
    }

    @BeforeEach
    void preparar() {
        escritor = mock(ProgramacionEscritor.class);
        agenda = mock(EnvioProgramadoRepository.class);
        contextos = mock(MessagingContextSource.class);
        lecciones = mock(LeccionesDe.class);
        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
    }

    private static LeccionesDe.Paso paso(int orden, int dias, String tipo) {
        return new LeccionesDe.Paso(orden, dias, LocalTime.of(9, 0), tipo, "t", null, null, null, null, null);
    }

    private void plan(LeccionesDe.Paso... pasos) {
        given(lecciones.para(any(), any())).willReturn(Optional.of(new LeccionesDe.Plan(java.util.UUID.randomUUID(), List.of(pasos))));
    }

    private List<Instant> programadas(int n) {
        ArgumentCaptor<Instant> c = ArgumentCaptor.forClass(Instant.class);
        verify(escritor, org.mockito.Mockito.times(n)).programar(any(), any(), any(), any(), eq(0), c.capture(), any());
        return c.getAllValues();
    }

    @Test
    @DisplayName("confirmar programa una fila leccion:<n> por lección, a su día y hora de Lima")
    void unaFilaPorLeccion() {
        plan(paso(1, 1, "LECCION"), paso(2, 3, "LECCION"));

        agendaDe(AHORA).alConfirmar(Fixtures.ASISTENTE, List.of(Fixtures.DIA));

        ArgumentCaptor<String> nombres = ArgumentCaptor.forClass(String.class);
        verify(escritor, org.mockito.Mockito.times(2)).programar(any(), any(), any(), nombres.capture(), eq(0), any(), any());
        assertThat(nombres.getAllValues()).containsExactly("leccion:1", "leccion:2");
        assertThat(programadas(2)).containsExactly(Instant.parse("2026-10-16T14:00:00Z"), Instant.parse("2026-10-18T14:00:00Z"));
    }

    @Test
    @DisplayName("una lección cuya hora ya pasó sale ya, en orden y una por vez")
    void vencidasEnOrden() {
        plan(paso(1, 0, "LECCION"), paso(2, 0, "LECCION"), paso(3, 0, "LECCION"));
        // Son las 15:00 en Lima: las 09:00 de hoy ya pasaron.
        Instant tarde = Instant.parse("2026-10-15T20:00:00Z");

        agendaDe(tarde).alConfirmar(Fixtures.ASISTENTE, List.of(Fixtures.DIA));

        assertThat(programadas(3)).containsExactly(tarde.plusSeconds(1), tarde.plusSeconds(2), tarde.plusSeconds(3));
    }

    @Test
    @DisplayName("sin lecciones encendidas (el puerto no devuelve nada) no se programa nada")
    void apagado() {
        given(lecciones.para(any(), any())).willReturn(Optional.empty());
        agendaDe(AHORA).alConfirmar(Fixtures.ASISTENTE, List.of(Fixtures.DIA));
        verify(escritor, never()).programar(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
    }

    @Test
    @DisplayName("si el aviso llega dos veces no se programa otra vez")
    void unaSolaVez() {
        plan(paso(1, 1, "LECCION"));
        given(agenda.existsByAsistenteIdAndPlantillaStartingWith(Fixtures.ASISTENTE, "leccion:")).willReturn(true);
        agendaDe(AHORA).alConfirmar(Fixtures.ASISTENTE, List.of(Fixtures.DIA));
        verify(escritor, never()).programar(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
    }

    @Test
    @DisplayName("un evento que ya terminó antes de inscribirse no genera nada")
    void eventoTerminado() {
        plan(paso(1, 1, "LECCION"), paso(2, 0, "PEDIDO_RESUMEN"));
        agendaDe(Instant.parse("2026-10-25T14:00:00Z")).alConfirmar(Fixtures.ASISTENTE, List.of(Fixtures.DIA));
        verify(escritor, never()).programar(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
    }

    @Test
    @DisplayName("el pedido de resumen sale 3 horas después del fin del último día")
    void pedidoDeResumen() {
        plan(paso(1, 0, "PEDIDO_RESUMEN"));
        agendaDe(AHORA).alConfirmar(Fixtures.ASISTENTE, List.of(Fixtures.DIA));
        // El evento acaba el 20 de octubre a las 18:00 de Lima = 23:00 UTC; 3 horas después, 02:00 UTC del 21.
        assertThat(programadas(1)).containsExactly(Instant.parse("2026-10-21T02:00:00Z"));
    }

    @Test
    @DisplayName("la fila se nombra por su orden y se lee de vuelta")
    void nombreDeLaFila() {
        assertThat(AgendaLecciones.plantilla(4)).isEqualTo("leccion:4");
        assertThat(AgendaLecciones.orden("leccion:4")).hasValue(4);
        assertThat(AgendaLecciones.orden("bienvenida:4")).isEmpty();
        assertThat(AgendaLecciones.orden("leccion:x")).isEmpty();
    }
}
