package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Dónde viven los archivos que sube la consola (logo de la marca, foto y notas de voz del asistente, y lo que ya guardan las
 * campañas). Las claves nunca se reescriben: reemplazar un archivo es guardar otro con clave nueva.
 *
 * <p>Lo implementan el almacén de disco (dev y tests) y el de S3 (producción); el módulo de campañas los arma y expone este
 * puerto para que {@code marcas} y {@code conversationclient} no importen sus tripas (spec 038).
 */
public interface AlmacenDeArchivos {

    /** @param tipo el {@code Content-Type} con que se guarda el objeto */
    void guardar(String clave, byte[] contenido, String tipo);

    byte[] leer(String clave);

    /** Quita el archivo (spec 044: el video de un testimonio revocado). Borrar lo que no existe no es un error. */
    void borrar(String clave);

    /** El almacén no respondió. La subida se aborta sin tocar la base (502). */
    class AlmacenNoDisponibleException extends RuntimeException {
        public AlmacenNoDisponibleException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
