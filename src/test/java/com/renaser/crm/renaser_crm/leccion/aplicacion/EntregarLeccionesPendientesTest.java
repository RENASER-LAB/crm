package com.renaser.crm.renaser_crm.leccion.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.renaser.crm.renaser_crm.leccion.dominio.Leccion;
import com.renaser.crm.renaser_crm.leccion.dominio.TipoDeLeccion;
import com.renaser.crm.renaser_crm.leccion.infraestructura.LeccionesJdbc;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** Spec 044, G5, FR-21, C-09: el audio que esperaba respuesta sale una sola vez, como mensaje libre, cuando la persona escribe. */
class EntregarLeccionesPendientesTest {

    private static final UUID ASISTENTE = UUID.randomUUID();
    private static final UUID CUENTA = UUID.randomUUID();
    private static final String TELEFONO = "+51987654321";

    private LeccionesJdbc repositorio;
    private MensajeriaSaliente mensajeria;
    private EntregarLeccionesPendientes entrega;
    private final List<Leccion> pendientes = new ArrayList<>();

    @BeforeEach
    void preparar() {
        repositorio = mock(LeccionesJdbc.class);
        mensajeria = mock(MensajeriaSaliente.class);
        StaticListableBeanFactory fabrica = new StaticListableBeanFactory();
        fabrica.addBean("enlaces", (EnlacesDeArchivos) (clave, mime, vence) -> "https://crm.example/a?clave=" + clave);
        given(repositorio.asistentesDe(TELEFONO)).willReturn(List.of(ASISTENTE));
        given(repositorio.pendientesDe(ASISTENTE)).willAnswer(i -> List.copyOf(pendientes));
        org.mockito.Mockito.doAnswer(i -> {
            pendientes.removeIf(l -> l.id().equals(i.getArgument(1)));
            return null;
        }).when(repositorio).marcarEntregada(eq(ASISTENTE), any(), any());
        var audio = new LeccionesJdbc.Pieza("AUDIO", "marcas/m/material/a", "a.ogg", "audio/ogg");
        given(repositorio.piezaPorId(any())).willReturn(java.util.Optional.of(audio));
        var transacciones = new org.springframework.transaction.PlatformTransactionManager() {
            public org.springframework.transaction.TransactionStatus getTransaction(org.springframework.transaction.TransactionDefinition d) {
                return new SimpleTransactionStatus();
            }
            public void commit(org.springframework.transaction.TransactionStatus s) {
            }
            public void rollback(org.springframework.transaction.TransactionStatus s) {
            }
        };
        entrega = new EntregarLeccionesPendientes(repositorio, mock(AtribucionSink.class), mensajeria,
                fabrica.getBeanProvider(EnlacesDeArchivos.class), Clock.fixed(Instant.parse("2026-11-27T15:00:00Z"), ZoneOffset.UTC), transacciones);
    }

    private void pendiente(int orden) {
        pendientes.add(new Leccion(UUID.randomUUID(), UUID.randomUUID(), orden, 1, LocalTime.NOON, TipoDeLeccion.LECCION, "Clase", List.of("Hola"),
                "¿Qué aprendiste?", UUID.randomUUID(), "leccion_aviso", true, Instant.EPOCH, 1));
    }

    private static ResultadoEnvio salio() {
        return new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.1", null, UUID.randomUUID());
    }

    @Test
    @DisplayName("entrega el audio pendiente como mensaje libre, sin pie y con su propósito, y llamarlo dos veces no lo duplica")
    void unaSolaVez() {
        pendiente(2);
        given(mensajeria.enviar(any())).willReturn(salio());

        assertThat(entrega.entregar(CUENTA, TELEFONO)).isEqualTo(1);
        assertThat(entrega.entregar(CUENTA, TELEFONO)).as("la segunda vez ya no hay pendientes").isZero();

        ArgumentCaptor<PeticionEnvio> c = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria, times(1)).enviar(c.capture());
        PeticionEnvio p = c.getValue();
        assertThat(p.tipo()).isEqualTo(PeticionEnvio.Tipo.MEDIO);
        assertThat(p.medio().tipo().deWhatsApp()).isEqualTo("audio");
        assertThat(p.texto()).isNull();
        assertThat(p.proposito()).isEqualTo("LECCION");
        assertThat(p.propositoRef()).isEqualTo("leccion:2");
        assertThat(p.cuenta()).isEqualTo(CUENTA);
        assertThat(p.clave()).startsWith("leccion-pendiente:" + ASISTENTE);
    }

    @Test
    @DisplayName("sin pendientes no manda nada")
    void sinPendientes() {
        assertThat(entrega.entregar(CUENTA, TELEFONO)).isZero();
        verify(mensajeria, never()).enviar(any());
    }

    @Test
    @DisplayName("si el envío no sale, el audio sigue pendiente para la próxima respuesta")
    void siFallaSigueEsperando() {
        pendiente(1);
        given(mensajeria.enviar(any())).willReturn(new ResultadoEnvio(ResultadoEnvio.Estado.FALLIDO, null, "proveedor caído", UUID.randomUUID()));
        assertThat(entrega.entregar(CUENTA, TELEFONO)).isZero();
        assertThat(pendientes).hasSize(1);
    }

    @Test
    @DisplayName("si el bot lo acepta y lo deja en su cola (delegado), el audio ya salió de aquí: se marca entregado y no se vuelve a pedir")
    void aceptadoPorElBotEsEntregado() {
        pendiente(2);
        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.DIFERIDO, null, "delegado_pendiente:" + UUID.randomUUID(), UUID.randomUUID()));
        assertThat(entrega.entregar(CUENTA, TELEFONO)).isEqualTo(1);
        assertThat(pendientes).as("nadie más vuelve a preguntar por un envío delegado: queda marcado").isEmpty();
    }

    @Test
    @DisplayName("varios pendientes salen en orden, uno por lección")
    void variosEnOrden() {
        pendiente(1);
        pendiente(3);
        given(mensajeria.enviar(any())).willReturn(salio());
        assertThat(entrega.entregar(CUENTA, TELEFONO)).isEqualTo(2);
        verify(mensajeria, times(2)).enviar(any());
    }
}
