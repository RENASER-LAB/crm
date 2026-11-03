package com.renaser.crm.renaser_crm.campanas.medicion;

import java.util.List;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lo que tiene un HTML subido para medirlo (specs/025): se guarda con la versión ({@code campana_version.deteccion}).
 *
 * @param pixeles    los Pixel que inicia ({@code fbq('init', …)} o la imagen {@code facebook.com/tr?id=…}), en orden
 * @param eventos    los eventos estándar que envía ({@code PageView}, {@code Lead}…)
 * @param secciones  cada {@code <section>} y cada bloque con {@code id}, con el nombre de su primer título
 * @param whatsapp   cuántos enlaces a WhatsApp ({@code wa.me}, {@code api.whatsapp.com}) tiene
 * @param pago       cuántos enlaces de pago (el de la campaña o de Hotmart)
 * @param registro   cuántos enlaces llevan al formulario de inscripción
 * @param formulario el selector del formulario de inscripción, si lo hay: ahí cuenta «empezó el formulario»
 */
public record Deteccion(List<String> pixeles, List<String> eventos, List<Seccion> secciones, int whatsapp, int pago,
                        int registro, String formulario) {

    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    public static final Deteccion VACIA = new Deteccion(List.of(), List.of(), List.of(), 0, 0, 0, null);

    public Deteccion {
        pixeles = pixeles == null ? List.of() : List.copyOf(pixeles);
        eventos = eventos == null ? List.of() : List.copyOf(eventos);
        secciones = secciones == null ? List.of() : List.copyOf(secciones);
    }

    /**
     * @param id     el valor de {@code data-seccion} que pone el montaje (minúsculas, números, {@code -} y {@code _})
     * @param titulo el texto de su primer título, o {@code null}
     */
    public record Seccion(String id, String titulo) {
    }

    public boolean tienePixel() {
        return !pixeles.isEmpty();
    }

    public boolean tieneSeccion(String id) {
        return secciones.stream().anyMatch(s -> s.id().equals(id));
    }

    public String escribir() {
        return JSON.writeValueAsString(this);
    }

    public static Deteccion leer(String json) {
        return json == null || json.isBlank() ? null : JSON.readValue(json, Deteccion.class);
    }
}
