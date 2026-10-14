package com.renaser.crm.renaser_crm.agentclient.application;

import static com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.INTENCIONES;

import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;

/**
 * ¿Cumple el contrato lo que devolvió el asistente del equipo? El agente ya recorta a los límites,
 * pero Spring no se fía: lo que no cumple se trata como «la IA no está disponible».
 *
 * <p>Largos contados como los cuenta una persona: un emoji es uno.
 */
public final class RespuestaAsistente {

    private RespuestaAsistente() {
    }

    public static boolean cumpleContrato(AsistenteEquipo.ResumenConversacion r) {
        return r != null
                && lleno(r.resumen(), AsistenteEquipo.MAX_RESUMEN)
                && r.intencion() != null && INTENCIONES.contains(r.intencion())
                && lleno(r.siguientePaso(), AsistenteEquipo.MAX_SIGUIENTE_PASO)
                && (r.borradorRespuesta() == null || largo(r.borradorRespuesta()) <= AsistenteEquipo.MAX_BORRADOR);
    }

    private static boolean lleno(String texto, int maximo) {
        return texto != null && !texto.isBlank() && largo(texto) <= maximo;
    }

    private static int largo(String texto) {
        return texto.codePointCount(0, texto.length());
    }
}
