package com.renaser.crm.renaser_crm.recorridos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.application.EnvioEjecutor;
import com.renaser.crm.renaser_crm.scheduling.application.MensajesLibres;
import com.renaser.crm.renaser_crm.scheduling.application.ReglasSupresion;
import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

/**
 * T033 (spec 012): el calendario de contacto del bot rechaza un envío proactivo con {@code calendario_*}; para la agenda
 * eso no es un fallo del mensaje: se reprograma, y si ya pasó demasiado desde su hora planificada se da por vencido.
 */
class EnvioEjecutorCalendarioTest {
    private MessagingContextSource contextos;
    private EventConfigSource eventos;
    private MensajeriaSaliente mensajeria;
    private MensajesLibres libres;
    private EnvioEjecutor ejecutor;
    private EnvioEjecutor ejecutorConLibres;

    @BeforeEach
    void preparar() {
        contextos = mock(MessagingContextSource.class);
        eventos = mock(EventConfigSource.class);
        mensajeria = mock(MensajeriaSaliente.class);
        libres = mock(MensajesLibres.class);
        SchedulingProperties propiedades = new SchedulingProperties(30, 3, new SchedulingProperties.Supresion(true, true));
        StaticListableBeanFactory fabrica = new StaticListableBeanFactory();
        fabrica.addBean("canal", mock(ChannelPolicy.class));
        fabrica.addBean("info", mock(EventoInfoSource.class));
        ejecutor = new EnvioEjecutor(contextos, eventos, mock(TicketAssetSource.class), new ReglasSupresion(propiedades), mensajeria,
                propiedades, fabrica.getBeanProvider(ChannelPolicy.class), fabrica.getBeanProvider(EventoInfoSource.class));
        ejecutorConLibres = new EnvioEjecutor(contextos, eventos, mock(TicketAssetSource.class), new ReglasSupresion(propiedades),
                mensajeria, propiedades, fabrica.getBeanProvider(ChannelPolicy.class), fabrica.getBeanProvider(EventoInfoSource.class),
                libres);
        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
    }

    private static EnvioProgramadoEntity recordatorio(Instant planificada) {
        return new EnvioProgramadoEntity(UUID.randomUUID(), Fixtures.ASISTENTE, Fixtures.DIA, Fixtures.EVENTO,
                Fixtures.eventConfig().plantillas().recordatorio(), -120, planificada, false);
    }

    private static ResultadoEnvio rechazo(String motivo) {
        return new ResultadoEnvio(ResultadoEnvio.Estado.RECHAZADO, null, motivo, UUID.randomUUID());
    }

    @Test
    @DisplayName("un rechazo del calendario reprograma el envío (DIFERIDO) con el motivo del calendario")
    void reprograma() {
        for (String motivo : new String[] {"calendario_fuera_de_horario", "calendario_tope_persona", "calendario_tope_transaccional"}) {
            given(mensajeria.enviar(any())).willReturn(rechazo("conversacion_rechazo:" + motivo));

            EnvioEjecutor.Resultado r = ejecutor.ejecutar(recordatorio(Instant.now().minus(Duration.ofHours(1))));

            assertThat(r.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
            assertThat(r.motivo()).isEqualTo(motivo);
            assertThat(r.outboxId()).isNotNull();
        }
    }

    @Test
    @DisplayName("si ya pasó más de un día desde su hora planificada, queda SUPRIMIDO con ese motivo")
    void vencido() {
        given(mensajeria.enviar(any())).willReturn(rechazo("conversacion_rechazo:calendario_tope_persona"));

        EnvioEjecutor.Resultado r = ejecutor.ejecutar(recordatorio(Instant.now().minus(Duration.ofHours(25))));

        assertThat(r.estado()).isEqualTo(EstadoEnvio.SUPRIMIDO);
        assertThat(r.motivo()).isEqualTo("calendario_tope_persona");
    }

    @Test
    @DisplayName("otros rechazos no cambian: siguen siendo RECHAZADO con su motivo")
    void otrosRechazosIgual() {
        given(mensajeria.enviar(any())).willReturn(rechazo("conversacion_rechazo:ventana_cerrada"));

        EnvioEjecutor.Resultado r = ejecutor.ejecutar(recordatorio(Instant.now()));

        assertThat(r.estado()).isEqualTo(EstadoEnvio.RECHAZADO);
        assertThat(r.motivo()).isEqualTo("conversacion_rechazo:ventana_cerrada");
    }

    @Test
    @DisplayName("un texto libre retenido por el calendario no se reintenta con la plantilla: se reprograma")
    void textoLibreRetenido() {
        given(libres.redactar(any(), any(), any(), any())).willReturn(Optional.of(new MensajesLibres.Redaccion("Te esperamos", false)));
        given(mensajeria.enviar(any())).willReturn(rechazo("conversacion_rechazo:calendario_fuera_de_horario"));

        EnvioEjecutor.Resultado r = ejecutorConLibres.ejecutar(recordatorio(Instant.now().minus(Duration.ofHours(2))));

        assertThat(r.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(r.motivo()).isEqualTo("calendario_fuera_de_horario");
        // Solo se intentó una vez (el texto); no se probó la plantilla.
        verify(mensajeria, org.mockito.Mockito.times(1)).enviar(any());
    }
}
