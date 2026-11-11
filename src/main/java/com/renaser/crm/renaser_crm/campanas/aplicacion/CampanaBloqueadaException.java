package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.List;

/** No se puede publicar. Los motivos son los códigos del contrato, para que la consola los explique. */
public class CampanaBloqueadaException extends RuntimeException {

    public enum Motivo {
        SIN_VERSION,
        REVISION_EN_CURSO,
        REVISION_DESACTUALIZADA,
        HALLAZGOS_ABIERTOS,
        MAPEO_INCOMPLETO,
        FALTA_CONFIRMACION_MANUAL,
        ARCHIVADA,
        /** specs/033, paso 3: falta guardar el Pixel y las etapas. */
        MEDICION_PENDIENTE,
        /** specs/033, paso 4: falta decir dónde vivirá la página. */
        DIRECCION_PENDIENTE,
        /** specs/033, paso 4: su dominio todavía no puede inscribir (CORS_ORIGENES). */
        DOMINIO_NO_HABILITADO
    }

    private final List<Motivo> motivos;

    public CampanaBloqueadaException(List<Motivo> motivos) {
        super("No se puede publicar: " + motivos);
        this.motivos = List.copyOf(motivos);
    }

    public List<Motivo> motivos() {
        return motivos;
    }
}
