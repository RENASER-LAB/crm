package com.renaser.crm.renaser_crm.redes.aplicacion;

/**
 * La publicación ya no existe en la red, o la clave ya no puede leerla (specs/008, research R7). Es la
 * respuesta de Meta con el código 100 y el subcódigo 33 («el objeto no existe o no se puede cargar»),
 * en las llamadas que piden una publicación concreta.
 *
 * <p><b>No es un {@link FalloMeta}</b>: si lo fuera, la caché enseñaría la copia de algo que ya no
 * existe. La API responde 404 con {@code codigo: PUBLICACION_NO_EXISTE}. Meta da ese mismo error cuando
 * falta un permiso, así que el mensaje no afirma más de lo que se sabe. Nunca lleva la clave.
 */
public class PublicacionNoExiste extends RuntimeException {

    public static final String CODIGO = "PUBLICACION_NO_EXISTE";

    public PublicacionNoExiste() {
        super("La publicación ya no existe en la red o la clave ya no puede leerla.");
    }

    /** El de la API ({@code ProblemaRedes.codigo}). */
    public String codigo() {
        return CODIGO;
    }
}
