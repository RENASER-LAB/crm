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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.pagos.Cobros;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CuentasCobro;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.RegistroProveedores;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;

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
    private final OrdenesPago ordenes;
    private final Cobros cobros;

    public CobrosAdminController(CuentasCobro cuentas, CambiarCuentaActiva cambiar, RegistroProveedores proveedores,
                                 OrdenesPago ordenes, Cobros cobros) {
        this.cuentas = cuentas;
        this.cambiar = cambiar;
        this.proveedores = proveedores;
        this.ordenes = ordenes;
        this.cobros = cobros;
    }

    /** El historial de pagos de una persona, para su ficha. */
    @GetMapping("/ordenes")
    public List<Orden> ordenes(@RequestParam UUID asistenteId) {
        return ordenes.deAsistente(asistenteId).stream().map(CobrosAdminController::vista).toList();
    }

    /**
     * El equipo genera (o vuelve a ver) el código de pago de una persona, por ejemplo para mandárselo a quien se
     * inscribió por la landing. Mismo resultado que el botón de pago del bot: no crea una segunda orden.
     */
    @PostMapping("/ordenes")
    public Cobros.InstruccionDePago instruccion(@RequestBody PedidoOrden pedido) {
        return cobros.instruccionPara(pedido.asistenteId());
    }

    @GetMapping
    public ResumenCobros listar() {
        return new ResumenCobros(proveedores.disponibles(), cuentas.historial().stream().map(CobrosAdminController::vista).toList());
    }

    @PostMapping("/cuentas")
    @ResponseStatus(HttpStatus.CREATED)
    public Cuenta activar(@Valid @RequestBody NuevaCuenta n) {
        return vista(cambiar.activar(n.proveedor(), n.alias(), n.referenciaCredenciales(), n.datosAbono(), "consola",
                n.metodos() == null ? null : MetodoPago.leer(String.join(",", n.metodos()))));
    }

    private static Cuenta vista(CuentaCobro c) {
        return new Cuenta(c.id(), c.proveedor(), c.alias(), c.referenciaCredenciales(), c.datosAbono(), c.activa(),
                c.vigenteDesde(), c.vigenteHasta(), "/webhooks/pagos/" + c.proveedor().toLowerCase() + "/" + c.id(),
                c.metodos().stream().sorted().map(Enum::name).toList(),
                c.metodos().contains(MetodoPago.CIP)
                        ? "/webhooks/pagos/" + c.proveedor().toLowerCase() + "/" + c.id() + "/<TOKEN_AVISO_CIP>" : null);
    }

    private static Orden vista(OrdenPago o) {
        return new Orden(o.id(), o.codigo().valor(), o.estado().name(), o.importe().monto().toPlainString(),
                o.importe().moneda().getCurrencyCode(), o.proveedor(), o.creadaEn(), o.venceEn(), o.pagadaEn(), o.medio(),
                o.numeroOperacion());
    }

    public record PedidoOrden(UUID asistenteId) {
    }

    public record Orden(UUID id, String codigo, String estado, String monto, String moneda, String proveedor,
                        Instant creadaEn, Instant venceEn, Instant pagadaEn, String medio, String numeroOperacion) {
    }

    /** @param metodos TARJETA, YAPE y/o CIP: los que la pasarela tiene activados para este comercio (por defecto, TARJETA) */
    public record NuevaCuenta(@NotBlank String proveedor, @NotBlank String alias, @NotBlank String referenciaCredenciales,
                              String datosAbono, List<String> metodos) {
    }

    /** @param urlAviso la ruta que hay que poner como webhook en la pasarela (se antepone el dominio del CRM) */
    public record Cuenta(UUID id, String proveedor, String alias, String referenciaCredenciales, String datosAbono,
                         boolean activa, Instant vigenteDesde, Instant vigenteHasta, String urlAviso,
                         List<String> metodos, String urlAvisoCip) {
    }

    public record ResumenCobros(Set<String> proveedoresDisponibles, List<Cuenta> cuentas) {
    }
}
