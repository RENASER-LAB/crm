package com.renaser.crm.renaser_crm.whatsapp;

import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;

/**
 * Un envío ya resuelto: quién, a qué número, con qué contenido.
 *
 * <p>Quien construye esto ya hizo el trabajo de contexto (nombre, evento, fecha). El canal
 * no vuelve a consultar nada: recibe exactamente lo que va a salir.
 *
 * @param ubicacion adjunto opcional. {@code ubicacion_evento} es, por contrato, plantilla
 *                  <i>seguida de</i> {@code sendLocation}: son dos mensajes del proveedor
 *                  bajo una sola decisión del gate.
 * @param interactivo sólo con {@link Tipo#INTERACTIVO}: los botones o la lista. {@code texto}
 *                  lleva entonces el cuerpo del mensaje, para que lo que lee {@code texto} (el
 *                  gate, los logs) siga viendo lo que la persona va a leer.
 * @param clave     clave lógica estable del envío (misma decisión, misma clave tras reintentos o
 *                  reinicios): {@code agenda:<fila>}, {@code inscripcion-recordatorio:<id>},
 *                  {@code respuesta:<wamid entrante>:<n>}. null = sin clave; ver {@link ClaveDeEnvio}.
 * @param momento   instante lógico estable del envío (la hora programada, la del pendiente, la del
 *                  turno): de él salen las fechas de la solicitud, para que un reintento sea idéntico.
 * @param botonesRapidos sólo con plantillas con botones de respuesta rápida: el {@code payload} de cada botón, en su
 *                  orden. Es lo que vuelve cuando la persona lo toca (specs/021: {@code CONFIRMO_DIA:<día>}). Vacío =
 *                  la plantilla manda el texto del botón, como siempre.
 * @param cuenta    la cuenta del bot (el número de WhatsApp) por la que sale (spec 025); {@code null} = el principal de
 *                  siempre. No entra en la clave: reintentar por otra cuenta no es otro envío lógico.
 * @param venceEn   hasta cuándo sirve el envío si el servicio lo difiere (spec 040: un recordatorio de cita no sale después de la cita);
 *                  {@code null} = la vigencia de siempre de su origen.
 * @param medio     sólo con {@link Tipo#MEDIO} y {@link Tipo#PLANTILLA_CON_MEDIO}: el archivo por enlace
 *                  (specs/019). En {@code MEDIO}, {@code texto} es el pie.
 */
public record PeticionEnvio(
        UUID asistenteId,
        String telefono,
        Tipo tipo,
        String plantilla,
        List<String> params,
        MediaAdjunto imagen,
        Ubicacion ubicacion,
        String texto,
        MensajeInteractivo interactivo,
        OrigenEnvio origen,
        String clave,
        java.time.Instant momento,
        MedioPorEnlace medio,
        List<String> botonesRapidos,
        UUID cuenta,
        java.time.Instant venceEn,
        String proposito,
        String propositoRef) {

    public PeticionEnvio {
        botonesRapidos = botonesRapidos == null ? List.of() : List.copyOf(botonesRapidos);
    }

    /** Sin propósito: la forma de antes de la spec 044. */
    public PeticionEnvio(UUID asistenteId, String telefono, Tipo tipo, String plantilla, List<String> params,
                         MediaAdjunto imagen, Ubicacion ubicacion, String texto, MensajeInteractivo interactivo,
                         OrigenEnvio origen, String clave, java.time.Instant momento, MedioPorEnlace medio,
                         List<String> botonesRapidos, UUID cuenta, java.time.Instant venceEn) {
        this(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo, origen, clave,
                momento, medio, botonesRapidos, cuenta, venceEn, null, null);
    }

    /** La misma petición con su propósito (spec 044, D-05): para qué es, así el bot sabe a qué responde la persona. */
    public PeticionEnvio conProposito(String nuevo, String referencia) {
        return new PeticionEnvio(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo,
                origen, clave, momento, medio, botonesRapidos, cuenta, venceEn, nuevo, referencia);
    }

    /** Sin vencimiento propio: la forma de antes de la spec 040. */
    public PeticionEnvio(UUID asistenteId, String telefono, Tipo tipo, String plantilla, List<String> params,
                         MediaAdjunto imagen, Ubicacion ubicacion, String texto, MensajeInteractivo interactivo,
                         OrigenEnvio origen, String clave, java.time.Instant momento, MedioPorEnlace medio,
                         List<String> botonesRapidos, UUID cuenta) {
        this(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo, origen, clave,
                momento, medio, botonesRapidos, cuenta, null);
    }

    /** La misma petición que no se envía después de {@code limite}. */
    public PeticionEnvio conVencimiento(java.time.Instant limite) {
        return new PeticionEnvio(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo,
                origen, clave, momento, medio, botonesRapidos, cuenta, limite, proposito, propositoRef);
    }

    /** Sin cuenta: la forma de antes de la spec 025; sale por el número principal de siempre. */
    public PeticionEnvio(UUID asistenteId, String telefono, Tipo tipo, String plantilla, List<String> params,
                         MediaAdjunto imagen, Ubicacion ubicacion, String texto, MensajeInteractivo interactivo,
                         OrigenEnvio origen, String clave, java.time.Instant momento, MedioPorEnlace medio,
                         List<String> botonesRapidos) {
        this(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo, origen, clave,
                momento, medio, botonesRapidos, null);
    }

    /** Sin botones de respuesta rápida con payload: la forma de antes de la spec 021. */
    public PeticionEnvio(UUID asistenteId, String telefono, Tipo tipo, String plantilla, List<String> params,
                         MediaAdjunto imagen, Ubicacion ubicacion, String texto, MensajeInteractivo interactivo,
                         OrigenEnvio origen, String clave, java.time.Instant momento, MedioPorEnlace medio) {
        this(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo, origen, clave,
                momento, medio, List.of());
    }

    /** La misma petición con su clave lógica estable y el instante del que derivan sus fechas. */
    public PeticionEnvio conClave(String nueva, java.time.Instant instante) {
        return new PeticionEnvio(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo,
                origen, nueva, instante, medio, botonesRapidos, cuenta, venceEn, proposito, propositoRef);
    }

    /** La misma petición saliendo por la cuenta (el número de WhatsApp) dada; {@code null} = el principal. */
    public PeticionEnvio conCuenta(UUID nueva) {
        return new PeticionEnvio(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo,
                origen, clave, momento, medio, botonesRapidos, nueva, venceEn, proposito, propositoRef);
    }

    /** La misma petición con el payload de cada botón de respuesta rápida de su plantilla. */
    public PeticionEnvio conBotones(List<String> payloads) {
        return new PeticionEnvio(asistenteId, telefono, tipo, plantilla, params, imagen, ubicacion, texto, interactivo,
                origen, clave, momento, medio, payloads, cuenta, venceEn, proposito, propositoRef);
    }

    public enum Tipo {
        PLANTILLA,
        PLANTILLA_CON_IMAGEN,
        TEXTO,
        /**
         * Botones o lista. Para el gate es texto libre y no plantilla: sólo sale con la ventana
         * de 24 h abierta, igual que una respuesta escrita.
         */
        INTERACTIVO,
        /** Imagen, video o documento por enlace (specs/019). Texto libre para el gate: sólo con la ventana abierta. */
        MEDIO,
        /** Plantilla aprobada con encabezado de imagen, video o documento por enlace: la que sale con la ventana cerrada. */
        PLANTILLA_CON_MEDIO
    }

    public record Ubicacion(double lat, double lng, String nombre) {
    }

    public static PeticionEnvio plantilla(UUID asistenteId, String telefono, String plantilla,
                                          List<String> params, OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.PLANTILLA, plantilla, params,
                null, null, null, null, origen, null, null, null);
    }

    public static PeticionEnvio plantillaConUbicacion(UUID asistenteId, String telefono, String plantilla,
                                                      List<String> params, Ubicacion ubicacion,
                                                      OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.PLANTILLA, plantilla, params,
                null, ubicacion, null, null, origen, null, null, null);
    }

    public static PeticionEnvio plantillaConImagen(UUID asistenteId, String telefono, String plantilla,
                                                   List<String> params, MediaAdjunto imagen,
                                                   OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.PLANTILLA_CON_IMAGEN, plantilla, params,
                imagen, null, null, null, origen, null, null, null);
    }

    /** Texto seguido del pin de ubicación, que WhatsApp dibuja como un mapa. */
    public static PeticionEnvio textoConUbicacion(UUID asistenteId, String telefono, String texto,
                                                  Ubicacion ubicacion, OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.TEXTO, null, null, null, ubicacion, texto, null, origen, null, null, null);
    }

    public static PeticionEnvio texto(UUID asistenteId, String telefono, String texto, OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.TEXTO, null, null, null, null, texto, null, origen, null, null, null);
    }

    /**
     * Un menú: botones (hasta 3) o una lista (hasta 10 filas). El {@code id} de la opción que
     * toque la persona vuelve en {@code MensajeEntranteRecibido.botonId}, tipo {@code BOTON}.
     *
     * <p>Se valida aquí, antes del gate, lo que no tiene arreglo en el canal: un menú sin opciones
     * o con botones <i>y</i> filas a la vez. Lo que sí se arregla —títulos largos— lo recorta el
     * gateway.
     */
    public static PeticionEnvio interactivo(UUID asistenteId, String telefono, MensajeInteractivo mensaje,
                                            OrigenEnvio origen) {
        if (mensaje == null) {
            throw new IllegalArgumentException("mensaje interactivo nulo");
        }
        if (mensaje.botones().isEmpty() == mensaje.filas().isEmpty()) {
            throw new IllegalArgumentException("un mensaje interactivo lleva botones o filas, exactamente uno de los dos");
        }
        return new PeticionEnvio(asistenteId, telefono, Tipo.INTERACTIVO, null, null, null, null,
                mensaje.texto(), mensaje, origen, null, null, null);
    }

    /** Un archivo por enlace con su pie opcional: una bienvenida con la ventana abierta (specs/019). */
    public static PeticionEnvio medio(UUID asistenteId, String telefono, MedioPorEnlace medio, String pie,
                                      OrigenEnvio origen) {
        if (medio == null) {
            throw new IllegalArgumentException("medio nulo");
        }
        return new PeticionEnvio(asistenteId, telefono, Tipo.MEDIO, null, null, null, null, pie, null, origen, null,
                null, medio);
    }

    /** Plantilla con el archivo en el encabezado: una bienvenida con la ventana cerrada (specs/019). */
    public static PeticionEnvio plantillaConMedio(UUID asistenteId, String telefono, String plantilla,
                                                  List<String> params, MedioPorEnlace medio, OrigenEnvio origen) {
        if (medio == null) {
            throw new IllegalArgumentException("medio nulo");
        }
        return new PeticionEnvio(asistenteId, telefono, Tipo.PLANTILLA_CON_MEDIO, plantilla, params, null, null, null,
                null, origen, null, null, medio);
    }
}
