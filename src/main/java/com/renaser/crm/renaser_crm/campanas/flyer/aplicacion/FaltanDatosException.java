package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import java.util.List;

/**
 * 422: a la campaña le faltan datos para generar (FR-004) y no se llamó a la IA. Lleva qué falta
 * ({@code FaltanDatos} del contrato) para que la consola lo diga exactamente.
 */
public class FaltanDatosException extends RuntimeException {

    private final List<DatosDelFlyer.Falta> faltan;

    public FaltanDatosException(List<DatosDelFlyer.Falta> faltan) {
        super("A la campaña le falta: " + String.join(", ", faltan.stream().map(FaltanDatosException::nombre).toList()));
        this.faltan = List.copyOf(faltan);
    }

    public List<DatosDelFlyer.Falta> faltan() {
        return faltan;
    }

    private static String nombre(DatosDelFlyer.Falta falta) {
        return switch (falta) {
            case FECHA -> "fecha";
            case HORA_INICIO -> "hora de inicio";
            case SEDE -> "sede";
        };
    }
}
