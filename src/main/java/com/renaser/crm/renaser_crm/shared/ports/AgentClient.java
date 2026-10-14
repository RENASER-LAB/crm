package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;

/**
 * Cliente del Agent Service (LangGraph, P4) para lo que el CRM le pide hoy: el resumen de una
 * conversación para el equipo en la consola y los recordatorios o encuestas de la agenda como texto
 * libre.
 *
 * <p>Implementa {@code agentclient/} ({@code FakeAgentClient} en {@code dev}). Ya no clasifica
 * mensajes de WhatsApp ({@code /agent/invoke}): eso era del bot de Spring, que se quitó; las
 * conversaciones las atiende el bot de {@code conversation-service}.
 *
 * <p>Todos los métodos tienen una implementación por defecto vacía: un doble de prueba o un cliente
 * que no conoce una ayuda sigue compilando, y quien llama lo trata como «la IA no está disponible».
 * Nunca lanzan.
 */
public interface AgentClient {

    /**
     * Resumen, intención, siguiente paso y borrador de respuesta de una conversación, para el
     * equipo en la consola. <b>No envía nada.</b> Sin el presupuesto de 5 s de WhatsApp.
     *
     * <p>Por defecto vacío: una implementación que no lo conoce (un doble de prueba, un cliente
     * anterior) sigue compilando, y quien llama lo trata como «la IA no está disponible».
     *
     * @return vacío si el agente está caído, tarda demasiado o responde fuera del contrato. Nunca
     *         lanza.
     */
    default Optional<AsistenteEquipo.ResumenConversacion> resumirConversacion(
            AsistenteEquipo.PeticionResumen peticion) {
        return Optional.empty();
    }

    /**
     * Un borrador de respuesta del bot (título, disparadores, texto, botones) a partir de una
     * descripción. <b>No guarda nada</b>: la persona lo revisa y lo guarda con el botón de siempre.
     *
     * @return vacío si el agente está caído, tarda demasiado o responde fuera del contrato. Nunca
     *         lanza.
     */
    default Optional<AsistenteEquipo.RespuestaRedactada> redactarRespuestaBot(
            AsistenteEquipo.PeticionRedaccion peticion) {
        return Optional.empty();
    }

    /**
     * Los textos de los flujos sugeridos de un evento (la estructura la arma Spring). <b>No guarda
     * nada.</b> Vacío: quien llama usa sus plantillas.
     *
     * @return vacío si el agente está caído, tarda demasiado o responde fuera del contrato. Nunca
     *         lanza.
     */
    default Optional<AsistenteEquipo.FlujosRedactados> redactarFlujos(AsistenteEquipo.PeticionFlujos peticion) {
        return Optional.empty();
    }

    /**
     * Un recordatorio o una encuesta de la agenda escritos como texto libre (la ventana de 24 h está
     * abierta). Presupuesto corto (~4 s): la agenda no espera, y sin respuesta hay texto de respaldo.
     *
     * @return vacío si el agente está caído, tarda demasiado o responde fuera del contrato (entonces
     *         quien llama usa su texto de respaldo). Nunca lanza.
     */
    default Optional<MensajeLibre.Resultado> redactarMensaje(MensajeLibre.Peticion peticion) {
        return Optional.empty();
    }
}
