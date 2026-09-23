package com.renaser.crm.renaser_crm.agentclient.application;

import com.renaser.crm.renaser_crm.shared.ports.AgentResult;

/**
 * Lecturas sobre {@link AgentResult} que sólo le importan a P1.
 *
 * <p>Viven aquí y no en el record de {@code shared/ports} a propósito: el contrato con P4 es
 * una estructura de datos, y quién decide si una respuesta es enviable es el canal, no el
 * contrato.
 */
public final class RespuestaAgente {

    /** Lista cerrada de {@code contracts/openapi-agent.yaml}. No existe «otros». */
    private static final java.util.Set<String> INTENCIONES = java.util.Set.of(
            "CONFIRMAR_ASISTENCIA", "CANCELAR_ASISTENCIA", "ELEGIR_DIAS", "CONSULTAR_UBICACION",
            "CONSULTAR_HORARIO", "REENVIAR_QR", "DAR_FEEDBACK", "SOLICITAR_BAJA", "SALUDO",
            "FUERA_DE_ALCANCE");

    private RespuestaAgente() {
    }

    /**
     * Un resultado sólo es utilizable si cumple el contrato; si no, se usa el fallback.
     *
     * <p>Se valida la intención contra la lista cerrada porque el campo llega como texto: un
     * modelo que devuelve «otros» no puede colarse como si fuera una intención válida.
     */
    public static boolean cumpleContrato(AgentResult resultado) {
        return resultado != null
                && resultado.intencion() != null
                && INTENCIONES.contains(resultado.intencion())
                && resultado.respuesta() != null
                && resultado.acciones() != null
                && resultado.confianza() >= 0.0d
                && resultado.confianza() <= 1.0d;
    }

    /** Hay respuesta enviable sólo si no pide handoff y trae texto. */
    public static boolean tieneRespuestaEnviable(AgentResult resultado) {
        return resultado != null
                && !resultado.handoff()
                && resultado.respuesta() != null
                && !resultado.respuesta().isBlank();
    }
}
