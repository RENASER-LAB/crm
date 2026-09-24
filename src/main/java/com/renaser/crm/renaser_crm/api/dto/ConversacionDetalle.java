package com.renaser.crm.renaser_crm.api.dto;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * El hilo completo de una conversación, en orden cronológico ascendente.
 *
 * <p>Aquí el teléfono va <b>completo</b>: quien abre una conversación concreta suele estar a punto
 * de llamar o escribir a esa persona, y enmascarado no sirve para eso. En la lista va tapado.
 *
 * @param ventanaExpiraEn cuándo se cierra la ventana de servicio de WhatsApp, derivado del último
 *                        entrante. {@code null} si nunca escribió: entonces sólo se le puede
 *                        mandar una plantilla aprobada
 * @param contactoId      el id de su ficha de contacto ({@code /contactos/:id})
 */
public record ConversacionDetalle(UUID id, String telefono, String telefonoEnmascarado,
                                  String nombre, UUID asistenteId, String evento,
                                  Estado estadoAsistente, boolean ventanaAbierta,
                                  Instant ventanaExpiraEn, List<Mensaje> mensajes, UUID contactoId) {

    /** Sin ficha enlazada: la forma de antes, que siguen usando quienes no la necesitan. */
    public ConversacionDetalle(UUID id, String telefono, String telefonoEnmascarado, String nombre,
                               UUID asistenteId, String evento, Estado estadoAsistente, boolean ventanaAbierta,
                               Instant ventanaExpiraEn, List<Mensaje> mensajes) {
        this(id, telefono, telefonoEnmascarado, nombre, asistenteId, evento, estadoAsistente, ventanaAbierta,
                ventanaExpiraEn, mensajes, null);
    }

    /**
     * Un mensaje del hilo.
     *
     * @param plantilla nombre de la plantilla de Meta cuando {@code tipo=PLANTILLA}. Se expone a
     *                  propósito: ni la app de WhatsApp Business lo mostraba, y es lo que permite
     *                  ver de un vistazo qué plantilla se disparó y si era la correcta
     * @param botonId   para {@code tipo=BOTON} el texto suele venir vacío y lo que lleva el
     *                  significado es esto ({@code CONFIRMO}, {@code NO_PODRE})
     * @param flowDatos JSON en crudo con las respuestas del formulario, para {@code tipo=FLOW}
     * @param estado          sólo tiene sentido en los salientes. Es el vocabulario de
     *                        {@code EstadoOutbox}, que viene tal cual del webhook de Meta:
     *                        {@code ACEPTADO}, {@code SENT}, {@code DELIVERED}, {@code READ},
     *                        {@code FAILED}, {@code RECHAZADO}, {@code SUPRIMIDO},
     *                        {@code DIFERIDO}
     * @param etiqueta        el nombre de la plantilla en cristiano, para la consola
     * @param estadoLegible   el estado en cristiano, sin mejorarlo: un {@code ACEPTADO} se lee
     *                        «Enviado» y no «Entregado»
     * @param motivo          por qué no salió. Es el motivo del gate o el error de Graph —el
     *                        {@code 131042} de facturación acaba aquí— y sólo viaja para quien
     *                        ya está autenticado en el panel
     * @param params          instantánea de los parámetros con los que se mandó la plantilla,
     *                        como JSON. Se guardó al enviar: no se recalcula al leer
     */
    public record Mensaje(UUID id, String direccion, String tipo, String texto, String plantilla,
                          String botonId, String flowId, String flowDatos, String estado,
                          String etiqueta, String estadoLegible, String motivo, String params,
                          Instant creadoEn) {
    }
}
