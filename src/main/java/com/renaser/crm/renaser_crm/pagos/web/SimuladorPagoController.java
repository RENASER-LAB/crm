package com.renaser.crm.renaser_crm.pagos.web;

import java.time.Clock;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.pagos.aplicacion.CuentasCobro;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.RecibirAvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.proveedores.SimuladorPago;

/**
 * Lo que haría la persona en la pasarela simulada: pagar una orden por su código (o reembolsarla). Solo para ensayos:
 * sin el simulador encendido responde {@code 404}, como si no existiera.
 *
 * <p>El aviso firmado pasa por el mismo {@link RecibirAvisoPago} que un webhook de verdad (firma, repetidos, importe).
 * Con {@code conAviso=false} el pago queda solo en la pasarela simulada, para probar la reconciliación.
 */
@RestController
@RequestMapping("/api/admin/simulador-pagos")
public class SimuladorPagoController {

    private final ObjectProvider<SimuladorPago> simulador;
    private final OrdenesPago ordenes;
    private final CuentasCobro cuentas;
    private final RecibirAvisoPago recibir;
    private final Clock reloj;

    public SimuladorPagoController(ObjectProvider<SimuladorPago> simulador, OrdenesPago ordenes, CuentasCobro cuentas,
                                   RecibirAvisoPago recibir, Clock reloj) {
        this.simulador = simulador;
        this.ordenes = ordenes;
        this.cuentas = cuentas;
        this.recibir = recibir;
        this.reloj = reloj;
    }

    /**
     * @param monto         si viene, se paga ese importe (para probar un pago con monto distinto)
     * @param desfaseReloj  segundos que el reloj de la pasarela va atrasado respecto al del CRM: con un desfase, la
     *                      pasarela todavía acepta un pago que el CRM ya considera vencido (specs/023, red de seguridad)
     */
    public record Pago(String monto, String medio, Boolean conAviso, Integer desfaseReloj) {
    }

    @PostMapping("/{codigo}/pagar")
    public ResponseEntity<String> pagar(@PathVariable String codigo, @RequestBody(required = false) Pago pago) {
        SimuladorPago sim = simulador.getIfAvailable();
        OrdenPago orden = sim == null ? null : ordenes.porCodigo(codigo).orElse(null);
        if (orden == null || orden.referenciaProveedor() == null) {
            return ResponseEntity.notFound().build();
        }
        CuentaCobro cuenta = cuentas.porId(orden.cuentaCobroId()).orElseThrow();
        Pago p = pago == null ? new Pago(null, null, null, null) : pago;
        Dinero importe = p.monto() == null ? orden.importe()
                : Dinero.de(p.monto(), orden.importe().moneda().getCurrencyCode());
        ProveedorPago.AvisoCrudo aviso;
        try {
            aviso = sim.simularPago(orden.referenciaProveedor(), codigo, importe, p.medio() == null ? "YAPE" : p.medio(),
                    cuenta, reloj.instant().minusSeconds(p.desfaseReloj() == null ? 0 : p.desfaseReloj()));
        } catch (SimuladorPago.EnlaceVencido vencido) {
            // La pasarela no cobró nada: no hay aviso que procesar.
            return ResponseEntity.status(409).body("RECHAZADO_VENCIDO");
        }
        if (Boolean.FALSE.equals(p.conAviso())) {
            return ResponseEntity.ok("COBRADO_SIN_AVISO");
        }
        return ResponseEntity.ok(recibir.recibir(SimuladorPago.CODIGO, cuenta.id(), aviso).name());
    }

    @PostMapping("/{codigo}/reembolsar")
    public ResponseEntity<String> reembolsar(@PathVariable String codigo) {
        SimuladorPago sim = simulador.getIfAvailable();
        OrdenPago orden = sim == null ? null : ordenes.porCodigo(codigo).orElse(null);
        if (orden == null || orden.referenciaProveedor() == null) {
            return ResponseEntity.notFound().build();
        }
        CuentaCobro cuenta = cuentas.porId(orden.cuentaCobroId()).orElseThrow();
        return ResponseEntity.ok(recibir.recibir(SimuladorPago.CODIGO, cuenta.id(),
                sim.simularReembolso(orden.referenciaProveedor(), cuenta, reloj.instant())).name());
    }
}
