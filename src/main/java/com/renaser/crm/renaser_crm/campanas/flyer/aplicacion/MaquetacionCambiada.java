package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import java.util.Objects;

/**
 * 409: otra persona (u otra pestaña) guardó la maquetación de este formato desde que se abrió
 * (specs/005, research R4). No se guardó nada; {@link #actual()} es la vigente, para que la consola
 * ofrezca «Cargar la suya» o «Quedarme con la mía».
 */
public class MaquetacionCambiada extends RuntimeException {

    private final ConsultaFlyer.MaquetacionVista actual;

    public MaquetacionCambiada(ConsultaFlyer.MaquetacionVista actual) {
        super(mensaje(actual));
        this.actual = Objects.requireNonNull(actual, "actual");
    }

    public ConsultaFlyer.MaquetacionVista actual() {
        return actual;
    }

    private static String mensaje(ConsultaFlyer.MaquetacionVista actual) {
        return actual.actualizadoPor() == null
                ? "La maquetación de este formato cambió mientras la editabas"
                : actual.actualizadoPor() + " guardó la maquetación de este formato mientras la editabas (revisión "
                        + actual.revision() + ")";
    }
}
