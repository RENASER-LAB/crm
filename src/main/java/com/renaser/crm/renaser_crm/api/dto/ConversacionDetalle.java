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
 */
public record ConversacionDetalle(UUID id, String telefono, String telefonoEnmascarado,
                                  String nombre, UUID asistenteId, String evento,
                                  Estado estadoAsistente, boolean ventanaAbierta,
                                  Instant ventanaExpiraEn, List<Mensaje> mensajes) {

    /**
     * Un mensaje del hilo.
     *
     * @param plantilla nombre de la plantilla de Meta cuando {@code tipo=PLANTILLA}. Se expone a
     *                  propósito: ni la app de WhatsApp Business lo mostraba, y es lo que permite
     *                  ver de un vistazo qué plantilla se disparó y si era la correcta
     * @param botonId   para {@code tipo=BOTON} el texto suele venir vacío y lo que lleva el
     *                  significado es esto ({@code CONFIRMO}, {@code NO_PODRE})
     * @param flowDatos JSON en crudo con las respuestas del formulario, para {@code tipo=FLOW}
     * @param estado    sólo tiene sentido en los salientes: {@code ENCOLADO}, {@code ENVIADO},
     *                  {@code ENTREGADO}, {@code LEIDO}, {@code FALLIDO}
     */
    public record Mensaje(UUID id, String direccion, String tipo, String texto, String plantilla,
                          String botonId, String flowId, String flowDatos, String estado,
                          Instant creadoEn) {
    }
}
