package com.renaser.crm.renaser_crm.difusiones.dominio;

import com.renaser.crm.renaser_crm.shared.NombreDeColumna;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Dónde está cada dato en la cabecera de la lista importada (FR-002). Se reconocen por nombre, sin mayúsculas ni tildes:
 * {@code telefono} (o {@code celular}, {@code numero}, {@code whatsapp}) y {@code acepto} (o {@code acepta},
 * {@code consentimiento}) son obligatorias; {@code nombre} y {@code fecha_aceptacion} son opcionales y valen {@code -1}
 * si no vienen.
 */
public record ColumnasDeLista(int telefono, int acepto, int nombre, int fechaAceptacion) {

    private static final Set<String> TELEFONO = Set.of("telefono", "celular", "numero", "whatsapp");
    private static final Set<String> ACEPTO = Set.of("acepto", "acepta", "consentimiento");
    private static final Set<String> NOMBRE = Set.of("nombre");
    private static final Set<String> FECHA = Set.of("fechaaceptacion");

    /** Faltan columnas obligatorias; el mensaje dice cuáles, en palabras del equipo. */
    public static final class Faltan extends RuntimeException {
        public Faltan(String mensaje) {
            super(mensaje);
        }
    }

    /** @throws Faltan si no hay columna de teléfono o de «acepto» */
    public static ColumnasDeLista reconocer(List<String> cabecera) {
        List<String> claves = cabecera.stream().map(NombreDeColumna::clave).toList();
        int telefono = primera(claves, TELEFONO), acepto = primera(claves, ACEPTO);
        if (telefono < 0 || acepto < 0) {
            List<String> faltan = new ArrayList<>();
            if (telefono < 0) {
                faltan.add("«telefono» (o celular, numero, whatsapp)");
            }
            if (acepto < 0) {
                faltan.add("«acepto» (o acepta, consentimiento)");
            }
            throw new Faltan("Faltan columnas: el archivo necesita " + String.join(" y ", faltan)
                    + ", y si quieres «nombre» y «fecha_aceptacion».");
        }
        return new ColumnasDeLista(telefono, acepto, primera(claves, NOMBRE), primera(claves, FECHA));
    }

    private static int primera(List<String> claves, Set<String> nombres) {
        for (int i = 0; i < claves.size(); i++) {
            if (nombres.contains(claves.get(i))) {
                return i;
            }
        }
        return -1;
    }
}
