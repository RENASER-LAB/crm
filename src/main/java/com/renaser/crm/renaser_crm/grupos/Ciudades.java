package com.renaser.crm.renaser_crm.grupos;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Las ciudades que cubre un grupo, comparables: sin tildes, en minúsculas, con un solo espacio. El bot hace
 * lo mismo con lo que escribe la persona ({@code dominio/grupos.py}); {@code CiudadesTest} y su par de Python
 * comprueban los mismos casos.
 */
public final class Ciudades {

    private Ciudades() {
    }

    public static String normalizar(String texto) {
        if (texto == null) return "";
        String sinMarcas = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return sinMarcas.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    /** Las ciudades como las escribió el equipo, sin repetir una ya normalizada igual. Clave: la normalizada. */
    public static Map<String, String> unicas(List<String> escritas) {
        Map<String, String> unicas = new LinkedHashMap<>();
        for (String c : escritas == null ? List.<String>of() : escritas) {
            if (c == null) continue;
            String limpia = c.strip().replaceAll("\\s+", " ");
            String clave = normalizar(limpia);
            if (!clave.isEmpty()) unicas.putIfAbsent(clave, limpia);
        }
        return unicas;
    }
}
