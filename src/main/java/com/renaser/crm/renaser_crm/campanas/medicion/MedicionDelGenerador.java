package com.renaser.crm.renaser_crm.campanas.medicion;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lo que informa el panel del generador al publicar una versión (specs/025, AC-19): el Pixel que usa la landing
 * ({@code seguimiento.pixel_id} o el de la marca), si se compiló con el Pixel real o con el de prueba
 * ({@code PUBLIC_PIXEL_MODO}), el prefijo y las etapas resueltas. Se guarda con la versión
 * ({@code campana_version.medicion}) y no se edita en el CRM: se cambia en el generador.
 *
 * @param modo {@code real} o {@code prueba}
 */
public record MedicionDelGenerador(String pixelId, String modo, String prefijo, List<Etapa> etapas) {

    public static final String REAL = "real";
    public static final String PRUEBA = "prueba";

    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private static final Pattern PIXEL = Pattern.compile("\\d{10,20}");
    private static final Pattern PREFIJO = Pattern.compile("[A-Za-z0-9_]{1,44}");
    /** Los mismos disparadores que el kit, cuestionario incluido (embudo.ts). */
    private static final Pattern DISPARADOR = Pattern.compile(
            "entro|formulario|registro|califico|clic:(registro|whatsapp|pago)|bajo:(25|50|75|100)|seccion:[a-z0-9_-]{1,40}|paso:[1-9][0-9]?");

    public MedicionDelGenerador {
        etapas = etapas == null ? List.of() : List.copyOf(etapas);
    }

    public record Etapa(String nombre, String disparador, Integer orden, String evento) {
    }

    /** Envía de verdad a Meta: con el Pixel real y un Pixel. */
    public boolean real() {
        return REAL.equals(modo) && pixelId != null;
    }

    /** Lo que no cuadra, en llano; vacío si se puede guardar. */
    public List<String> problemas() {
        List<String> problemas = new ArrayList<>();
        if (pixelId != null && !PIXEL.matcher(pixelId).matches()) {
            problemas.add("El Pixel tiene que ser un número de 10 a 20 dígitos");
        }
        if (!REAL.equals(modo) && !PRUEBA.equals(modo)) {
            problemas.add("El modo del Pixel tiene que ser «real» o «prueba»");
        }
        if (prefijo != null && !PREFIJO.matcher(prefijo).matches()) {
            problemas.add("El prefijo solo lleva letras sin tilde, números y _");
        }
        if (etapas.size() > EtapasMeta.MAX_ETAPAS) {
            problemas.add("Hay más de " + EtapasMeta.MAX_ETAPAS + " etapas");
        }
        Set<String> eventos = new HashSet<>();
        for (Etapa e : etapas) {
            String nombre = e == null || e.nombre() == null ? "" : e.nombre().strip();
            if (nombre.isEmpty() || nombre.length() > EtapasMeta.MAX_NOMBRE || EtapasMeta.clave(nombre).isEmpty()) {
                problemas.add("Una etapa no tiene un nombre válido");
                continue;
            }
            if (e.disparador() == null || !DISPARADOR.matcher(e.disparador()).matches()) {
                problemas.add("La etapa «" + nombre + "» no tiene un momento válido");
            }
            if (e.orden() == null || e.orden() < 1 || e.orden() > EtapasMeta.MAX_ETAPAS) {
                problemas.add("La etapa «" + nombre + "» no tiene un orden válido");
            }
            String esperado = EtapasMeta.evento(prefijo, nombre);
            if (!esperado.equals(e.evento())) {
                problemas.add("La etapa «" + nombre + "» va a Meta como " + e.evento() + " y el CRM espera " + esperado);
            } else if (esperado.length() > EtapasMeta.MAX_NOMBRE_EVENTO) {
                problemas.add("La etapa «" + nombre + "» pasa de " + EtapasMeta.MAX_NOMBRE_EVENTO + " letras en Meta");
            }
            if (!eventos.add(esperado)) {
                problemas.add("Hay dos etapas con el nombre «" + nombre + "»");
            }
        }
        return problemas;
    }

    public String escribir() {
        return JSON.writeValueAsString(this);
    }

    public static MedicionDelGenerador leer(String json) {
        return json == null || json.isBlank() ? null : JSON.readValue(json, MedicionDelGenerador.class);
    }
}
