package com.renaser.crm.renaser_crm.agentclient.application;

import static com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.ACCIONES_SUGERIBLES;
import static com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.INTENCIONES;

import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.BotonSugerido;

/**
 * ¿Cumple el contrato lo que devolvió el asistente del equipo? Mismo papel que
 * {@link RespuestaAgente} para {@code /agent/invoke}: el agente ya recorta a los límites, pero
 * Spring no se fía: lo que no cumple se trata como «la IA no está disponible».
 *
 * <p>Largos contados como los cuenta una persona (y {@code ReglasDelBot}): un emoji es uno.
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

    public static boolean cumpleContrato(AsistenteEquipo.RespuestaRedactada r) {
        if (r == null || !lleno(r.titulo(), AsistenteEquipo.MAX_TITULO)
                || !lleno(r.texto(), AsistenteEquipo.MAX_TEXTO)) {
            return false;
        }
        int n = r.disparadores().size();
        if (n < AsistenteEquipo.MIN_DISPARADORES || n > AsistenteEquipo.MAX_DISPARADORES
                || !r.disparadores().stream().allMatch(d -> lleno(d, AsistenteEquipo.MAX_DISPARADOR))) {
            return false;
        }
        return r.botones().size() <= AsistenteEquipo.MAX_BOTONES
                && r.botones().stream().allMatch(RespuestaAsistente::botonValido);
    }

    private static boolean botonValido(BotonSugerido b) {
        return b != null && lleno(b.titulo(), AsistenteEquipo.MAX_TITULO_BOTON)
                && b.accion() != null && ACCIONES_SUGERIBLES.contains(b.accion());
    }

    private static boolean lleno(String texto, int maximo) {
        return texto != null && !texto.isBlank() && largo(texto) <= maximo;
    }

    private static int largo(String texto) {
        return texto.codePointCount(0, texto.length());
    }
}
