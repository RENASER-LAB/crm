package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.api.dto.EnvioConsola;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Contestar desde la consola: qué se pide al canal y qué se le dice a quien atiende. */
class RespuestaConsolaTest {

    private static final UUID CONVERSACION = UUID.randomUUID();
    private static final UUID ASISTENTE = UUID.randomUUID();

    private final WhatsAppLector lector = mock(WhatsAppLector.class);
    private final MensajeriaSaliente mensajeria = mock(MensajeriaSaliente.class);
    private final AuditoriaService auditoria = mock(AuditoriaService.class);
    private final RespuestaConsola respuestas = new RespuestaConsola(lector, mensajeria, auditoria);

    @Test
    void saleComoTextoDeLaConsolaAlNumeroDeLaConversacion() {
        existe();
        when(mensajeria.enviar(any())).thenReturn(resultado(ResultadoEnvio.Estado.ENVIADO, null));

        EnvioConsola envio = respuestas.enviar(CONVERSACION, "  Te llamo en 5 minutos 📞 \n");

        ArgumentCaptor<PeticionEnvio> peticion = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria).enviar(peticion.capture());
        assertThat(peticion.getValue().tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(peticion.getValue().origen()).isEqualTo(OrigenEnvio.CONSOLA);
        assertThat(peticion.getValue().telefono()).isEqualTo("+51900000001");
        assertThat(peticion.getValue().asistenteId()).isEqualTo(ASISTENTE);
        assertThat(peticion.getValue().texto()).isEqualTo("Te llamo en 5 minutos 📞");
        assertThat(envio).isEqualTo(new EnvioConsola("ENVIADO", null));
        verify(auditoria).registrarSiempre(eq("consola"), eq(Acciones.MENSAJE_CONSOLA), eq("CONVERSACION"),
                eq(CONVERSACION), eq("ENVIADO"), anyString());
    }

    @Test
    void laVentanaCerradaSeExplicaEnCristiano() {
        existe();
        when(mensajeria.enviar(any())).thenReturn(resultado(ResultadoEnvio.Estado.RECHAZADO,
                "VENTANA_CERRADA: Ventana de 24 h cerrada y el envío no usa plantilla"));

        assertThat(respuestas.enviar(CONVERSACION, "hola")).isEqualTo(
                new EnvioConsola("RECHAZADO", RespuestaConsola.VENTANA_CERRADA));
    }

    @Test
    void cadaMotivoTieneSuExplicacion() {
        assertThat(RespuestaConsola.motivoLegible(resultado(ResultadoEnvio.Estado.SUPRIMIDO,
                "SUPRIMIDO: El teléfono está en supresión global"))).isEqualTo(RespuestaConsola.SUPRIMIDO);
        assertThat(RespuestaConsola.motivoLegible(resultado(ResultadoEnvio.Estado.RECHAZADO,
                "TOPE_DIARIO: Ya se respondieron 30 de 30 mensajes hoy"))).contains("espera a mañana");
        assertThat(RespuestaConsola.motivoLegible(resultado(ResultadoEnvio.Estado.RECHAZADO,
                "SIN_CONSENTIMIENTO: No hay consentimiento aceptado y vigente"))).contains("consentimiento");
        assertThat(RespuestaConsola.motivoLegible(resultado(ResultadoEnvio.Estado.DIFERIDO,
                "TIER_EXCEDIDO: x"))).contains("en un rato");
        assertThat(RespuestaConsola.motivoLegible(resultado(ResultadoEnvio.Estado.FALLIDO,
                "(#131047) Re-engagement message"))).contains("WhatsApp no aceptó");
    }

    @Test
    void sinTextoNoSeLlamaAlCanal() {
        existe();

        assertThatThrownBy(() -> respuestas.enviar(CONVERSACION, " \n "))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(mensajeria, auditoria);
    }

    @Test
    void unaConversacionQueNoExisteEsUn404() {
        when(lector.conversacion(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> respuestas.enviar(CONVERSACION, "hola"))
                .isInstanceOf(RecursoNoEncontradoException.class);
        verify(mensajeria, never()).enviar(any());
    }

    private void existe() {
        when(lector.conversacion(CONVERSACION)).thenReturn(Optional.of(new WhatsAppLector.Conversacion(
                CONVERSACION, "+51900000001", ASISTENTE, Instant.now(), null, Instant.now())));
    }

    private static ResultadoEnvio resultado(ResultadoEnvio.Estado estado, String motivo) {
        return new ResultadoEnvio(estado, estado == ResultadoEnvio.Estado.ENVIADO ? "wamid.1" : null, motivo,
                UUID.randomUUID());
    }
}
