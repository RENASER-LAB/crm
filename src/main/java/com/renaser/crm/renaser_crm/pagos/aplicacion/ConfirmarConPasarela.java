package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.dominio.ResultadoAviso;

/**
 * Le pregunta a la pasarela por el cobro de una orden (con su referencia, que sale del código único de esa persona) y, si dice «pagado», lo
 * aplica igual que un webhook: si el aviso llega después, es un repetido. Lo usan la reconciliación de las órdenes sin aviso y la validación
 * de una captura (spec 042, A-07).
 */
@Service
public class ConfirmarConPasarela {

    private static final Logger log = LoggerFactory.getLogger(ConfirmarConPasarela.class);

    private final CuentasCobro cuentas;
    private final RegistroProveedores proveedores;
    private final AvisosPago avisos;
    private final RecibirAvisoPago recibir;
    private final Clock reloj;

    public ConfirmarConPasarela(CuentasCobro cuentas, RegistroProveedores proveedores, AvisosPago avisos, RecibirAvisoPago recibir,
                                Clock reloj) {
        this.cuentas = cuentas;
        this.proveedores = proveedores;
        this.avisos = avisos;
        this.recibir = recibir;
        this.reloj = reloj;
    }

    /** @return lo que pasó con la orden, o vacío si la pasarela no tiene ese pago (o ya se había aplicado antes) */
    @Transactional
    public Optional<ResultadoAviso> confirmar(OrdenPago orden) {
        if (orden.referenciaProveedor() == null) {
            return Optional.empty();
        }
        Optional<ProveedorPago> proveedor = proveedores.buscar(orden.proveedor());
        Optional<CuentaCobro> cuenta = cuentas.porId(orden.cuentaCobroId());
        if (proveedor.isEmpty() || cuenta.isEmpty()) {
            return Optional.empty();
        }
        Instant ahora = reloj.instant();
        Optional<AvisoPago> visto = proveedor.get().consultar(orden.referenciaProveedor(), cuenta.get());
        if (visto.isEmpty()
                || !avisos.registrar(orden.proveedor(), cuenta.get().id(), visto.get().idAviso(), "{\"origen\":\"consulta\"}", ahora)) {
            return Optional.empty();
        }
        log.info("pagos.reconciliado orden={} aviso={}", orden.id(), visto.get().idAviso());
        return recibir.aplicar(orden.proveedor(), visto.get());
    }
}
