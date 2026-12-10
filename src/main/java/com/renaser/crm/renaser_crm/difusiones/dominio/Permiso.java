package com.renaser.crm.renaser_crm.difusiones.dominio;

import java.time.Instant;
import java.util.Map;

/**
 * El permiso con el que se le escribe a una persona (FR-012): de dónde sale ({@code origen}), el texto y la versión que
 * aceptó, cuándo y la evidencia (archivo y fila, o el asistente y su consentimiento). El bot la guarda como la autorización
 * de campaña; sin evidencia no sale nada.
 */
public record Permiso(Origen origen, String texto, String version, Instant aceptadoEn, Map<String, String> evidencia) {

    public enum Origen { IMPORTADO_ACEPTO, INSCRITO_EVENTO }
}
