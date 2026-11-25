package com.renaser.crm.renaser_crm.agente.dominio;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Los cinco textos que el agente dice por sí mismo (FR-09). Las claves son fijas. Un texto vacío significa «el texto neutro del bot»: en el código
 * no hay ningún texto de marca. Cada texto admite las variables {@code {nombre}}, {@code {marca}} y {@code {asistente}}.
 */
public final class TextosDelAgente {

    public static final List<String> CLAVES = List.of("es_asistente", "pase_humano", "sin_dato", "captura_recibida", "respaldo");
    public static final Set<String> VARIABLES = Set.of("nombre", "marca", "asistente");
    public static final int MAXIMO = 600;

    private static final Pattern LLAVES = Pattern.compile("\\{([^{}]*)\\}");

    /** Una variable entre llaves que no es {nombre}, {marca} ni {asistente}. */
    public static final class VariableDesconocida extends IllegalArgumentException {
        public VariableDesconocida(String mensaje) {
            super(mensaje);
        }
    }

    private TextosDelAgente() {
    }

    /** Todos vacíos: así nace una marca. */
    public static Map<String, String> vacios() {
        Map<String, String> m = new LinkedHashMap<>();
        CLAVES.forEach(c -> m.put(c, ""));
        return m;
    }

    /**
     * Completa las cinco claves y las deja limpias, o dice qué está mal.
     *
     * @throws IllegalArgumentException con el motivo en llano: clave desconocida, texto largo o variable desconocida
     */
    public static Map<String, String> validar(Map<String, String> recibidos) {
        Map<String, String> limpios = vacios();
        if (recibidos == null) return limpios;
        for (var e : recibidos.entrySet()) {
            if (!CLAVES.contains(e.getKey())) {
                throw new IllegalArgumentException("«" + e.getKey() + "» no es un texto del agente. Los textos son " + String.join(", ", CLAVES) + ".");
            }
            String texto = e.getValue() == null ? "" : e.getValue().strip();
            if (texto.codePointCount(0, texto.length()) > MAXIMO) {
                throw new IllegalArgumentException("El texto «" + e.getKey() + "» tiene hasta " + MAXIMO + " caracteres.");
            }
            Matcher m = LLAVES.matcher(texto);
            while (m.find()) {
                if (!VARIABLES.contains(m.group(1))) {
                    throw new VariableDesconocida("En «" + e.getKey() + "» la variable {" + m.group(1)
                            + "} no existe. Usa {nombre}, {marca} o {asistente}.");
                }
            }
            if (texto.replaceAll("\\{[^{}]*\\}", "").matches(".*[{}].*")) {
                throw new IllegalArgumentException("En «" + e.getKey() + "» hay una llave sin cerrar.");
            }
            limpios.put(e.getKey(), texto);
        }
        return limpios;
    }
}
