package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PaginaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.CuentaInstagram;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/**
 * La ficha de cada publicación (specs/008, historia 1; research R7 y R8): qué se puede abrir y de dónde
 * sale.
 *
 * <ul>
 *   <li>Los ids se validan antes de preguntar a nadie (400): el de la cuenta, solo dígitos; el de la
 *       publicación, {@code ^[A-Za-z0-9_-]{1,80}$}, para que también valgan los del falso ({@code uno-1}).</li>
 *   <li>La cuenta tiene que estar entre las que lee la clave (404), como en el resumen. Se mira en la lista
 *       de cuentas de la caché, así que no cuesta una llamada más a Meta.</li>
 *   <li>La ficha va por {@link CacheRedes} con la clave {@code ficha:ig:<mediaId>}: 10 minutos en memoria,
 *       «actualizar» la pide de nuevo y, si Meta falla, la última buena marcada como copia (FR-007).</li>
 *   <li>La clave de la caché no lleva la cuenta, así que la ficha que sale de ella se vuelve a comprobar: una
 *       publicación abierta desde una cuenta no se enseña pedida desde otra (404).</li>
 * </ul>
 *
 * <p>Desde la historia 3 (T037), lo mismo con Facebook ({@link #fichaFacebook}): la página tiene que estar entre
 * las que lee la clave ({@link PaginasDeFacebook#pagina}, de la caché), el {@code postId} tiene que empezar por
 * {@code {paginaId}_} (como escribe Meta los ids de las publicaciones de una página; si no, 404), y la ficha va
 * por la caché con la clave {@code ficha:fb:<postId>}. Como el {@code postId} lleva la página, la ficha guardada
 * no se puede pedir desde otra.
 */
@Service
public class FichasDePublicacion {

    /** Los ids de las publicaciones (data-model, «Validaciones de las rutas»). */
    static final Pattern ID_PUBLICACION = Pattern.compile("[A-Za-z0-9_-]{1,80}");
    private static final Pattern ID_CUENTA = Pattern.compile("\\d+");

    private final LectorInstagram lector;
    private final LectorFacebook facebook;
    private final CacheRedes cache;
    private final PaginasDeFacebook paginas;

    public FichasDePublicacion(LectorInstagram lector, LectorFacebook facebook, CacheRedes cache,
                               PaginasDeFacebook paginas) {
        this.lector = lector;
        this.facebook = facebook;
        this.cache = cache;
        this.paginas = paginas;
    }

    /**
     * @throws IllegalArgumentException     si el igId o el mediaId tienen un formato inválido (400)
     * @throws RecursoNoEncontradoException si la clave no lee esa cuenta, o la publicación es de otra (404)
     * @throws PublicacionNoExiste          si Meta dice que ya no existe o que la clave no puede leerla (404)
     * @throws FalloMeta                    si Meta falla y no hay copia (502 o 503)
     */
    public FichaInstagram fichaInstagram(String igId, String mediaId, boolean actualizar) {
        if (igId == null || !ID_CUENTA.matcher(igId).matches()) {
            throw new IllegalArgumentException("El igId de la cuenta tiene que ser solo dígitos.");
        }
        validarPublicacion(mediaId);
        CuentaInstagram cuenta = cache.cuentas(false).cuentas().stream().filter(c -> igId.equals(c.igId()))
                .findFirst().orElseThrow(() -> new RecursoNoEncontradoException(
                        "Esa cuenta de Instagram no está entre las que puede leer la clave."));

        FichaInstagram ficha = cache.ficha("ficha:ig:" + mediaId, actualizar, FichaInstagram.class,
                () -> conUsuario(lector.ficha(igId, mediaId), cuenta.usuario()));
        if (!igId.equals(ficha.igId())) {
            throw new RecursoNoEncontradoException("Esa publicación no es de esta cuenta de Instagram.");
        }
        return ficha;
    }

    /**
     * La ficha de una publicación de una página de Facebook (historia 3; FR-021 a FR-023), con sus cifras si la
     * página tiene ANALYZE (o si Meta no dijo sus tareas: entonces se intenta, como en la lista).
     *
     * @throws IllegalArgumentException     si el paginaId no son dígitos o el postId tiene un formato inválido (400)
     * @throws RecursoNoEncontradoException si el postId no es de esa página, o la clave no lee la página (404)
     * @throws PublicacionNoExiste          si Meta dice que ya no existe o que la clave no puede leerla (404)
     * @throws FalloMeta                    si Meta falla y no hay copia (502 o 503)
     */
    public FichaFacebook fichaFacebook(String paginaId, String postId, boolean actualizar) {
        PaginasDeFacebook.validar(paginaId);
        validarPublicacion(postId);
        if (!postId.startsWith(paginaId + "_")) {
            throw new RecursoNoEncontradoException("Esa publicación no es de esta página de Facebook.");
        }
        PaginaFacebook pagina = paginas.pagina(paginaId);
        boolean conEstadisticas = !Boolean.FALSE.equals(pagina.puedeVerEstadisticas());
        return cache.ficha("ficha:fb:" + postId, actualizar, FichaFacebook.class,
                () -> conNombre(facebook.ficha(paginaId, postId, conEstadisticas), pagina.nombre()));
    }

    /** @throws IllegalArgumentException si el id no es {@code ^[A-Za-z0-9_-]{1,80}$} (400) */
    private static void validarPublicacion(String id) {
        if (id == null || !ID_PUBLICACION.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "El id de la publicación solo lleva letras, dígitos, «_» y «-», hasta 80 caracteres.");
        }
    }

    /** El lector no sabe el nombre de la página: se lo pone la lista de páginas. */
    private static FichaFacebook conNombre(FichaFacebook f, String nombre) {
        if (f.paginaNombre() != null || nombre == null) return f;
        return new FichaFacebook(f.generadoEn(), f.copia(), f.copiaMotivo(), f.red(), f.id(), f.paginaId(), nombre,
                f.tipo(), f.publicadaEn(), f.enlace(), f.texto(), f.medios(), f.compartida(), f.resumen(), f.publico(),
                f.interacciones(), f.reproduccion(), f.avisos());
    }

    /** El lector no sabe el nombre de usuario de la cuenta: se lo pone la lista de cuentas. */
    private static FichaInstagram conUsuario(FichaInstagram f, String usuario) {
        if (f.usuario() != null || usuario == null) return f;
        return new FichaInstagram(f.generadoEn(), f.copia(), f.copiaMotivo(), f.red(), f.id(), f.igId(), usuario,
                f.tipo(), f.publicadaEn(), f.enlace(), f.texto(), f.medios(), f.resumen(), f.interacciones(),
                f.perfil(), f.reproduccion(), f.avisos());
    }
}
