package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import com.renaser.crm.renaser_crm.shared.ports.BienvenidaDe;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Spec 044, C-06: fija lo que hoy hace {@link EnvioBienvenida} para poder extraer el «paso con respaldo» sin cambiarlo.
 * Verde antes y después de la extracción: libre con la ventana abierta, plantilla de respaldo con la cerrada, sin plantilla
 * {@code SUPRIMIDO}, reintento acotado y calendario de contacto.
 */
class EnvioBienvenidaCaracterizacionTest {

    private static final int MAX_INTENTOS = 3;
    // Relativo a «ahora»: con una fecha fija, pasadas 24 h el calendario da la fila por vencida (VENCE_TRAS) y la
    // prueba falla sola al día siguiente.
    private static final Instant MOMENTO = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private BienvenidaDe bienvenidas;
    private EnlacesDeArchivos enlaces;
    private MensajeriaSaliente mensajeria;
    private EnvioBienvenida envio;

    @BeforeEach
    void preparar() {
        bienvenidas = mock(BienvenidaDe.class);
        enlaces = mock(EnlacesDeArchivos.class);
        mensajeria = mock(MensajeriaSaliente.class);
        StaticListableBeanFactory fabrica = new StaticListableBeanFactory();
        fabrica.addBean("bienvenidas", bienvenidas);
        fabrica.addBean("enlaces", enlaces);
        SchedulingProperties propiedades = new SchedulingProperties(30, MAX_INTENTOS, new SchedulingProperties.Supresion(true, true));
        envio = new EnvioBienvenida(fabrica.getBeanProvider(BienvenidaDe.class),
                new EnvioDePasoConRespaldo(fabrica.getBeanProvider(EnlacesDeArchivos.class), mensajeria, propiedades));
    }

    private static BienvenidaDe.Paso texto(String respaldo) {
        return new BienvenidaDe.Paso(1, "TEXTO", "Hola, bienvenida", null, null, null, respaldo);
    }

    private static BienvenidaDe.Paso imagen(String respaldo) {
        return new BienvenidaDe.Paso(1, "IMAGEN", "Mira esto", "bienvenida/a.png", "a.png", "image/png", respaldo);
    }

    private void conPaso(BienvenidaDe.Paso paso) {
        given(bienvenidas.para(any(), any())).willReturn(Optional.of(new BienvenidaDe.Plan(true, List.of(paso))));
    }

    private static EnvioProgramadoEntity fila(int intentosPrevios) {
        EnvioProgramadoEntity fila = new EnvioProgramadoEntity(UUID.fromString("22222222-2222-2222-2222-222222222222"),
                Fixtures.ASISTENTE, Fixtures.DIA, Fixtures.EVENTO, "bienvenida:1", 0, MOMENTO, false);
        for (int i = 0; i < intentosPrevios; i++) {
            fila.diferir("intento previo", Instant.now());
        }
        return fila;
    }

    private EnvioEjecutor.Resultado enviar(EnvioProgramadoEntity fila) {
        return envio.enviar(fila, Fixtures.contexto(), Fixtures.eventConfig());
    }

    private static ResultadoEnvio salio() {
        return new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.1", null, UUID.randomUUID());
    }

    private static ResultadoEnvio rechazo(String motivo) {
        return new ResultadoEnvio(ResultadoEnvio.Estado.RECHAZADO, null, motivo, UUID.randomUUID());
    }

    private static ResultadoEnvio fallo(String motivo) {
        return new ResultadoEnvio(ResultadoEnvio.Estado.FALLIDO, null, motivo, UUID.randomUUID());
    }

    private List<PeticionEnvio> peticiones(int cuantas) {
        ArgumentCaptor<PeticionEnvio> capturador = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria, times(cuantas)).enviar(capturador.capture());
        return capturador.getAllValues();
    }

    @Test
    @DisplayName("con la ventana abierta sale el texto libre, con la clave lógica de la fila")
    void libreConVentanaAbierta() {
        conPaso(texto("bienvenida_respaldo"));
        given(mensajeria.enviar(any())).willReturn(salio());

        EnvioEjecutor.Resultado resultado = enviar(fila(0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(resultado.motivo()).isEqualTo("bienvenida: mensaje libre (ventana de 24 h abierta)");
        PeticionEnvio enviada = peticiones(1).get(0);
        assertThat(enviada.tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(enviada.texto()).isEqualTo("Hola, bienvenida");
        assertThat(enviada.clave()).isEqualTo("agenda:22222222-2222-2222-2222-222222222222:" + MOMENTO.toEpochMilli());
        assertThat(enviada.momento()).isEqualTo(MOMENTO);
    }

    @Test
    @DisplayName("un paso con archivo sale por enlace firmado que vence 7 días después del instante lógico, con el texto de pie")
    void archivoPorEnlaceFirmado() {
        conPaso(imagen(null));
        given(enlaces.enlace("bienvenida/a.png", "image/png", MOMENTO.plus(EnvioDePasoConRespaldo.VIGENCIA_ENLACE)))
                .willReturn("https://crm.example/archivo?firma=1");
        given(mensajeria.enviar(any())).willReturn(salio());

        assertThat(enviar(fila(0)).estado()).isEqualTo(EstadoEnvio.ENVIADO);

        PeticionEnvio enviada = peticiones(1).get(0);
        assertThat(enviada.tipo()).isEqualTo(PeticionEnvio.Tipo.MEDIO);
        assertThat(enviada.medio().enlace()).isEqualTo("https://crm.example/archivo?firma=1");
        assertThat(enviada.texto()).isEqualTo("Mira esto");
    }

    @Test
    @DisplayName("con la ventana cerrada sale la plantilla de respaldo, con otra clave lógica")
    void respaldoConVentanaCerrada() {
        conPaso(texto("bienvenida_respaldo"));
        given(mensajeria.enviar(any())).willReturn(rechazo("VENTANA_CERRADA")).willReturn(salio());

        EnvioEjecutor.Resultado resultado = enviar(fila(0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(resultado.motivo()).isEqualTo("bienvenida: plantilla de respaldo (ventana de 24 h cerrada)");
        List<PeticionEnvio> enviadas = peticiones(2);
        assertThat(enviadas.get(1).tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA);
        assertThat(enviadas.get(1).plantilla()).isEqualTo("bienvenida_respaldo");
        assertThat(enviadas.get(1).clave()).isEqualTo(enviadas.get(0).clave() + ":respaldo");
    }

    @Test
    @DisplayName("el respaldo de un paso con archivo lleva el archivo en el encabezado de la plantilla")
    void respaldoConArchivo() {
        conPaso(imagen("bienvenida_respaldo"));
        given(enlaces.enlace(any(), any(), any())).willReturn("https://crm.example/archivo?firma=1");
        given(mensajeria.enviar(any())).willReturn(rechazo("ventana_24h_cerrada")).willReturn(salio());

        assertThat(enviar(fila(0)).estado()).isEqualTo(EstadoEnvio.ENVIADO);

        assertThat(peticiones(2).get(1).tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA_CON_MEDIO);
    }

    @Test
    @DisplayName("con la ventana cerrada y sin plantilla queda SUPRIMIDO con su motivo y no se manda nada más")
    void sinRespaldoSeSuprime() {
        conPaso(texto(null));
        given(mensajeria.enviar(any())).willReturn(rechazo("131047"));

        EnvioEjecutor.Resultado resultado = enviar(fila(0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.SUPRIMIDO);
        assertThat(resultado.motivo()).startsWith("VENTANA_CERRADA_SIN_PLANTILLA (131047");
        peticiones(1);
    }

    @Test
    @DisplayName("si el canal falla se difiere un número acotado de veces y después queda FALLIDO")
    void reintentoAcotado() {
        conPaso(texto(null));
        given(mensajeria.enviar(any())).willReturn(fallo("proveedor caído"));

        EnvioEjecutor.Resultado primero = enviar(fila(0));
        EnvioEjecutor.Resultado ultimo = enviar(fila(MAX_INTENTOS - 1));

        assertThat(primero.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(ultimo.estado()).isEqualTo(EstadoEnvio.FALLIDO);
        assertThat(ultimo.motivo()).isEqualTo("proveedor caído");
    }

    @Test
    @DisplayName("el calendario de contacto difiere el envío y no cae a la plantilla")
    void calendarioDifiere() {
        conPaso(texto("bienvenida_respaldo"));
        given(mensajeria.enviar(any())).willReturn(rechazo("calendario_fuera_de_horario"));

        EnvioEjecutor.Resultado resultado = enviar(fila(0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(resultado.motivo()).isEqualTo("calendario_fuera_de_horario");
        peticiones(1);
    }

    @Test
    @DisplayName("sin enlace para el archivo se reintenta, sin mandar nada")
    void sinEnlaceSeReintenta() {
        conPaso(imagen(null));
        given(enlaces.enlace(any(), any(), any())).willThrow(new IllegalStateException("sin firma"));

        EnvioEjecutor.Resultado resultado = enviar(fila(0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(resultado.motivo()).contains("sin enlace para el archivo");
        verify(mensajeria, times(0)).enviar(any());
    }

    @Test
    @DisplayName("si el equipo quitó el paso o la bienvenida, queda SUPRIMIDO y no sale nada")
    void pasoQuitado() {
        given(bienvenidas.para(any(), any())).willReturn(Optional.of(new BienvenidaDe.Plan(true, List.of())));

        EnvioEjecutor.Resultado resultado = enviar(fila(0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.SUPRIMIDO);
        assertThat(resultado.motivo()).startsWith("BIENVENIDA_SIN_PASO");
        verify(mensajeria, times(0)).enviar(any());
    }

    @Test
    @DisplayName("una bienvenida ilegible se reintenta como cualquier dato que falta")
    void bienvenidaIlegible() {
        given(bienvenidas.para(any(), any())).willThrow(new IllegalStateException("json roto"));

        EnvioEjecutor.Resultado resultado = enviar(fila(0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(resultado.motivo()).contains("bienvenida ilegible");
    }
}
