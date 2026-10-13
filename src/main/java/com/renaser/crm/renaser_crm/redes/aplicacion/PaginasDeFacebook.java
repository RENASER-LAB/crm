package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PaginaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PublicacionFacebook;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/**
 * Las páginas de Facebook y sus publicaciones (specs/008, historia 2; research R5 y R8): qué se puede leer y
 * de dónde sale.
 *
 * <ul>
 *   <li><b>Los permisos primero</b>: si a la clave le faltan permisos de Facebook ({@link PermisosFacebook},
 *       con el estado de la clave que ya guarda la caché), la lista sale vacía, con {@code faltanFacebook}, y
 *       a Meta no se le pregunta por las páginas. Es una respuesta 200, no un error: Instagram no se entera
 *       (FR-020, SC-005). Si el estado no se pudo leer (Meta caída), no se sabe y se intenta leer: la copia
 *       cubre si Meta sigue sin responder.</li>
 *   <li>Las páginas van por {@link CacheRedes} con la clave {@code paginas}, y las publicaciones de cada una
 *       con {@code publicaciones:fb:<paginaId>}: 10 minutos en memoria, «actualizar» pregunta de nuevo y, si
 *       Meta falla, la última copia buena de {@code redes_copia_detalle} (research R8).</li>
 *   <li>El id de la página se valida antes de preguntar a nadie (400) y la página tiene que estar entre las
 *       que lee la clave (404), mirándolo en la lista de la caché, sin otra llamada a Meta.</li>
 *   <li>Sin la tarea ANALYZE no se piden las estadísticas de sus publicaciones: salen sin ellas.</li>
 * </ul>
 */
@Service
public class PaginasDeFacebook {

    /** Las claves de la caché y de la copia (data-model, {@code redes_copia_detalle}). */
    static final String PAGINAS = "paginas";
    static final String PUBLICACIONES = "publicaciones:fb:";
    private static final Pattern ID_PAGINA = Pattern.compile("\\d+");

    /**
     * {@code Paginas} del contrato.
     *
     * @param faltanFacebook los permisos de Facebook que le faltan a la clave, por su nombre; vacía si no
     *                       falta ninguno
     */
    public record Paginas(List<PaginaFacebook> paginas, List<String> faltanFacebook, Instant generadoEn,
                          boolean copia, String copiaMotivo) {

        public Paginas {
            paginas = paginas == null ? List.of() : List.copyOf(paginas);
            faltanFacebook = faltanFacebook == null ? List.of() : List.copyOf(faltanFacebook);
        }

        Paginas comoCopia(String motivo) {
            return new Paginas(paginas, faltanFacebook, generadoEn, true, motivo);
        }
    }

    /** {@code PublicacionesPagina} del contrato: las 25 últimas, sin ordenar (la consola las ordena). */
    public record PublicacionesPagina(String paginaId, List<PublicacionFacebook> publicaciones, Instant generadoEn,
                                      boolean copia, String copiaMotivo) {

        public PublicacionesPagina {
            publicaciones = publicaciones == null ? List.of() : List.copyOf(publicaciones);
        }

        PublicacionesPagina comoCopia(String motivo) {
            return new PublicacionesPagina(paginaId, publicaciones, generadoEn, true, motivo);
        }
    }

    private final LectorFacebook lector;
    private final CacheRedes cache;
    private final Clock reloj;

    public PaginasDeFacebook(LectorFacebook lector, CacheRedes cache, Clock reloj) {
        this.lector = lector;
        this.cache = cache;
        this.reloj = reloj;
    }

    /**
     * Las páginas que lee la clave, o ninguna con los permisos que faltan.
     *
     * @throws FalloMeta si Meta falla y no hay copia (502 o 503)
     */
    public Paginas paginas(boolean actualizar) {
        List<String> faltan = faltanFacebook(actualizar);
        if (!faltan.isEmpty()) {
            // Sin preguntar a Meta, y sin copia: una lista vieja haría creer que los permisos siguen.
            return new Paginas(List.of(), faltan, reloj.instant(), false, null);
        }
        return cache.obtener(PAGINAS, actualizar, Paginas.class, Paginas::comoCopia,
                () -> new Paginas(lector.paginas(), List.of(), reloj.instant(), false, null));
    }

    /**
     * Las últimas 25 publicaciones de una página, con sus cifras si la página tiene ANALYZE (o si Meta no dijo
     * sus tareas: entonces se intenta).
     *
     * @throws IllegalArgumentException     si el id no son dígitos (400)
     * @throws RecursoNoEncontradoException si la clave no lee esa página (404)
     * @throws FalloMeta                    si Meta falla y no hay copia (502 o 503)
     */
    public PublicacionesPagina publicaciones(String paginaId, boolean actualizar) {
        PaginaFacebook pagina = pagina(paginaId);
        boolean conEstadisticas = !Boolean.FALSE.equals(pagina.puedeVerEstadisticas());
        return cache.obtener(PUBLICACIONES + paginaId, actualizar, PublicacionesPagina.class,
                PublicacionesPagina::comoCopia,
                () -> new PublicacionesPagina(paginaId, lector.publicaciones(paginaId, conEstadisticas),
                        reloj.instant(), false, null));
    }

    /**
     * Una página de las que lee la clave. Lo usarán también la ficha (historia 3) y el resumen (historia 4).
     *
     * @throws IllegalArgumentException     si el id no son dígitos (400)
     * @throws RecursoNoEncontradoException si la clave no lee esa página, o le faltan permisos de Facebook (404)
     */
    public PaginaFacebook pagina(String paginaId) {
        validar(paginaId);
        return paginas(false).paginas().stream().filter(p -> paginaId.equals(p.paginaId())).findFirst()
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "Esa página de Facebook no está entre las que puede leer la clave."));
    }

    /** @throws IllegalArgumentException si el id de la página no son dígitos (400) */
    public static void validar(String paginaId) {
        if (paginaId == null || !ID_PAGINA.matcher(paginaId).matches()) {
            throw new IllegalArgumentException("El paginaId de la página tiene que ser solo dígitos.");
        }
    }

    /**
     * Los permisos de Facebook que faltan, del estado de la clave (en memoria 10 minutos; con «actualizar»,
     * se vuelve a preguntar, por si el dueño acaba de añadirlos). Si el estado no se pudo leer, ninguno.
     */
    private List<String> faltanFacebook(boolean actualizar) {
        try {
            return PermisosFacebook.faltan(cache.estado(actualizar).permisos());
        } catch (FalloMeta e) {
            return List.of();
        }
    }
}
