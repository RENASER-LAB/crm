package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que el equipo configura en el CRM para que el bot conteste, sin pasar por Meta: el menú que
 * ve quien escribe, y respuestas por evento («si preguntan por X, responde Y»), cada una con hasta
 * 3 botones.
 *
 * <p>Implementa <b>P2</b> ({@code attendee}). Consume <b>P1</b> ({@code agentclient}), que decide
 * cuándo usarlo y manda el mensaje (siempre como respuesta, dentro de la ventana de 24 h).
 */
public interface RespuestasBotSource {

    /** El menú principal. Siempre hay uno: si el equipo no lo tocó, el de por defecto. */
    MenuBot menu();

    /**
     * Las respuestas activas de ese evento, en el orden del equipo. Si varias coinciden con lo que
     * escribió la persona, gana la primera.
     */
    List<RespuestaBot> deEvento(UUID eventoId);

    /** Las respuestas que no son de un evento (valen para cualquiera que escriba). */
    List<RespuestaBot> generales();

    /** Solo si está activa: un botón hacia una respuesta apagada da vacío. */
    Optional<RespuestaBot> porId(UUID respuestaId);

    /**
     * Las puertas de entrada de los flujos de un evento: sus respuestas activas marcadas
     * {@link RespuestaBot#inicio()}, en el orden del equipo. Salen como opciones en la tarjeta del
     * evento. Vacía: el evento no tiene flujos y la tarjeta es la de siempre.
     */
    default List<RespuestaBot> entradasDeEvento(UUID eventoId) {
        return eventoId == null ? List.of() : deEvento(eventoId).stream().filter(RespuestaBot::inicio).toList();
    }

    /**
     * <p><b>{@code {nombre}}</b> se reemplaza por un espacio y el primer nombre ({@code " Ana"}) si
     * se sabe cómo se llama la persona, y por nada si no: «¡Hola{nombre}! 👋» se lee
     * «¡Hola Ana! 👋» o «¡Hola! 👋». Por eso va pegado a la palabra anterior, sin espacio.
     *
     * @param saludo    lo que dice el bot antes de las opciones ({nombre} se reemplaza si se sabe)
     * @param opciones  en orden; hasta 3 salen como botones, más de 3 como lista
     */
    record MenuBot(String saludo, List<Boton> opciones) {

        public MenuBot {
            opciones = opciones == null ? List.of() : List.copyOf(opciones);
        }
    }

    /**
     * @param disparadores palabras o frases que la activan (sin distinguir mayúsculas ni tildes)
     * @param botones      hasta 3
     * @param eventoId     null si es general
     * @param inicio       puerta de entrada de un flujo del evento: sale en su tarjeta (V13)
     */
    record RespuestaBot(UUID id, UUID eventoId, String titulo, List<String> disparadores, String texto,
                        List<Boton> botones, boolean inicio) {

        public RespuestaBot {
            disparadores = disparadores == null ? List.of() : List.copyOf(disparadores);
            botones = botones == null ? List.of() : List.copyOf(botones);
        }

        /** Una respuesta que no es entrada de flujo (la forma de antes de V13). */
        public RespuestaBot(UUID id, UUID eventoId, String titulo, List<String> disparadores, String texto,
                            List<Boton> botones) {
            this(id, eventoId, titulo, disparadores, texto, botones, false);
        }
    }

    /**
     * @param titulo  lo que se ve en el botón (≤ 20 caracteres, límite de Meta)
     * @param destino solo para {@link Accion#RESPUESTA}: el id de la respuesta a mostrar
     */
    record Boton(String titulo, Accion accion, UUID destino) {
    }

    /** Qué pasa al tocar un botón. El runtime (P1) sabe ejecutar cada una. */
    enum Accion {
        /** Muestra otra respuesta configurada ({@code destino}). */
        RESPUESTA,
        /** Lista los próximos eventos publicados para elegir uno. */
        PROXIMOS_EVENTOS,
        /** Empieza la inscripción por WhatsApp al evento en contexto (si la tiene activada). */
        INSCRIBIRME,
        /** Dirección, enlace y pin del evento en contexto. */
        UBICACION,
        /** Fecha y hora del evento en contexto. */
        HORARIO,
        /** Reenvía la entrada con QR a quien ya está inscrito. */
        MI_ENTRADA,
        /** Pasa la conversación al equipo: queda marcada «Pasado al equipo» en Conversaciones. */
        HABLAR_CON_PERSONA,
        /** Vuelve al menú principal. */
        MENU
    }
}
