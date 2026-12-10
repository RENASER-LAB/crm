package com.renaser.crm.renaser_crm.shared;

import java.util.Map;

/** 422 con un mensaje en llano por campo ({@code ErroresPorCampo} del contrato): no se guardó nada. Lo usan los módulos de la spec 044. */
public class ErroresPorCampoException extends RuntimeException {

    private final Map<String, String> campos;

    public ErroresPorCampoException(Map<String, String> campos) {
        super("Revisa lo marcado: no se guardó nada.");
        this.campos = Map.copyOf(campos);
    }

    public Map<String, String> campos() {
        return campos;
    }
}
