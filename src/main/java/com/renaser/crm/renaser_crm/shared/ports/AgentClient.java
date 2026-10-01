package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;

/**
 * Cliente del Agent Service (LangGraph, P4).
 *
 * <p>Implementa <b>P1</b> ({@code agentclient/}: {@code FakeAgentClient} en {@code dev}).
 * Consume <b>P1</b> {@code whatsapp/}. Timeout 5 s.
 *
 * <p>P2 no lo llama: solo valida y ejecuta las {@code acciones[]} que P1 le entrega como eventos
 * de dominio.
 *
 * @return {@code Optional.empty()} significa <b>usar el fallback</b> (agente caído, timeout o
 *         respuesta inválida). Nunca lanza.
 */
public interface AgentClient {

    Optional<AgentResult> invoke(AgentRequest request);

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
     * El último intento antes de pasar al equipo: una respuesta con los datos del evento que van en
     * la petición. Mismo presupuesto de 5 s que {@link #invoke}.
     *
     * @return vacío si el agente está caído o responde fuera del contrato (entonces, como un
     *         handoff). Nunca lanza.
     */
    default Optional<RespuestaConContexto.Resultado> responderConContexto(RespuestaConContexto.Peticion peticion) {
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
