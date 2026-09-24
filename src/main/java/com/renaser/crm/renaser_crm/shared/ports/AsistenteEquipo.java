package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Set;

/**
 * Lo que viaja entre la consola y el asistente del equipo del Agent Service (espejo de
 * {@code contracts/openapi-agent.yaml}: {@code /agent/conversacion/resumen} y
 * {@code /agent/bot/redactar}).
 *
 * <p><b>Solo lectura.</b> Nada de esto se manda a WhatsApp ni se guarda: son borradores que una
 * persona lee, copia o revisa antes de guardar con el botón de siempre.
 *
 * <p>Los nombres de campo van en camelCase porque así los fija el contrato para estas rutas (las
 * de la consola), a diferencia de {@code thread_id} en {@code /agent/invoke}.
 */
public final class AsistenteEquipo {

    /** Lista cerrada de {@code IntencionConversacion}. */
    public static final Set<String> INTENCIONES = Set.of(
            "INTERESADO", "DUDA", "PROBLEMA", "QUIERE_PERSONA", "NO_INTERESADO", "OTRO");

    /**
     * Las acciones de {@link RespuestasBotSource.Accion} que la IA puede sugerir: todas menos
     * {@code RESPUESTA}, que necesita el id de otra respuesta y la IA no lo conoce.
     */
    public static final Set<String> ACCIONES_SUGERIBLES = Set.of(
            "PROXIMOS_EVENTOS", "INSCRIBIRME", "UBICACION", "HORARIO", "MI_ENTRADA",
            "HABLAR_CON_PERSONA", "MENU");

    public static final int MAX_RESUMEN = 400;
    public static final int MAX_SIGUIENTE_PASO = 200;
    public static final int MAX_BORRADOR = 400;
    public static final int MAX_DESCRIPCION = 500;
    // Los de attendee/ReglasDelBot: lo que la IA propone tiene que poder guardarse tal cual.
    public static final int MAX_TITULO = 80;
    public static final int MAX_TEXTO = 1024;
    public static final int MAX_DISPARADOR = 60;
    public static final int MIN_DISPARADORES = 3;
    public static final int MAX_DISPARADORES = 8;
    public static final int MAX_TITULO_BOTON = 20;
    public static final int MAX_BOTONES = 3;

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

    // ------------------------------------------------------------------ redacción

    /** Lo que se sabe del evento; lo que falte, la IA lo deja como {@code [COMPLETAR …]}. */
    public record EventoRedaccion(String nombre, String fecha, String sede, String direccion) {
    }

    public record PeticionRedaccion(String descripcion, EventoRedaccion evento, String tono) {
    }

    /** @param accion una de {@link #ACCIONES_SUGERIBLES} */
    public record BotonSugerido(String titulo, String accion) {
    }

    public record RespuestaRedactada(String titulo, List<String> disparadores, String texto,
                                     List<BotonSugerido> botones) {
        public RespuestaRedactada {
            disparadores = disparadores == null ? List.of() : List.copyOf(disparadores);
            botones = botones == null ? List.of() : List.copyOf(botones);
        }
    }

    // ------------------------------------------------------------------ flujos sugeridos

    public static final int MAX_FLUJOS = 8;
    public static final int MAX_PASOS_FLUJO = 3;
    public static final int MAX_PASO = 600;

    public record PasoPedido(String objetivo) {
    }

    /** La estructura la arma Spring; la IA solo redacta cada paso. */
    public record FlujoPedido(String clave, String titulo, String objetivo, List<PasoPedido> pasos) {
        public FlujoPedido {
            pasos = pasos == null ? List.of() : List.copyOf(pasos);
        }
    }

    public record PeticionFlujos(EventoRedaccion evento, String descripcion, List<FlujoPedido> flujos) {
        public PeticionFlujos {
            flujos = flujos == null ? List.of() : List.copyOf(flujos);
        }
    }

    /** @param pasos un texto por paso pedido, en orden; lo no respaldado va como {@code [COMPLETAR …]} */
    public record FlujoRedactado(String clave, List<String> disparadores, List<String> pasos) {
        public FlujoRedactado {
            disparadores = disparadores == null ? List.of() : List.copyOf(disparadores);
            pasos = pasos == null ? List.of() : List.copyOf(pasos);
        }
    }

    public record FlujosRedactados(List<FlujoRedactado> flujos) {
        public FlujosRedactados {
            flujos = flujos == null ? List.of() : List.copyOf(flujos);
        }
    }
}
