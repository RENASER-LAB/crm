package com.renaser.crm.renaser_crm.difusiones.dominio;

import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lo que va en cada {@code {{n}}} de la plantilla (FR-011): un texto fijo o {@code {nombre}}, que es el primer nombre de la
 * persona. Si falta el nombre se usa el texto de respaldo que escribió el operador. Ninguna variable puede quedar vacía,
 * porque Meta rechaza el envío. Sin saltos de línea ni tabulaciones, que Meta tampoco admite en una variable.
 */
public final class ValoresDeVariables {

    static final String NOMBRE = "{nombre}";

    /** Las variables no sirven: falta alguna, está en blanco o se usa {@code {nombre}} sin respaldo. */
    public static final class Invalidos extends RuntimeException {
        public Invalidos(String mensaje) {
            super(mensaje);
        }
    }

    private final Map<String, String> plantilla;
    private final String respaldo;

    private ValoresDeVariables(Map<String, String> plantilla, String respaldo) {
        this.plantilla = plantilla;
        this.respaldo = respaldo;
    }

    /**
     * @param variables lo que escribió el operador por número ({@code "1"}, {@code "2"}…)
     * @param cantidad  cuántas variables tiene la plantilla
     * @throws Invalidos si falta alguna, está en blanco o se usa {@code {nombre}} sin respaldo
     */
    public static ValoresDeVariables de(Map<String, String> variables, String respaldo, int cantidad) {
        Map<String, String> limpias = new LinkedHashMap<>();
        boolean usaNombre = false;
        for (int n = 1; n <= cantidad; n++) {
            String valor = variables == null ? null : variables.get(String.valueOf(n));
            if (valor == null || valor.isBlank()) {
                throw new Invalidos("La variable {{" + n + "}} está vacía: escribe un texto o {nombre}.");
            }
            usaNombre |= valor.contains(NOMBRE);
            limpias.put(String.valueOf(n), valor.strip());
        }
        String r = respaldo == null ? "" : sinSaltos(respaldo);
        if (usaNombre && r.isBlank()) {
            throw new Invalidos("Escribe el texto de respaldo (por ejemplo «hola») para quienes no tienen nombre.");
        }
        return new ValoresDeVariables(limpias, r);
    }

    /** Las variables ya llenas para esa persona. */
    public Map<String, String> para(String nombre) {
        String primero = nombre == null ? "" : TextoDeInteres.primerNombre(nombre);
        String quien = primero.isBlank() ? respaldo : primero;
        Map<String, String> llenas = new LinkedHashMap<>();
        plantilla.forEach((n, valor) -> llenas.put(n, sinSaltos(valor.replace(NOMBRE, quien))));
        return llenas;
    }

    private static String sinSaltos(String texto) {
        return texto.replaceAll("\\s+", " ").strip();
    }
}
