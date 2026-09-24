package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.renaser.crm.renaser_crm.agentclient.application.OpcionBot.Paso;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo.Opcion;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.EventoProximo;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;

/**
 * Cómo se ofrecen los flujos de un evento en WhatsApp: sus respuestas de entrada, «Inscribirme» y
 * una salida (una persona, el menú). Lo usan la tarjeta del evento, la respuesta con IA y el
 * «¿te ayudo con otra cosa?» tras varios mensajes sin coincidencia.
 *
 * <p>Los títulos se recortan a lo que acepta Meta (24 en una fila de lista, 20 en un botón), contando
 * como una persona: un emoji es uno.
 */
final class OpcionesDeFlujo {

    static final int MAX_FILAS = 10;
    static final int MAX_BOTONES = 3;
    static final int MAX_TITULO_FILA = 24;
    static final int MAX_TITULO_BOTON = 20;

    static final String BOTON_HABLAR = "🙋 Hablar con alguien";

    private OpcionesDeFlujo() {
    }

    /**
     * Para una lista: las entradas del evento (hasta 7), «Inscribirme», «Hablar con alguien» y
     * «Menú». Sin títulos repetidos: Meta no los distingue y la persona tampoco.
     */
    static List<Opcion> filas(EventoProximo evento, List<RespuestaBot> entradas) {
        List<Opcion> fijas = List.of(
                Opcion.de(OpcionBot.de(Paso.INSCRIBIRME, evento.id()).id(), TextosBot.BOTON_INSCRIBIRME),
                Opcion.de(OpcionBot.de(Paso.HABLAR_CON_PERSONA).id(), BOTON_HABLAR),
                Opcion.de(OpcionBot.de(Paso.MENU).id(), TextosBot.BOTON_MENU));
        List<Opcion> filas = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        fijas.forEach(f -> vistos.add(TextoBot.normalizar(f.titulo())));
        for (RespuestaBot entrada : entradas) {
            if (filas.size() == MAX_FILAS - fijas.size()) {
                break;
            }
            String titulo = recortar(entrada.titulo(), MAX_TITULO_FILA);
            if (vistos.add(TextoBot.normalizar(titulo))) {
                filas.add(Opcion.de(OpcionBot.de(Paso.RESPUESTA, entrada.id()).id(), titulo));
            }
        }
        filas.addAll(fijas);
        return List.copyOf(filas);
    }

    /**
     * Para botones (hasta 3): las entradas del evento y, si sobran huecos, «Inscribirme» (si el
     * evento no pasó) y «Menú».
     */
    static List<Opcion> botones(EventoProximo evento, List<RespuestaBot> entradas) {
        List<Opcion> botones = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        for (RespuestaBot entrada : entradas) {
            if (botones.size() == MAX_BOTONES) {
                break;
            }
            String titulo = recortar(entrada.titulo(), MAX_TITULO_BOTON);
            if (vistos.add(TextoBot.normalizar(titulo))) {
                botones.add(Opcion.de(OpcionBot.de(Paso.RESPUESTA, entrada.id()).id(), titulo));
            }
        }
        if (botones.size() < MAX_BOTONES && evento != null && !evento.yaPaso()
                && vistos.add(TextoBot.normalizar(TextosBot.BOTON_INSCRIBIRME))) {
            botones.add(Opcion.de(OpcionBot.de(Paso.INSCRIBIRME, evento.id()).id(), TextosBot.BOTON_INSCRIBIRME));
        }
        if (botones.size() < MAX_BOTONES && vistos.add(TextoBot.normalizar(TextosBot.BOTON_MENU))) {
            botones.add(Opcion.de(OpcionBot.de(Paso.MENU).id(), TextosBot.BOTON_MENU));
        }
        return List.copyOf(botones);
    }

    /** Hasta {@code maximo} caracteres como los cuenta una persona; si sobra, con «…». */
    static String recortar(String texto, int maximo) {
        String t = texto == null ? "" : texto.strip();
        if (t.codePointCount(0, t.length()) <= maximo) {
            return t;
        }
        return t.substring(0, t.offsetByCodePoints(0, maximo - 1)).strip() + "…";
    }
}
