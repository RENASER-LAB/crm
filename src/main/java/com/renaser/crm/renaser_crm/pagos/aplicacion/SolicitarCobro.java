package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.cupos.Cupos;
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
        PROVEEDOR_NO_RESPONDE,
        /** La campaña tiene cupos y no queda ninguno libre (specs/023): no se crea la orden y la persona queda en espera. */
        SIN_CUPO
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
    private final Cupos cupos;
    private final Clock reloj;

    public SolicitarCobro(OrdenesPago ordenes, CuentasCobro cuentas, RegistroProveedores proveedores,
                          CondicionesDeCobro condiciones, PagosProperties propiedades, Cupos cupos, Clock reloj) {
        this.cupos = cupos;
        this.ordenes = ordenes;
        this.cuentas = cuentas;
        this.proveedores = proveedores;
        this.condiciones = condiciones;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    public Resultado para(UUID asistenteId, UUID campanaId, DatosFiscales datosFiscales) {
        return para(asistenteId, campanaId, datosFiscales, Cupos.Medio.LINK);
    }

    /**
     * @param medio cómo va a pagar: de eso depende cuánto dura su reserva (10 min con link, 60 con CIP). La orden vence
     *              exactamente cuando vence la reserva, y la pasarela recibe ese mismo vencimiento.
     */
    @Transactional
    public Resultado para(UUID asistenteId, UUID campanaId, DatosFiscales datosFiscales, Cupos.Medio medio) {
        Optional<CondicionesDeCobro.Cobro> cobro = condiciones.de(campanaId)
                .filter(c -> c.dePago() && c.cobraElCrm() && c.precio() != null);
        if (cobro.isEmpty()) {
            return Resultado.sin(Estado.NO_COBRA_EL_CRM);
        }
        Instant ahora = reloj.instant();
        // Primero la campaña y después la orden, como en todo el sistema (specs/023).
        cupos.bloquear(campanaId);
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
        // Primero el cupo: sin cupo libre no se crea la orden ni se le pide nada a la pasarela.
        Cupos.Resultado reserva = cupos.reservar(campanaId, asistenteId, medio, ahora);
        if (!reserva.hayCupo()) {
            cupos.esperar(campanaId, asistenteId, false, ahora);
            log.info("pagos.sin_cupo campanaId={} asistenteId={}", campanaId, asistenteId);
            return Resultado.sin(Estado.SIN_CUPO);
        }
        Duration vigencia = reserva.venceEn() == null ? propiedades.vigenciaOrden()
                : Duration.between(ahora, reserva.venceEn());
        OrdenPago nueva = OrdenPago.nueva(asistenteId, campanaId, cobro.get().eventoId(), cuenta.get(),
                importe(cobro.get()), asistenteId + ":" + campanaId, datosFiscales, ahora, vigencia);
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
