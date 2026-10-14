package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.Map;

/**
 * Lo que no vale de un formulario, campo por campo y en llano (422 {@code {campos}}): la consola pone
 * cada mensaje junto a su campo y no borra lo ya escrito. No se crea ni se cambia nada.
 *
 * <p>Las claves son las rutas del cuerpo del contrato: {@code evento.nombre}, {@code campana.ciudad},
 * {@code campana.dias.0.fecha}…
 */
public class CamposInvalidosException extends RuntimeException {

    private final Map<String, String> campos;

    public CamposInvalidosException(Map<String, String> campos) {
        super(campos.size() == 1 ? campos.values().iterator().next()
                : "Revisa los " + campos.size() + " campos marcados");
        this.campos = Map.copyOf(campos);
    }

    public Map<String, String> campos() {
        return campos;
    }
}
