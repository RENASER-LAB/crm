package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.Map;

/**
 * Un 409 con un código que la consola reconoce ({@code clave_reutilizada}, {@code dia_ocupado},
 * {@code nombre_repetido}, {@code version_obsoleta}, {@code faltan_piezas}, {@code en_curso},
 * {@code sin_reintentos}) y un mensaje en llano que se puede enseñar tal cual.
 */
public class ConflictoException extends RuntimeException {

    private final String codigo;
    private final Map<String, Object> extra;

    public ConflictoException(String codigo, String mensaje) {
        this(codigo, mensaje, Map.of());
    }

    /** @param extra propiedades que viajan junto al código (p. ej. {@code pendientes}) */
    public ConflictoException(String codigo, String mensaje, Map<String, Object> extra) {
        super(mensaje);
        this.codigo = codigo;
        this.extra = Map.copyOf(extra);
    }

    public String codigo() {
        return codigo;
    }

    public Map<String, Object> extra() {
        return extra;
    }
}
