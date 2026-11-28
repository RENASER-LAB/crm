package com.renaser.crm.renaser_crm.campanas.infraestructura;

import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;

/**
 * Dónde vive el HTML de cada versión, y la foto del flyer (specs/003, T030). Las claves nunca se
 * reescriben: una versión es un objeto nuevo.
 *
 * <p>Implementaciones: {@link AlmacenLandingsS3} en producción y {@link AlmacenLandingsEnDisco} en
 * dev y tests. Cambiar de almacén es escribir otra, no tocar el módulo.
 */
public interface AlmacenLandings extends AlmacenDeArchivos {

    String HTML = "text/html; charset=utf-8";

    /** El HTML de una landing. */
    default void guardar(String clave, byte[] contenido) {
        guardar(clave, contenido, HTML);
    }

    // guardar(clave, contenido, tipo), leer(clave) y AlmacenNoDisponibleException vienen del puerto AlmacenDeArchivos.
}
