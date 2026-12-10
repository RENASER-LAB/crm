package com.renaser.crm.renaser_crm.difusiones.dominio;

import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lo que va en cada {@code {{n}}} de la plantilla (FR-011): un texto fijo o {@code {nombre}}, que es el primer nombre de la
 * persona. Si falta el nombre se usa el texto de respaldo que escribió el operador; el respaldo puede ser el token exacto
 * {@code {telefono}}, que pone el número nacional de 9 dígitos con espacios («987 654 321»), y si el operador no escribe
 * ninguno vale «de nuevo». Cualquier otro texto de respaldo se usa tal cual. Ninguna variable puede quedar vacía,
 * porque Meta rechaza el envío. Sin saltos de línea ni tabulaciones, que Meta tampoco admite en una variable.
 */
public final class ValoresDeVariables {

    static final String NOMBRE = "{nombre}";
    static final String TELEFONO = "{telefono}";
    /** Lo que va donde {nombre} si la persona no tiene nombre y el operador no escribió un respaldo. */
    public static final String RESPALDO_POR_DEFECTO = "de nuevo";

    /** Las variables no sirven: falta alguna o está en blanco. */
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
     * @param respaldo  lo que va donde {@code {nombre}} si falta el nombre; en blanco o nulo, «de nuevo»
     * @throws Invalidos si falta alguna o está en blanco
     */
    public static ValoresDeVariables de(Map<String, String> variables, String respaldo, int cantidad) {
        Map<String, String> limpias = new LinkedHashMap<>();
        for (int n = 1; n <= cantidad; n++) {
            String valor = variables == null ? null : variables.get(String.valueOf(n));
            if (valor == null || valor.isBlank()) {
                throw new Invalidos("La variable {{" + n + "}} está vacía: escribe un texto o {nombre}.");
            }
            limpias.put(String.valueOf(n), valor.strip());
        }
        String r = respaldo == null ? "" : sinSaltos(respaldo);
        return new ValoresDeVariables(limpias, r.isBlank() ? RESPALDO_POR_DEFECTO : r);
    }

    /** Las variables ya llenas para una persona de quien no se muestra el teléfono: {@code {telefono}} cae en «de nuevo». */
    public Map<String, String> para(String nombre) {
        return para(nombre, null);
    }

    /** @param telefono E.164 con «+»; solo se usa si el respaldo es {@code {telefono}} y la persona no tiene nombre */
    public Map<String, String> para(String nombre, String telefono) {
        String primero = nombre == null ? "" : TextoDeInteres.primerNombre(nombre);
        String quien = !primero.isBlank() ? primero : respaldo.equals(TELEFONO) ? numeroNacional(telefono) : respaldo;
        Map<String, String> llenas = new LinkedHashMap<>();
        plantilla.forEach((n, valor) -> llenas.put(n, sinSaltos(valor.replace(NOMBRE, quien))));
        return llenas;
    }

    /** «+51987654321» → «987 654 321». Un número de otro país se deja con su código y sin formato; sin teléfono, el respaldo por defecto. */
    private static String numeroNacional(String telefono) {
        if (telefono == null || telefono.isBlank()) {
            return RESPALDO_POR_DEFECTO;
        }
        String digitos = telefono.replaceAll("\\D", "");
        if (digitos.length() == 11 && digitos.startsWith("51")) {
            String n = digitos.substring(2);
            return n.substring(0, 3) + " " + n.substring(3, 6) + " " + n.substring(6);
        }
        return digitos.isEmpty() ? RESPALDO_POR_DEFECTO : "+" + digitos;
    }

    private static String sinSaltos(String texto) {
        return texto.replaceAll("\\s+", " ").strip();
    }
}
