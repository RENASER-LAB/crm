package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;
import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones;
import com.renaser.crm.renaser_crm.shared.ports.LeccionesDe;

/** Spec 044, G5, A-03: al responder la pregunta, la lección siguiente (y solo ella) pasa a salir ya. */
class LiberarLeccionSiguienteTest {

    private static final Instant AHORA = Instant.parse("2026-11-27T15:00:00Z");
    private static final String TELEFONO = "+51987654321";

    private AvanceDeLecciones avance;
    private LeccionesDe lecciones;
    private EnvioProgramadoRepository agenda;
    private LiberarLeccionSiguiente liberar;

    @BeforeEach
    void preparar() {
        avance = mock(AvanceDeLecciones.class);
        lecciones = mock(LeccionesDe.class);
        agenda = mock(EnvioProgramadoRepository.class);
        StaticListableBeanFactory fabrica = new StaticListableBeanFactory();
        fabrica.addBean("avance", avance);
        fabrica.addBean("lecciones", lecciones);
        liberar = new LiberarLeccionSiguiente(fabrica.getBeanProvider(AvanceDeLecciones.class), fabrica.getBeanProvider(LeccionesDe.class), agenda,
                Clock.fixed(AHORA, ZoneOffset.UTC));
    }

    private static EnvioProgramadoEntity fila(int orden, Instant cuando) {
        return new EnvioProgramadoEntity(UUID.randomUUID(), Fixtures.ASISTENTE, Fixtures.DIA, Fixtures.EVENTO, "leccion:" + orden, 0, cuando, false);
    }

    private void tipo(int orden, String tipo) {
        given(lecciones.paso(any(), any(), eq(orden))).willReturn(Optional.of(
                new LeccionesDe.Paso(orden, 1, LocalTime.of(9, 0), tipo, "x\n\n¿y?", null, null, null, null, null)));
    }

    @Test
    @DisplayName("al responder la lección 1 sale ya la lección 2, no la 3")
    void liberaSoloLaSiguiente() {
        given(avance.responder(TELEFONO, AHORA)).willReturn(List.of(new AvanceDeLecciones.Respondida(Fixtures.ASISTENTE, 1)));
        EnvioProgramadoEntity dos = fila(2, AHORA.plusSeconds(86_400)), tres = fila(3, AHORA.plusSeconds(172_800));
        given(agenda.findByAsistenteIdAndPlantillaStartingWithAndEstadoIn(eq(Fixtures.ASISTENTE), eq("leccion:"), any()))
                .willReturn(List.of(tres, dos));
        tipo(2, "LECCION");
        tipo(3, "LECCION");

        assertThat(liberar.alResponder(TELEFONO)).isEqualTo(1);

        assertThat(dos.getSendAt()).isEqualTo(AHORA);
        assertThat(tres.getSendAt()).isEqualTo(AHORA.plusSeconds(172_800));
    }

    @Test
    @DisplayName("el pedido de resumen no se adelanta: sale por la hora del evento")
    void noAdelantaElPedido() {
        given(avance.responder(TELEFONO, AHORA)).willReturn(List.of(new AvanceDeLecciones.Respondida(Fixtures.ASISTENTE, 1)));
        EnvioProgramadoEntity pedido = fila(2, AHORA.plusSeconds(86_400));
        given(agenda.findByAsistenteIdAndPlantillaStartingWithAndEstadoIn(eq(Fixtures.ASISTENTE), eq("leccion:"), any())).willReturn(List.of(pedido));
        tipo(2, "PEDIDO_RESUMEN");

        assertThat(liberar.alResponder(TELEFONO)).isZero();
        assertThat(pedido.getSendAt()).isEqualTo(AHORA.plusSeconds(86_400));
    }

    @Test
    @DisplayName("sin lecciones enviadas sin respuesta no libera nada (repetir el aviso no hace nada)")
    void sinPendientes() {
        given(avance.responder(TELEFONO, AHORA)).willReturn(List.of());
        assertThat(liberar.alResponder(TELEFONO)).isZero();
        org.mockito.Mockito.verifyNoInteractions(agenda);
    }
}
