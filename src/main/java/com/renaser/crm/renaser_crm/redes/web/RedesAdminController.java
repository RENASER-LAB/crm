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
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichasDePublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Clave;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.CuentaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.EstadoClave;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenCuenta;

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
 * Una publicación que ya no existe es 404 con {@code codigo: PUBLICACION_NO_EXISTE}.
 */
@RestController
@RequestMapping("/api/admin/redes")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class RedesAdminController {

    /** {@code EstadoRedes} del contrato. */
    public record EstadoRedes(String modo, Clave clave, Instant venceEn) {
    }

    /** La respuesta de {@code GET /cuentas}. */
    public record Cuentas(List<CuentaInstagram> cuentas, String porDefecto, Instant generadoEn, boolean copia,
                          String copiaMotivo) {
    }

    /** La cuenta que se abre la primera vez si no se configuró otra (spec, historia 1). */
    static final String USUARIO_POR_DEFECTO = "renaser.consulting";

    private final CacheRedes cache;
    private final FichasDePublicacion fichas;
    private final RedesProperties propiedades;

    public RedesAdminController(CacheRedes cache, FichasDePublicacion fichas, RedesProperties propiedades) {
        this.cache = cache;
        this.fichas = fichas;
        this.propiedades = propiedades;
    }

    @GetMapping("/estado")
    public EstadoRedes estado(@RequestParam(defaultValue = "false") boolean actualizar) {
        EstadoClave estado = cache.estado(actualizar);
        return new EstadoRedes(propiedades.modo(), estado.clave(), estado.venceEn());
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

    /** La configurada si la clave la lee; si no, renaser.consulting; si no, la primera. */
    private String porDefecto(List<CuentaInstagram> cuentas) {
        String configurada = propiedades.meta().cuentaPorDefecto();
        return cuentas.stream().filter(c -> c.igId().equals(configurada)).findFirst()
                .or(() -> cuentas.stream().filter(c -> USUARIO_POR_DEFECTO.equals(c.usuario())).findFirst())
                .or(() -> cuentas.stream().findFirst())
                .map(CuentaInstagram::igId).orElse(null);
    }
}
