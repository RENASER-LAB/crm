package com.renaser.crm.renaser_crm.pagos.web;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CuentasCobro;
import com.renaser.crm.renaser_crm.pagos.aplicacion.RegistroProveedores;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/**
 * Ajustes → Cobros: la cuenta de cobro activa, su historial y el cambio de cuenta. Nunca muestra secretos: solo el
 * nombre del secreto y la URL que hay que configurar en la pasarela.
 */
@RestController
@RequestMapping("/api/admin/cobros")
public class CobrosAdminController {

    private final CuentasCobro cuentas;
    private final CambiarCuentaActiva cambiar;
    private final RegistroProveedores proveedores;

    public CobrosAdminController(CuentasCobro cuentas, CambiarCuentaActiva cambiar, RegistroProveedores proveedores) {
        this.cuentas = cuentas;
        this.cambiar = cambiar;
        this.proveedores = proveedores;
    }

    @GetMapping
    public Cobros listar() {
        return new Cobros(proveedores.disponibles(), cuentas.historial().stream().map(CobrosAdminController::vista).toList());
    }

    @PostMapping("/cuentas")
    @ResponseStatus(HttpStatus.CREATED)
    public Cuenta activar(@Valid @RequestBody NuevaCuenta n) {
        return vista(cambiar.activar(n.proveedor(), n.alias(), n.referenciaCredenciales(), n.datosAbono(), "consola"));
    }

    private static Cuenta vista(CuentaCobro c) {
        return new Cuenta(c.id(), c.proveedor(), c.alias(), c.referenciaCredenciales(), c.datosAbono(), c.activa(),
                c.vigenteDesde(), c.vigenteHasta(), "/webhooks/pagos/" + c.proveedor().toLowerCase() + "/" + c.id());
    }

    public record NuevaCuenta(@NotBlank String proveedor, @NotBlank String alias, @NotBlank String referenciaCredenciales,
                              String datosAbono) {
    }

    /** @param urlAviso la ruta que hay que poner como webhook en la pasarela (se antepone el dominio del CRM) */
    public record Cuenta(UUID id, String proveedor, String alias, String referenciaCredenciales, String datosAbono,
                         boolean activa, Instant vigenteDesde, Instant vigenteHasta, String urlAviso) {
    }

    public record Cobros(Set<String> proveedoresDisponibles, List<Cuenta> cuentas) {
    }
}
