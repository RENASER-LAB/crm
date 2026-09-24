package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;

/**
 * Lo que viaja en {@code POST /agent/responder-con-contexto} (espejo de
 * {@code contracts/openapi-agent.yaml}): el último intento del bot antes de pasar la conversación al
 * equipo, respondiendo <b>solo</b> con los datos del evento que Spring manda aquí.
 *
 * <p>Solo se usa si el evento tiene encendida la respuesta con IA ({@code evento.respuesta_ia},
 * V13). La respuesta sale por el gate como cualquier otra, dentro de la ventana de 24 h.
 */
public final class RespuestaConContexto {

    public static final int MAX_RESPUESTA = 600;
    public static final int MAX_RESPUESTAS = 30;

    private RespuestaConContexto() {
    }

    /**
     * @param contexto   el mismo que {@code /agent/invoke}: esta persona, este evento, sus días e info
     * @param respuestas las respuestas activas del evento, completas (sin {@code [COMPLETAR …]})
     */
    public record Peticion(String mensaje, AgentRequest.Contexto contexto, List<Configurada> respuestas) {
        public Peticion {
            respuestas = respuestas == null ? List.of() : List.copyOf(respuestas);
        }
    }

    public record Configurada(String titulo, String texto) {
    }

    /** @param respuesta vacía si {@code handoff} */
    public record Resultado(String respuesta, boolean handoff, double confianza) {

        /** ¿Se puede mandar tal cual? El agente ya recorta, pero Spring no se fía. */
        public boolean enviable() {
            return !handoff && respuesta != null && !respuesta.isBlank()
                    && respuesta.codePointCount(0, respuesta.length()) <= MAX_RESPUESTA
                    && !respuesta.contains("[COMPLETAR");
        }
    }
}
