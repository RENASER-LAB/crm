package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.Optional;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;

/**
 * El {@code id} de una opción que manda el bot, y lo que significa cuando vuelve tocada.
 *
 * <pre>
 *   bot:MENU                      bot:PROXIMOS_EVENTOS          bot:HABLAR_CON_PERSONA
 *   bot:RESPUESTA:&lt;respuestaId&gt;   bot:EVENTO:&lt;eventoId&gt;        bot:INSCRIBIRME[:&lt;eventoId&gt;]
 *   bot:UBICACION[:&lt;eventoId&gt;]    bot:HORARIO[:&lt;eventoId&gt;]     bot:MI_ENTRADA
 * </pre>
 *
 * <p>Todo lo necesario va <b>dentro del id</b>, porque es lo único que Meta devuelve tal cual (el
 * título lo puede recortar). Así el bot no guarda estado de conversación: un botón de hace una hora
 * sigue funcionando, y dos menús abiertos a la vez no se pisan.
 *
 * <p>El prefijo {@code bot:} separa estas opciones de los botones de las plantillas: ninguna puede
 * normalizarse a {@code CONFIRMO} o {@code NO_PODRE} (ver {@code BotonId}), que siguen su camino.
 */
public record OpcionBot(Paso paso, UUID destino) {

    public static final String PREFIJO = "bot:";

    /**
     * Las acciones que el equipo puede poner en un botón, más {@link #EVENTO} —elegir un evento de
     * la lista—, que solo arma el bot.
     */
    public enum Paso {
        RESPUESTA, PROXIMOS_EVENTOS, INSCRIBIRME, UBICACION, HORARIO, MI_ENTRADA, HABLAR_CON_PERSONA, MENU,
        EVENTO;

        static Paso de(Accion accion) {
            return valueOf(accion.name());
        }

        /** Sin su id no significan nada: una respuesta o un evento concretos. */
        boolean exigeDestino() {
            return this == RESPUESTA || this == EVENTO;
        }
    }

    public static OpcionBot de(Paso paso) {
        return new OpcionBot(paso, null);
    }

    public static OpcionBot de(Paso paso, UUID destino) {
        return new OpcionBot(paso, destino);
    }

    /** ¿Es una opción de este bot? Lo demás (plantillas, CONFIRMO) no es asunto del menú. */
    public static boolean esDelBot(String id) {
        return id != null && id.startsWith(PREFIJO);
    }

    /**
     * @return vacío si no se entiende: una acción que no existe, un id que no es un UUID o una
     *         respuesta sin su id. Quien llama responde con el menú, no con silencio.
     */
    public static Optional<OpcionBot> leer(String id) {
        if (!esDelBot(id)) {
            return Optional.empty();
        }
        String[] partes = id.substring(PREFIJO.length()).split(":", -1);
        if (partes.length > 2) {
            return Optional.empty();
        }
        Paso paso;
        UUID destino = null;
        try {
            paso = Paso.valueOf(partes[0]);
            if (partes.length == 2) {
                destino = UUID.fromString(partes[1]);
            }
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (paso.exigeDestino() && destino == null) {
            return Optional.empty();
        }
        return Optional.of(new OpcionBot(paso, destino));
    }

    public String id() {
        return destino == null ? PREFIJO + paso.name() : PREFIJO + paso.name() + ":" + destino;
    }
}
