package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Set;

/**
 * Lo que viaja entre la consola y el asistente del equipo del Agent Service (espejo de
 * {@code contracts/openapi-agent.yaml}: {@code /agent/conversacion/resumen}).
 *
 * <p><b>Solo lectura.</b> Nada de esto se manda a WhatsApp ni se guarda: es un borrador que una
 * persona lee y copia.
 *
 * <p>Los nombres de campo van en camelCase porque así los fija el contrato para las rutas de la
 * consola. La redacción de respuestas y flujos del bot ({@code /agent/bot/redactar},
 * {@code /agent/bot/flujos}) era de la pantalla {@code /bot} del bot de Spring y se quitó con él.
 */
public final class AsistenteEquipo {

    /** Lista cerrada de {@code IntencionConversacion}. */
    public static final Set<String> INTENCIONES = Set.of(
            "INTERESADO", "DUDA", "PROBLEMA", "QUIERE_PERSONA", "NO_INTERESADO", "OTRO");

    public static final int MAX_RESUMEN = 400;
    public static final int MAX_SIGUIENTE_PASO = 200;
    public static final int MAX_BORRADOR = 400;

    private AsistenteEquipo() {
    }

    // ------------------------------------------------------------------ resumen

    /**
     * @param direccion {@code ENTRANTE} o {@code SALIENTE}
     * @param fecha     ISO-8601, solo orienta al modelo
     */
    public record MensajeHilo(String direccion, String texto, String fecha) {
    }

    /** Lo que Spring sabe de la persona. Sin teléfono: el modelo no lo necesita. */
    public record Persona(String nombre, String evento, String estado) {
    }

    public record PeticionResumen(List<MensajeHilo> mensajes, Persona persona) {
        public PeticionResumen {
            mensajes = mensajes == null ? List.of() : List.copyOf(mensajes);
        }
    }

    /**
     * @param intencion         una de {@link #INTENCIONES}
     * @param borradorRespuesta opcional; un dato que no estaba en el hilo sale como
     *                          {@code [COMPLETAR …]}
     */
    public record ResumenConversacion(String resumen, String intencion, String siguientePaso,
                                      String borradorRespuesta) {
    }
}
