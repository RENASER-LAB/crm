package com.renaser.crm.renaser_crm.campanas.infraestructura;

/**
 * Dónde vive el HTML de cada versión. Las claves nunca se reescriben: una versión es un objeto nuevo.
 *
 * <p>Implementaciones: {@link AlmacenLandingsS3} en producción y {@link AlmacenLandingsEnDisco} en
 * dev y tests. Cambiar de almacén es escribir otra, no tocar el módulo.
 */
public interface AlmacenLandings {

    void guardar(String clave, byte[] contenido);

    byte[] leer(String clave);

    /** El almacén no respondió. La subida se aborta sin tocar la base (502). */
    class AlmacenNoDisponibleException extends RuntimeException {
        public AlmacenNoDisponibleException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
