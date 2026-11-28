package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones;
import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones.Avance;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.LeccionesDe;
import com.renaser.crm.renaser_crm.shared.ports.PendientesDeLeccion;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Spec 044, G5, G6, C-08, C-09: cómo sale una lección. Ventana abierta: mensaje libre con la pieza y la pregunta; cerrada: plantilla de respaldo;
 * sin respaldo, SUPRIMIDO; el audio sale aparte o queda pendiente; cada envío lleva su propósito.
 */
class EnvioLeccionTest {

    private static final Instant MOMENTO = Instant.parse("2026-10-16T14:00:00Z");

    private LeccionesDe lecciones;
    private PendientesDeLeccion pendientes;
    private AvanceDeLecciones avance;
    private Instant ahora = MOMENTO;
    private MensajeriaSaliente mensajeria;
    private EnvioLeccion envio;

    @BeforeEach
    void preparar() {
        lecciones = mock(LeccionesDe.class);
        pendientes = mock(PendientesDeLeccion.class);
        avance = mock(AvanceDeLecciones.class);
        mensajeria = mock(MensajeriaSaliente.class);
        EnlacesDeArchivos enlaces = (clave, mime, vence) -> "https://crm.example/archivo?clave=" + clave;
        StaticListableBeanFactory fabrica = new StaticListableBeanFactory();
        fabrica.addBean("lecciones", lecciones);
        fabrica.addBean("pendientes", pendientes);
        fabrica.addBean("avance", avance);
        fabrica.addBean("enlaces", enlaces);
        var propiedades = new SchedulingProperties(30, 3, new SchedulingProperties.Supresion(true, true));
        envio = new EnvioLeccion(fabrica.getBeanProvider(LeccionesDe.class), fabrica.getBeanProvider(PendientesDeLeccion.class),
                new EnvioDePasoConRespaldo(fabrica.getBeanProvider(EnlacesDeArchivos.class), mensajeria, propiedades), mensajeria,
                fabrica.getBeanProvider(AvanceDeLecciones.class), new java.time.Clock() {
                    public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
                    public java.time.Clock withZone(java.time.ZoneId z) { return this; }
                    public Instant instant() { return ahora; }
                });
    }

    private static EnvioProgramadoEntity fila() {
        return new EnvioProgramadoEntity(UUID.fromString("44444444-4444-4444-4444-444444444444"), Fixtures.ASISTENTE, Fixtures.DIA,
                Fixtures.EVENTO, "leccion:2", 0, MOMENTO, false);
    }

    private void conPaso(String tipo, String tipoPieza, String respaldo) {
        var paso = new LeccionesDe.Paso(2, 1, LocalTime.of(9, 0), tipo, "Aquí va la clase\n\n¿Qué aprendiste?", tipoPieza,
                tipoPieza == null ? null : "marcas/m/material/a", "a.bin", tipoPieza == null ? null : "audio/ogg", respaldo);
        given(lecciones.paso(any(), any(), org.mockito.ArgumentMatchers.eq(2))).willReturn(Optional.of(paso));
    }

    private EnvioEjecutor.Resultado enviar() {
        return envio.enviar(fila(), Fixtures.contexto(), Fixtures.eventConfig());
    }

    private static ResultadoEnvio salio() {
        return new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.1", null, UUID.randomUUID());
    }

    private static ResultadoEnvio ventanaCerrada() {
        return new ResultadoEnvio(ResultadoEnvio.Estado.RECHAZADO, null, "VENTANA_CERRADA", UUID.randomUUID());
    }

    private List<PeticionEnvio> peticiones(int n) {
        ArgumentCaptor<PeticionEnvio> c = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria, times(n)).enviar(c.capture());
        return c.getAllValues();
    }

    @Test
    @DisplayName("con la ventana abierta sale el texto con la pregunta y el propósito LECCION")
    void textoLibre() {
        conPaso("LECCION", null, null);
        given(mensajeria.enviar(any())).willReturn(salio());

        assertThat(enviar().estado()).isEqualTo(EstadoEnvio.ENVIADO);

        PeticionEnvio p = peticiones(1).get(0);
        assertThat(p.tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(p.texto()).endsWith("¿Qué aprendiste?");
        assertThat(p.proposito()).isEqualTo("LECCION");
        assertThat(p.propositoRef()).isEqualTo("leccion:2");
    }

    @Test
    @DisplayName("una lección con video sale con la pieza por enlace firmado y la pregunta de pie")
    void conVideo() {
        conPaso("LECCION", "VIDEO", null);
        given(mensajeria.enviar(any())).willReturn(salio());

        assertThat(enviar().estado()).isEqualTo(EstadoEnvio.ENVIADO);

        PeticionEnvio p = peticiones(1).get(0);
        assertThat(p.tipo()).isEqualTo(PeticionEnvio.Tipo.MEDIO);
        assertThat(p.medio().enlace()).startsWith("https://crm.example/archivo");
        assertThat(p.texto()).contains("¿Qué aprendiste?");
    }

    @Test
    @DisplayName("con la ventana cerrada sale la plantilla de respaldo y, sin ella, queda SUPRIMIDO")
    void ventanaCerradaConYSinRespaldo() {
        conPaso("LECCION", null, "leccion_aviso");
        given(mensajeria.enviar(any())).willReturn(ventanaCerrada()).willReturn(salio());
        assertThat(enviar().motivo()).contains("plantilla de respaldo");
        assertThat(peticiones(2).get(1).plantilla()).isEqualTo("leccion_aviso");

        conPaso("LECCION", null, null);
        given(mensajeria.enviar(any())).willReturn(ventanaCerrada());
        EnvioEjecutor.Resultado sinRespaldo = enviar();
        assertThat(sinRespaldo.estado()).isEqualTo(EstadoEnvio.SUPRIMIDO);
        assertThat(sinRespaldo.motivo()).startsWith("VENTANA_CERRADA_SIN_PLANTILLA");
    }

    @Test
    @DisplayName("el audio sale sin pie detrás del texto cuando la ventana está abierta")
    void audioConVentanaAbierta() {
        conPaso("LECCION", "AUDIO", "leccion_aviso");
        given(mensajeria.enviar(any())).willReturn(salio());

        assertThat(enviar().estado()).isEqualTo(EstadoEnvio.ENVIADO);

        List<PeticionEnvio> enviadas = peticiones(2);
        assertThat(enviadas.get(0).tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(enviadas.get(1).tipo()).isEqualTo(PeticionEnvio.Tipo.MEDIO);
        assertThat(enviadas.get(1).medio().tipo().deWhatsApp()).isEqualTo("audio");
        assertThat(enviadas.get(1).texto()).as("WhatsApp no admite pie en un audio").isNull();
        assertThat(enviadas.get(1).clave()).endsWith(":audio");
        verify(pendientes, times(0)).dejar(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any());
    }

    @Test
    @DisplayName("el audio con la ventana cerrada sale como plantilla de aviso y queda pendiente hasta que la persona responda")
    void audioConVentanaCerrada() {
        conPaso("LECCION", "AUDIO", "leccion_aviso");
        given(mensajeria.enviar(any())).willReturn(ventanaCerrada()).willReturn(salio());

        assertThat(enviar().estado()).isEqualTo(EstadoEnvio.ENVIADO);

        peticiones(2);
        verify(pendientes).dejar(Fixtures.ASISTENTE, Fixtures.EVENTO, 2, MOMENTO);
    }

    @Test
    @DisplayName("el pedido de resumen lleva su propio propósito")
    void pedidoDeResumen() {
        conPaso("PEDIDO_RESUMEN", null, null);
        given(mensajeria.enviar(any())).willReturn(salio());
        enviar();
        assertThat(peticiones(1).get(0).proposito()).isEqualTo("PEDIDO_RESUMEN");
    }

    @Test
    @DisplayName("si el equipo quitó la lección queda SUPRIMIDO y no sale nada")
    void leccionQuitada() {
        given(lecciones.paso(any(), any(), any(Integer.class))).willReturn(Optional.empty());
        EnvioEjecutor.Resultado r = enviar();
        assertThat(r.estado()).isEqualTo(EstadoEnvio.SUPRIMIDO);
        assertThat(r.motivo()).startsWith("LECCION_SIN_PASO");
        verify(mensajeria, times(0)).enviar(any());
    }

    // ---- A-03: la lección siguiente sale cuando la persona responde la anterior; sin respuesta, recordatorio y luego se sigue ----

    private void conLeccionAnterior() {
        var uno = new LeccionesDe.Paso(1, 0, LocalTime.of(9, 0), "LECCION", "Clase uno\n\n¿Qué te llevas de la uno?", null, null, null, null, "leccion_aviso");
        var dos = new LeccionesDe.Paso(2, 1, LocalTime.of(9, 0), "LECCION", "Aquí va la clase\n\n¿Qué aprendiste?", null, null, null, null, "leccion_aviso");
        given(lecciones.para(any(), any())).willReturn(Optional.of(new LeccionesDe.Plan(UUID.randomUUID(), List.of(uno, dos))));
        given(lecciones.paso(any(), any(), org.mockito.ArgumentMatchers.eq(2))).willReturn(Optional.of(dos));
    }

    @Test
    @DisplayName("A-03: si la persona respondió la anterior, la siguiente sale como mensaje normal y queda anotada como enviada")
    void sigueAlResponder() {
        conLeccionAnterior();
        given(avance.de(Fixtures.ASISTENTE, 1)).willReturn(Optional.of(new Avance(MOMENTO.minusSeconds(600), MOMENTO.minusSeconds(60), null)));
        given(mensajeria.enviar(any())).willReturn(salio());

        assertThat(enviar().estado()).isEqualTo(EstadoEnvio.ENVIADO);

        assertThat(peticiones(1).get(0).tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        verify(avance).enviada(Fixtures.ASISTENTE, 2, MOMENTO);
    }

    @Test
    @DisplayName("A-03: sin respuesta y antes del plazo no sale nada; la fila espera hasta el momento de recordar")
    void esperaSinRespuesta() {
        conLeccionAnterior();
        Instant enviadaUno = MOMENTO.minusSeconds(3600);
        given(avance.de(Fixtures.ASISTENTE, 1)).willReturn(Optional.of(new Avance(enviadaUno, null, null)));

        EnvioEjecutor.Resultado r = enviar();

        assertThat(r.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(r.reintentarEn()).isEqualTo(enviadaUno.plus(RitmoDeLecciones.PARA_RECORDAR));
        verify(mensajeria, times(0)).enviar(any());
    }

    @Test
    @DisplayName("A-03: sin respuesta pasado el plazo se le recuerda la pregunta (una vez) y la fila duerme hasta seguir")
    void recuerdaLaPregunta() {
        conLeccionAnterior();
        ahora = MOMENTO.plus(RitmoDeLecciones.PARA_RECORDAR);
        given(avance.de(Fixtures.ASISTENTE, 1)).willReturn(Optional.of(new Avance(MOMENTO, null, null)));
        given(mensajeria.enviar(any())).willReturn(salio());

        EnvioEjecutor.Resultado r = enviar();

        assertThat(r.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(r.reintentarEn()).isEqualTo(ahora.plus(RitmoDeLecciones.PARA_SEGUIR));
        PeticionEnvio recordatorio = peticiones(1).get(0);
        assertThat(recordatorio.texto()).contains("¿Qué te llevas de la uno?").doesNotContain("Aquí va la clase");
        assertThat(recordatorio.propositoRef()).isEqualTo("leccion:1");
        verify(avance).recordada(Fixtures.ASISTENTE, 1, ahora);
        verify(avance, times(0)).enviada(any(), org.mockito.ArgumentMatchers.anyInt(), any());
    }

    @Test
    @DisplayName("G9: el recordatorio tiene 3 redacciones, estable por persona, y todas terminan en la pregunta")
    void recordatorioConVariantes() {
        assertThat(EnvioLeccion.RECORDATORIOS).hasSize(3).doesNotHaveDuplicates();
        conLeccionAnterior();
        ahora = MOMENTO.plus(RitmoDeLecciones.PARA_RECORDAR);
        given(avance.de(Fixtures.ASISTENTE, 1)).willReturn(Optional.of(new Avance(MOMENTO, null, null)));
        given(mensajeria.enviar(any())).willReturn(salio());
        enviar();
        assertThat(EnvioLeccion.RECORDATORIOS).anyMatch(r -> peticiones(1).get(0).texto().startsWith(r));
    }

    @Test
    @DisplayName("A-03: recordada y sin respuesta, la siguiente sale igual; con la ventana cerrada, como plantilla")
    void sigueSinRespuesta() {
        conLeccionAnterior();
        ahora = MOMENTO.plus(RitmoDeLecciones.PARA_SEGUIR);
        given(avance.de(Fixtures.ASISTENTE, 1)).willReturn(Optional.of(new Avance(MOMENTO.minus(RitmoDeLecciones.PARA_RECORDAR), null, MOMENTO)));
        given(mensajeria.enviar(any())).willReturn(ventanaCerrada()).willReturn(salio());

        EnvioEjecutor.Resultado r = enviar();

        assertThat(r.estado()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(r.motivo()).contains("plantilla de respaldo");
        verify(avance).enviada(Fixtures.ASISTENTE, 2, ahora);
    }
}
