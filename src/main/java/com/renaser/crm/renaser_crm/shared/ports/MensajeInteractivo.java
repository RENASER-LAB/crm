package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;

/**
 * Un mensaje con opciones para tocar: botones (hasta 3) o una lista (hasta 10 filas). Es lo que
 * WhatsApp deja mandar gratis y sin plantilla dentro de la ventana de 24 h, después de que la
 * persona escribió.
 *
 * <p>Exactamente uno de {@code botones} o {@code filas} va lleno. Límites de Meta: título de botón
 * ≤ 20 caracteres, título de fila ≤ 24, descripción de fila ≤ 72, texto del botón que abre la lista
 * ≤ 20, cuerpo ≤ 1024. El {@code id} de cada opción vuelve tal cual cuando la persona la toca
 * ({@code MensajeEntranteRecibido.botonId}).
 *
 * @param textoLista el botón que abre la lista («Ver opciones»); solo con {@code filas}
 */
public record MensajeInteractivo(String texto, List<Opcion> botones, String textoLista, List<Opcion> filas) {

    public MensajeInteractivo {
        botones = botones == null ? List.of() : List.copyOf(botones);
        filas = filas == null ? List.of() : List.copyOf(filas);
    }

    public static MensajeInteractivo conBotones(String texto, List<Opcion> botones) {
        return new MensajeInteractivo(texto, botones, null, List.of());
    }

    public static MensajeInteractivo conLista(String texto, String textoLista, List<Opcion> filas) {
        return new MensajeInteractivo(texto, List.of(), textoLista, filas);
    }

    public boolean esLista() {
        return !filas.isEmpty();
    }

    /** @param descripcion solo en filas de lista; puede ser null */
    public record Opcion(String id, String titulo, String descripcion) {

        public static Opcion de(String id, String titulo) {
            return new Opcion(id, titulo, null);
        }
    }
}
