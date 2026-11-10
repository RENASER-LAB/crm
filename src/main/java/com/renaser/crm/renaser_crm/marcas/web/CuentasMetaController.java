package com.renaser.crm.renaser_crm.marcas.web;

import com.renaser.crm.renaser_crm.marcas.aplicacion.CuentasDeMeta;
import com.renaser.crm.renaser_crm.marcas.aplicacion.MarcasProperties;
import com.renaser.crm.renaser_crm.marcas.aplicacion.RepositorioDeMarcas.Cuenta;
import com.renaser.crm.renaser_crm.marcas.aplicacion.RepositorioDeMarcas.TipoDeCuenta;
import com.renaser.crm.renaser_crm.marcas.aplicacion.SincronizarCuentasMeta;
import com.renaser.crm.renaser_crm.marcas.aplicacion.SincronizarCuentasMeta.Resultado;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * «Cuentas de Meta» para la consola (spec 029): la vista única de páginas, Instagram, números de WhatsApp y cuentas de
 * anuncios, la asignación a una marca y «Sincronizar ahora». Ninguna respuesta lleva el token del portafolio: la API
 * solo dice si la carga está encendida y qué permisos faltan.
 */
@RestController
@RequestMapping("/api/admin/cuentas-meta")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class CuentasMetaController {

    private static final String ACTOR = "CONSOLA";

    private final CuentasDeMeta cuentas;
    private final SincronizarCuentasMeta sincronizar;
    private final MarcasProperties propiedades;

    public CuentasMetaController(CuentasDeMeta cuentas, SincronizarCuentasMeta sincronizar, MarcasProperties propiedades) {
        this.cuentas = cuentas;
        this.sincronizar = sincronizar;
        this.propiedades = propiedades;
    }

    /** {@code marcaId} nulo deja la cuenta «Sin asignar». */
    public record AsignarRequest(UUID marcaId) {
    }

    public record CuentaResponse(String tipo, UUID id, String idExterno, String nombre, String usuario, UUID marcaId,
                                 String marcaNombre, boolean sinAsignar, String estado, boolean compartida, String dueno) {
    }

    public record CuentasResponse(boolean sincronizacionHabilitada, boolean whatsappDisponible, List<CuentaResponse> cuentas,
                                  Resultado ultimaSincronizacion, List<String> permisosFaltantes) {
    }

    @GetMapping
    public CuentasResponse listar() {
        CuentasDeMeta.Vista vista = cuentas.ver();
        List<CuentaResponse> filas = vista.filas().stream().map(f -> {
            Cuenta c = f.cuenta();
            return new CuentaResponse(c.tipo().ruta(), c.id(), c.idExterno(), c.nombre(), c.usuario(), c.marcaId(),
                    f.marcaNombre(), c.marcaId() == null, c.estado(), c.compartida(), c.dueno());
        }).toList();
        Resultado ultima = sincronizar.ultima();
        return new CuentasResponse(propiedades.meta().habilitado(), vista.whatsappDisponible(), filas, ultima,
                ultima == null ? List.of() : ultima.permisosFaltantes());
    }

    /** Lee todo el portafolio ahora. 409 {@code meta_apagado} o {@code meta_sin_clave} si no se puede. */
    @PostMapping("/sincronizar")
    public Resultado sincronizar() {
        return sincronizar.sincronizar(ACTOR);
    }

    @PutMapping("/{tipo}/{id}/marca")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void asignar(@PathVariable String tipo, @PathVariable UUID id, @RequestBody AsignarRequest cuerpo) {
        TipoDeCuenta t = TipoDeCuenta.deRuta(tipo).orElseThrow(() -> new RecursoNoEncontradoException("No existe ese tipo de cuenta."));
        cuentas.asignar(t, id, cuerpo.marcaId(), ACTOR);
    }
}
