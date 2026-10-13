package com.renaser.crm.renaser_crm.redes.web;

import java.time.Instant;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.redes.RedesProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedes;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichasDePublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Clave;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.CuentaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.EstadoClave;
import com.renaser.crm.renaser_crm.redes.aplicacion.PaginasDeFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.PaginasDeFacebook.Paginas;
import com.renaser.crm.renaser_crm.redes.aplicacion.PaginasDeFacebook.PublicacionesPagina;
import com.renaser.crm.renaser_crm.redes.aplicacion.PermisosFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenCuenta;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenPagina;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenesDePagina;

/**
 * {@code /api/admin/redes}: la sección Redes sociales de la consola (specs/006,
 * contracts/redes-api.yaml). Detrás del {@code basic_auth} de Caddy, que protege toda {@code /api/admin*},
 * y con el mismo interruptor que la gestión de eventos (FR-003).
 *
 * <p>Ninguna respuesta lleva la clave de Meta (FR-005). Los fallos de Meta los traduce
 * {@link ManejadorRedes}: 503 si falta la clave o no vale, 502 si Meta no respondió, siempre que no haya
 * copia guardada.
 *
 * <p>Desde la 008 (specs/008, contracts/redes-fichas-api.yaml), la ficha de cada publicación de Instagram.
 * Una publicación que ya no existe es 404 con {@code codigo: PUBLICACION_NO_EXISTE}. Y las páginas de
 * Facebook con sus publicaciones (historia 2): si a la clave le faltan permisos de Facebook, {@code /paginas}
 * responde 200 con la lista vacía y {@code faltanFacebook}, y las rutas de Instagram siguen igual (FR-020).
 * Y la ficha de cada publicación de una página (historia 3), y el Resumen de una página (historia 4). Ninguna
 * respuesta lleva la clave de una página (FR-025).
 */
@RestController
@RequestMapping("/api/admin/redes")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class RedesAdminController {

    /**
     * {@code EstadoRedes} del contrato. Desde la 008 (research R5), los permisos de la clave (nulos si no se
     * saben) y los de Facebook que faltan, por su nombre (FR-020); vacía si no falta ninguno o no se saben.
     */
    public record EstadoRedes(String modo, Clave clave, Instant venceEn, List<String> permisos,
                              List<String> faltanFacebook) {
    }

    /** La respuesta de {@code GET /cuentas}. */
    public record Cuentas(List<CuentaInstagram> cuentas, String porDefecto, Instant generadoEn, boolean copia,
                          String copiaMotivo) {
    }

    /** La cuenta que se abre la primera vez si no se configuró otra (spec, historia 1). */
    static final String USUARIO_POR_DEFECTO = "renaser.consulting";

    private final CacheRedes cache;
    private final FichasDePublicacion fichas;
    private final PaginasDeFacebook paginas;
    private final ResumenesDePagina resumenesDePagina;
    private final RedesProperties propiedades;

    public RedesAdminController(CacheRedes cache, FichasDePublicacion fichas, PaginasDeFacebook paginas,
                                ResumenesDePagina resumenesDePagina, RedesProperties propiedades) {
        this.cache = cache;
        this.fichas = fichas;
        this.paginas = paginas;
        this.resumenesDePagina = resumenesDePagina;
        this.propiedades = propiedades;
    }

    @GetMapping("/estado")
    public EstadoRedes estado(@RequestParam(defaultValue = "false") boolean actualizar) {
        EstadoClave estado = cache.estado(actualizar);
        return new EstadoRedes(propiedades.modo(), estado.clave(), estado.venceEn(), estado.permisos(),
                PermisosFacebook.faltan(estado.permisos()));
    }

    @GetMapping("/cuentas")
    public Cuentas cuentas(@RequestParam(defaultValue = "false") boolean actualizar) {
        CacheRedes.CuentasLeidas leidas = cache.cuentas(actualizar);
        return new Cuentas(leidas.cuentas(), porDefecto(leidas.cuentas()), leidas.generadoEn(), leidas.copia(),
                leidas.copiaMotivo());
    }

    @GetMapping("/cuentas/{igId}/resumen")
    public ResumenCuenta resumen(@PathVariable String igId, @RequestParam(defaultValue = "30") int dias,
                                 @RequestParam(defaultValue = "false") boolean actualizar) {
        return cache.resumen(igId, dias, actualizar);
    }

    /** La ficha de una publicación de Instagram (historia 1; FR-011 a FR-016), 10 minutos en caché. */
    @GetMapping("/cuentas/{igId}/publicaciones/{mediaId}")
    public FichaInstagram fichaInstagram(@PathVariable String igId, @PathVariable String mediaId,
                                         @RequestParam(defaultValue = "false") boolean actualizar) {
        return fichas.fichaInstagram(igId, mediaId, actualizar);
    }

    /**
     * Las páginas de Facebook que lee la clave (historia 2; FR-017, FR-020), 10 minutos en caché y con copia. Con
     * permisos de Facebook que faltan, la lista vacía y {@code faltanFacebook}: 200, no un error.
     */
    @GetMapping("/paginas")
    public Paginas paginas(@RequestParam(defaultValue = "false") boolean actualizar) {
        return paginas.paginas(actualizar);
    }

    /** Las últimas 25 publicaciones de una página (historia 2; FR-018), sin ordenar; 10 minutos en caché. */
    @GetMapping("/paginas/{paginaId}/publicaciones")
    public PublicacionesPagina publicacionesPagina(@PathVariable String paginaId,
                                                  @RequestParam(defaultValue = "false") boolean actualizar) {
        return paginas.publicaciones(paginaId, actualizar);
    }

    /**
     * La ficha de una publicación de una página (historia 3; FR-021 a FR-023), 10 minutos en caché y con copia.
     * El {@code postId} empieza por {@code {paginaId}_}; si no, 404.
     */
    @GetMapping("/paginas/{paginaId}/publicaciones/{postId}")
    public FichaFacebook fichaFacebook(@PathVariable String paginaId, @PathVariable String postId,
                                       @RequestParam(defaultValue = "false") boolean actualizar) {
        return fichas.fichaFacebook(paginaId, postId, actualizar);
    }

    /**
     * El Resumen de una página en un periodo (historia 4; FR-027 a FR-034), 10 minutos en caché y con copia por
     * página y periodo. Sin la tarea ANALYZE, 200 con el aviso {@code SIN_PERMISO_ESTADISTICAS} y sin cifras.
     */
    @GetMapping("/paginas/{paginaId}/resumen")
    public ResumenPagina resumenPagina(@PathVariable String paginaId, @RequestParam(defaultValue = "30") int dias,
                                       @RequestParam(defaultValue = "false") boolean actualizar) {
        return resumenesDePagina.resumen(paginaId, dias, actualizar);
    }

    /** La configurada si la clave la lee; si no, renaser.consulting; si no, la primera. */
    private String porDefecto(List<CuentaInstagram> cuentas) {
        String configurada = propiedades.meta().cuentaPorDefecto();
        return cuentas.stream().filter(c -> c.igId().equals(configurada)).findFirst()
                .or(() -> cuentas.stream().filter(c -> USUARIO_POR_DEFECTO.equals(c.usuario())).findFirst())
                .or(() -> cuentas.stream().findFirst())
                .map(CuentaInstagram::igId).orElse(null);
    }
}
