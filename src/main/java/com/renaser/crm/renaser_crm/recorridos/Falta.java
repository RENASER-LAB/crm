package com.renaser.crm.renaser_crm.recorridos;

/**
 * Algo que impide publicar la conversación de una campaña, dicho en palabras de la consola.
 *
 * @param paso    id del paso donde está; {@code null} si es de todo el flujo
 * @param campo   dónde: {@code mensaje}, {@code opciones}, {@code recordatorio}, {@code estado}, {@code pasos}…
 * @param mensaje qué pasa y cómo arreglarlo, en español llano
 */
public record Falta(String paso, String campo, String mensaje) {
}
