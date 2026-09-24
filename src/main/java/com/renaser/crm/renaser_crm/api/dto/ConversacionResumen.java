package com.renaser.crm.renaser_crm.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Una fila del panel izquierdo de la vista de conversaciones.
 *
 * @param telefono       enmascarado a propósito: la lista es lo que queda a la vista en una
 *                       pantalla compartida durante el evento. El número completo sale al abrir
 *                       la conversación, que es cuando alguien de verdad lo necesita.
 * @param nombre         del asistente, o {@code null} si quien escribe no está inscrito
 * @param asistenteId    {@code null} para quien escribe sin estar inscrito; la vista lo pinta
 *                       igual, con el teléfono como título
 * @param sinLeer        entrantes posteriores al último saliente. No es un «no leído» de verdad
 *                       —nadie marca nada como leído— sino «cuántas veces escribió desde que le
 *                       respondimos», que es la pregunta que importa en la puerta
 * @param ventanaAbierta si se le puede escribir texto libre. Se deriva de
 *                       {@code ultimo_entrante_en + 24 h} y no de la columna
 *                       {@code ventana_expira_en}, que está en la tabla pero la entidad no mapea
 *                       y nadie rellena: sale nula en todas las filas
 * @param atencion       si hace falta una persona: {@code RESPONDER} (escribió y nada le llegó
 *                       después), {@code PASADO_AL_EQUIPO} (el bot le dijo «le pasamos tu mensaje al
 *                       equipo» y nadie siguió) o {@code null}. Solo con la ventana abierta: pasada
 *                       la ventana ya no se le puede contestar con texto libre
 * @param ultimoRespondio quién escribió lo último que cuenta: {@code PERSONA}, {@code BOT} (bot o
 *                       agenda) o {@code EQUIPO} (alguien desde la consola); {@code null} sin
 *                       mensajes
 * @param temperatura    la más alta de su interés, o {@code null} si nunca quedó anotado
 * @param etiquetas      las que el equipo le puso en su ficha
 * @param contactoId     el id de su ficha de contacto ({@code /contactos/:id})
 */
public record ConversacionResumen(UUID id, String telefono, String nombre, UUID asistenteId,
                                  String evento, String ultimoMensaje,
                                  String ultimoMensajeDireccion, Instant ultimaActividad,
                                  long sinLeer, boolean ventanaAbierta, String atencion,
                                  String ultimoRespondio, String temperatura, List<String> etiquetas,
                                  UUID contactoId) {
}
