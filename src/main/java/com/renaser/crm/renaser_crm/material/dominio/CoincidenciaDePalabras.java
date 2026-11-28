package com.renaser.crm.renaser_crm.material.dominio;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Cómo se comparan las palabras clave con lo que escribe la persona (spec 040, D-02): sin tildes ni mayúsculas y por palabra completa
 * («ficha» coincide con «la ficha del lote» y no con «fichaje»). Una palabra clave de varias palabras coincide si aparece entera y seguida.
 *
 * <p>El bot tiene su propio espejo en Python con los mismos casos de prueba (los de {@code CoincidenciaDePalabrasTest}): si cambia uno, cambia el otro.
 */
public final class CoincidenciaDePalabras {

    private CoincidenciaDePalabras() {
    }

    /** Minúsculas, sin tildes, solo letras y números separados por un espacio. */
    public static String normalizar(String texto) {
        if (texto == null) return "";
        String sinTildes = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return sinTildes.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    /** ¿Alguna de las palabras clave aparece completa en el mensaje? */
    public static boolean coincide(String mensaje, List<String> palabras) {
        return aciertos(mensaje, palabras) > 0;
    }

    /** Cuántas palabras clave distintas aparecen completas: sirve para ordenar cuando coinciden varias piezas. */
    public static int aciertos(String mensaje, List<String> palabras) {
        String texto = " " + normalizar(mensaje) + " ";
        Set<String> vistas = new LinkedHashSet<>();
        for (String palabra : palabras) {
            String clave = normalizar(palabra);
            if (!clave.isEmpty() && texto.contains(" " + clave + " ")) vistas.add(clave);
        }
        return vistas.size();
    }

    /** Las palabras como las escribió el equipo (sin espacios de más), sin repetir según la comparación y en el orden en que llegaron. */
    public static List<String> limpiar(List<String> crudas) {
        java.util.Map<String, String> unicas = new java.util.LinkedHashMap<>();
        if (crudas != null) {
            for (String cruda : crudas) {
                if (cruda == null) continue;
                String normal = normalizar(cruda);
                if (!normal.isEmpty()) unicas.putIfAbsent(normal, cruda.strip().replaceAll("\\s+", " "));
            }
        }
        return new ArrayList<>(unicas.values());
    }
}
