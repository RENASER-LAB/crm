package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Los pasos del flujo de un evento que salen con plantilla, con lo que cada uno rellena.
 *
 * <p>{@code variables} es cuántos {@code {{n}}} llena {@code ParametrosPlantilla} para ese paso: una
 * plantilla con otro número sale rechazada por Meta (#132000) delante de un inscrito. {@code imagen}:
 * el paso manda una cabecera de imagen (la entrada con su QR), así que la plantilla la necesita.
 */
public enum PasoPlantilla {
    CONFIRMACION(3, false),
    RECORDATORIO(4, false),
    UBICACION(2, false),
    QR(2, true),
    ENCUESTA(2, false);

    private final int variables;
    private final boolean imagen;

    PasoPlantilla(int variables, boolean imagen) {
        this.variables = variables;
        this.imagen = imagen;
    }

    public int variables() {
        return variables;
    }

    public boolean imagen() {
        return imagen;
    }

    /** El nombre de la plantilla de este paso en esa configuración. */
    public String de(PlantillasEvento plantillas) {
        return switch (this) {
            case CONFIRMACION -> plantillas.confirmacion();
            case RECORDATORIO -> plantillas.recordatorio();
            case UBICACION -> plantillas.ubicacion();
            case QR -> plantillas.qr();
            case ENCUESTA -> plantillas.encuesta();
        };
    }
}
