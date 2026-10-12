package com.renaser.crm.renaser_crm.campanas.infraestructura;

/**
 * Dónde vive el HTML de cada versión, y la foto del flyer (specs/003, T030). Las claves nunca se
 * reescriben: una versión es un objeto nuevo.
 *
 * <p>Implementaciones: {@link AlmacenLandingsS3} en producción y {@link AlmacenLandingsEnDisco} en
 * dev y tests. Cambiar de almacén es escribir otra, no tocar el módulo.
 */
public interface AlmacenLandings {

    String HTML = "text/html; charset=utf-8";

    /** El HTML de una landing. */
    default void guardar(String clave, byte[] contenido) {
        guardar(clave, contenido, HTML);
    }

    /** @param tipo el {@code Content-Type} con que se guarda el objeto */
    void guardar(String clave, byte[] contenido, String tipo);

    byte[] leer(String clave);

    /** El almacén no respondió. La subida se aborta sin tocar la base (502). */
    class AlmacenNoDisponibleException extends RuntimeException {
        public AlmacenNoDisponibleException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
