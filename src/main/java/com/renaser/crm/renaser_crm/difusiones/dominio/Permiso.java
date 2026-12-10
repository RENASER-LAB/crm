package com.renaser.crm.renaser_crm.difusiones.dominio;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * El permiso con el que se le escribe a una persona (FR-012): de dónde sale ({@code origen}), el texto y la versión que
 * aceptó, cuándo y la evidencia (archivo y fila, o el asistente y su consentimiento). El bot la guarda como la autorización
 * de campaña; sin evidencia no sale nada.
 */
public record Permiso(Origen origen, String texto, String version, Instant aceptadoEn, Map<String, String> evidencia) {

    public enum Origen { IMPORTADO_ACEPTO, INSCRITO_EVENTO }

    /** La versión y el texto del permiso de una lista importada: el equipo declara que la persona aceptó (FR-012). */
    public static final String VERSION_IMPORTADA = "difusion-importada-v1";
    public static final String TEXTO_IMPORTADO =
            "La persona aceptó recibir mensajes de WhatsApp, según el archivo que entregó el equipo y que se importó al CRM";

    /**
     * El permiso de quien viene de una lista. {@code aceptadoEn} es cuando el CRM recibió la evidencia (la importación);
     * la fecha que dice el archivo, si vino, va en la evidencia.
     */
    public static Permiso deImportacion(String archivo, int fila, UUID marcaId, UUID listaId, String importadoPor,
                                        Instant importadoEn, String fechaAceptacion) {
        Map<String, String> evidencia = new LinkedHashMap<>();
        evidencia.put("archivo", archivo);
        evidencia.put("fila", String.valueOf(fila));
        evidencia.put("marca_id", marcaId.toString());
        evidencia.put("lista_id", listaId.toString());
        evidencia.put("importado_por", importadoPor);
        evidencia.put("importado_en", importadoEn.toString());
        if (fechaAceptacion != null && !fechaAceptacion.isBlank()) {
            evidencia.put("fecha_aceptacion", fechaAceptacion);
        }
        return new Permiso(Origen.IMPORTADO_ACEPTO, TEXTO_IMPORTADO, VERSION_IMPORTADA, importadoEn, Map.copyOf(evidencia));
    }

    /** El permiso de quien se inscribió en un evento: el texto y la versión que aceptó, y cuándo (su consentimiento). */
    public static Permiso deInscrito(UUID asistenteId, String textoVersion, String textoAceptado, Instant otorgadoEn) {
        return new Permiso(Origen.INSCRITO_EVENTO, textoAceptado, textoVersion, otorgadoEn,
                Map.of("asistente_id", asistenteId.toString()));
    }
}
