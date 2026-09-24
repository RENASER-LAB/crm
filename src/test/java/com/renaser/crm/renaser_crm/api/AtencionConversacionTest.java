package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A quién le debemos respuesta: la regla que marca las conversaciones en la consola. */
class AtencionConversacionTest {

    private static final String FALLBACK = "¡Gracias por escribirnos! 🙌 Le pasamos tu mensaje a nuestro equipo.";

    private final ConversacionConsultaService consultas = new ConversacionConsultaService(null, null, null, FALLBACK);
    private int reloj;

    @Test
    void escribioYNadieLeContesto() {
        assertThat(consultas.atencion(List.of(entrante("hola")))).isEqualTo("RESPONDER");
    }

    @Test
    void elBotLeContestoYNoHayNadaPendiente() {
        assertThat(consultas.atencion(List.of(entrante("¿dónde es?"), saliente("En el hotel", "DELIVERED")))).isNull();
    }

    @Test
    void elBotLePasoElMensajeAlEquipoYNadieSiguio() {
        assertThat(consultas.atencion(List.of(entrante("¿hay estacionamiento?"), saliente(FALLBACK, "READ"))))
                .isEqualTo("PASADO_AL_EQUIPO");
    }

    @Test
    void unaPersonaDelEquipoYaContestoDespuesDelRespaldo() {
        assertThat(consultas.atencion(List.of(entrante("¿hay estacionamiento?"), saliente(FALLBACK, "READ"),
                saliente("Sí, en el sótano", "DELIVERED")))).isNull();
    }

    /** Lo que se contesta desde la consola sale como ACEPTADO: ya cuenta, antes del webhook. */
    @Test
    void unaRespuestaDesdeLaConsolaRecienAceptadaApagaElAviso() {
        assertThat(consultas.atencion(List.of(entrante("¿hay estacionamiento?"), saliente(FALLBACK, "READ"),
                saliente("Te llamo en 5 minutos 📞", "ACEPTADO")))).isNull();
    }

    @Test
    void unaRespuestaQueNoSalioNoCuentaComoRespuesta() {
        assertThat(consultas.atencion(List.of(entrante("hola"), saliente("Hola", "RECHAZADO")))).isEqualTo("RESPONDER");
        assertThat(consultas.atencion(List.of(entrante("hola"), saliente("Hola", "FAILED")))).isEqualTo("RESPONDER");
    }

    @Test
    void unaPlantillaNuestraSinQueLaPersonaEscribaNoPideNada() {
        assertThat(consultas.atencion(List.of(saliente(null, "DELIVERED")))).isNull();
        assertThat(consultas.atencion(List.of())).isNull();
    }

    @Test
    void quienEscribioUltimoCuentaSoloLoQueLlego() {
        WhatsAppLector.Fila delEquipo = saliente("Te llamo en 5 minutos", "ACEPTADO");
        java.util.Set<UUID> equipo = java.util.Set.of(delEquipo.id());

        assertThat(ConversacionConsultaService.quienEscribioUltimo(List.of(), equipo)).isNull();
        assertThat(ConversacionConsultaService.quienEscribioUltimo(List.of(entrante("hola")), equipo))
                .isEqualTo("PERSONA");
        assertThat(ConversacionConsultaService.quienEscribioUltimo(
                List.of(entrante("hola"), saliente("¡Hola!", "READ")), equipo)).isEqualTo("BOT");
        assertThat(ConversacionConsultaService.quienEscribioUltimo(
                List.of(entrante("hola"), delEquipo), equipo)).isEqualTo("EQUIPO");
        // Lo que el gate frenó no le llegó: la última palabra sigue siendo de la persona.
        assertThat(ConversacionConsultaService.quienEscribioUltimo(
                List.of(entrante("hola"), saliente("Hola", "RECHAZADO")), equipo)).isEqualTo("PERSONA");
    }

    private WhatsAppLector.Fila entrante(String texto) {
        return fila("ENTRANTE", texto, null);
    }

    private WhatsAppLector.Fila saliente(String texto, String estado) {
        return fila("SALIENTE", texto, estado);
    }

    private WhatsAppLector.Fila fila(String direccion, String texto, String estado) {
        return new WhatsAppLector.Fila(UUID.randomUUID(), UUID.randomUUID(), direccion, "TEXTO", texto, null, null,
                null, null, estado, null, null, Instant.parse("2026-09-23T15:00:00Z").plusSeconds(reloj++));
    }
}
