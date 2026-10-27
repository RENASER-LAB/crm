package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.DatosFiscales;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.ports.CondicionesDeCobro;

/**
 * La instrucción de pago de una persona para una campaña: reusa su orden pendiente si sigue en plazo y, si no, crea
 * una con la cuenta activa y el precio de la campaña y le pide el cobro a la pasarela.
 *
 * <p>Idempotente: pedirla dos veces devuelve la misma orden y la misma instrucción (la base no admite dos
 * pendientes de la misma persona para la misma campaña). Si la pasarela no responde, la orden queda pendiente sin
 * instrucción y el siguiente pedido lo reintenta: nunca se crea otra.
 */
@Service
public class SolicitarCobro {

    private static final Logger log = LoggerFactory.getLogger(SolicitarCobro.class);

    public enum Estado {
        /** Con instrucción para la persona. */
        LISTA,
        /** La campaña no cobra con el CRM (es gratuita o usa un enlace de afuera). */
        NO_COBRA_EL_CRM,
        /** No hay cuenta de cobro activa: el equipo tiene que configurar una. */
        SIN_CUENTA,
        /** La pasarela no respondió: la orden existe y se reintenta en el próximo pedido. */
        PROVEEDOR_NO_RESPONDE
    }

    public record Resultado(Estado estado, OrdenPago orden) {
        static Resultado sin(Estado estado) {
            return new Resultado(estado, null);
        }
    }

    private final OrdenesPago ordenes;
    private final CuentasCobro cuentas;
    private final RegistroProveedores proveedores;
    private final CondicionesDeCobro condiciones;
    private final PagosProperties propiedades;
    private final Clock reloj;

    public SolicitarCobro(OrdenesPago ordenes, CuentasCobro cuentas, RegistroProveedores proveedores,
                          CondicionesDeCobro condiciones, PagosProperties propiedades, Clock reloj) {
        this.ordenes = ordenes;
        this.cuentas = cuentas;
        this.proveedores = proveedores;
        this.condiciones = condiciones;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    @Transactional
    public Resultado para(UUID asistenteId, UUID campanaId, DatosFiscales datosFiscales) {
        Optional<CondicionesDeCobro.Cobro> cobro = condiciones.de(campanaId)
                .filter(c -> c.dePago() && c.cobraElCrm() && c.precio() != null);
        if (cobro.isEmpty()) {
            return Resultado.sin(Estado.NO_COBRA_EL_CRM);
        }
        Instant ahora = reloj.instant();
        Optional<OrdenPago> pendiente = ordenes.pendienteDe(asistenteId, campanaId);
        if (pendiente.isPresent() && pendiente.get().vigente(ahora)) {
            return conInstruccion(pendiente.get());
        }
        pendiente.filter(o -> o.vencer(ahora)).ifPresent(ordenes::actualizar);

        Optional<CuentaCobro> cuenta = cuentas.activa();
        if (cuenta.isEmpty()) {
            log.warn("pagos.sin_cuenta_activa campanaId={}", campanaId);
            return Resultado.sin(Estado.SIN_CUENTA);
        }
        OrdenPago nueva = OrdenPago.nueva(asistenteId, campanaId, cobro.get().eventoId(), cuenta.get(),
                importe(cobro.get()), asistenteId + ":" + campanaId, datosFiscales, ahora,
                propiedades.vigenciaOrden());
        ordenes.insertar(nueva);
        return conInstruccion(nueva);
    }

    private Resultado conInstruccion(OrdenPago orden) {
        if (orden.instruccion() != null) {
            return new Resultado(Estado.LISTA, orden);
        }
        CuentaCobro cuenta = cuentas.porId(orden.cuentaCobroId()).orElseThrow();
        ProveedorPago proveedor = proveedores.exigir(orden.proveedor());
        try {
            ProveedorPago.CobroCreado cobro = proveedor.crearCobro(
                    new ProveedorPago.SolicitudCobro(orden.codigo(), orden.importe(), orden.venceEn(), cuenta));
            orden.registrarCobro(cobro.referencia(), cobro.instruccion());
            ordenes.actualizar(orden);
            log.info("pagos.cobro_creado orden={} codigo={} proveedor={}", orden.id(), orden.codigo(), orden.proveedor());
            return new Resultado(Estado.LISTA, orden);
        } catch (RuntimeException pasarelaCaida) {
            log.warn("pagos.proveedor_no_responde orden={} proveedor={} causa={}", orden.id(), orden.proveedor(),
                    pasarelaCaida.toString());
            return new Resultado(Estado.PROVEEDOR_NO_RESPONDE, orden);
        }
    }

    private static Dinero importe(CondicionesDeCobro.Cobro cobro) {
        String moneda = cobro.moneda() == null ? "PEN" : cobro.moneda();
        BigDecimal precio = cobro.precio();
        return new Dinero(precio, Currency.getInstance(moneda));
    }
}
