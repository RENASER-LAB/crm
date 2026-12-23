package com.renaser.crm.renaser_crm.shared.ports;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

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

    /** Lo mismo que {@link #guardar(String, byte[], String)} desde un archivo local y sin cargarlo entero en memoria (spec 053). */
    default void guardarDesde(String clave, Path archivo, String tipo) {
        try {
            guardar(clave, Files.readAllBytes(archivo), tipo);
        } catch (IOException e) {
            throw new AlmacenNoDisponibleException("No se pudo leer lo que se iba a guardar", e);
        }
    }

    /**
     * Un tramo del archivo, para servirlo por partes y sin cargarlo entero (spec 053). Quien lo pide lo cierra, también si lo deja a medias.
     *
     * @param largo cuántos bytes desde {@code desde}; el tramo debe caber en el archivo
     */
    default InputStream abrir(String clave, long desde, long largo) {
        return new ByteArrayInputStream(leer(clave), Math.toIntExact(desde), Math.toIntExact(largo));
    }

    /**
     * Que del archivo no quede nada (spec 053). Donde la credencial puede escribir pero no borrar, deja el objeto vacío: el contenido desaparece
     * igual. Repetirlo no es un error.
     */
    default void eliminar(String clave) {
        borrar(clave);
    }

    /** El almacén no respondió. La subida se aborta sin tocar la base (502). */
    class AlmacenNoDisponibleException extends RuntimeException {
        public AlmacenNoDisponibleException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
