package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;

/**
 * Lo que no puede depender de que llegue un webhook:
 *
 * <ul>
 *   <li><b>Reconciliar:</b> las órdenes pendientes sin aviso se le consultan a la pasarela; si dice «pagado», se aplica
 *       igual que un webhook (si el aviso llega después, es un repetido).</li>
 *   <li><b>Vencer:</b> lo que pasó su plazo de 24 h queda {@code VENCIDA}.</li>
 * </ul>
 *
 * <p>Seguras con varias instancias sin candado: cada orden se aplica con su fila bloqueada y una segunda pasada no
 * cambia nada (el aviso repetido se descarta, la orden ya vencida no se vuelve a vencer). Cada orden va en su propia
 * transacción: una que falle no frena las demás.
 */
@Component
public class TareasDePago {

    private static final Logger log = LoggerFactory.getLogger(TareasDePago.class);

    private final OrdenesPago ordenes;
    private final CuentasCobro cuentas;
    private final RegistroProveedores proveedores;
    private final AvisosPago avisos;
    private final RecibirAvisoPago recibir;
    private final PagosProperties propiedades;
    private final TransactionTemplate transaccion;
    private final Clock reloj;
    private final Cupos cupos;

    public TareasDePago(OrdenesPago ordenes, CuentasCobro cuentas, RegistroProveedores proveedores, AvisosPago avisos,
                        RecibirAvisoPago recibir, PagosProperties propiedades, PlatformTransactionManager transacciones,
                        Clock reloj, Cupos cupos) {
        this.cupos = cupos;
        this.ordenes = ordenes;
        this.cuentas = cuentas;
        this.proveedores = proveedores;
        this.avisos = avisos;
        this.recibir = recibir;
        this.propiedades = propiedades;
        // Cada orden en su propia transacción: una que falle no deshace las demás.
        this.transaccion = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${renaser.pagos.reconciliar-intervalo-ms:300000}",
               initialDelayString = "${renaser.pagos.reconciliar-intervalo-ms:300000}")
    public int reconciliar() {
        Instant ahora = reloj.instant();
        int aplicadas = 0;
        for (OrdenPago orden : ordenes.pendientesCreadasEntre(ahora.minus(propiedades.reconciliarHasta()),
                ahora.minus(propiedades.reconciliarTras()), propiedades.lote())) {
            try {
                if (Boolean.TRUE.equals(transaccion.execute(estado -> reconciliar(orden, ahora)))) {
                    aplicadas++;
                }
            } catch (RuntimeException e) {
                log.warn("pagos.reconciliar_fallo orden={} causa={}", orden.id(), e.toString());
            }
        }
        return aplicadas;
    }

    @Scheduled(fixedDelayString = "${renaser.pagos.vencer-intervalo-ms:600000}",
               initialDelayString = "${renaser.pagos.vencer-intervalo-ms:600000}")
    public int vencer() {
        Instant ahora = reloj.instant();
        int vencidas = 0;
        for (OrdenPago orden : ordenes.vencidasSinMarcar(ahora, propiedades.lote())) {
            Boolean cambio = transaccion.execute(estado -> {
                // Si la orden guardaba un cupo reservado, se suelta primero (campaña y luego orden, specs/023).
                cupos.liberarVencida(orden.campanaId(), orden.asistenteId(), ahora);
                return ordenes.paraActualizar(orden.id())
                        .filter(o -> o.vencer(ahora))
                        .map(o -> {
                            ordenes.actualizar(o);
                            return true;
                        }).orElse(false);
            });
            if (Boolean.TRUE.equals(cambio)) {
                vencidas++;
            }
        }
        return vencidas;
    }

    private boolean reconciliar(OrdenPago orden, Instant ahora) {
        if (orden.referenciaProveedor() == null) {
            return false;
        }
        Optional<ProveedorPago> proveedor = proveedores.buscar(orden.proveedor());
        Optional<CuentaCobro> cuenta = cuentas.porId(orden.cuentaCobroId());
        if (proveedor.isEmpty() || cuenta.isEmpty()) {
            return false;
        }
        Optional<AvisoPago> visto = proveedor.get().consultar(orden.referenciaProveedor(), cuenta.get());
        if (visto.isEmpty()
                || !avisos.registrar(orden.proveedor(), cuenta.get().id(), visto.get().idAviso(), "{\"origen\":\"consulta\"}", ahora)) {
            return false;
        }
        log.info("pagos.reconciliado orden={} aviso={}", orden.id(), visto.get().idAviso());
        return recibir.aplicar(orden.proveedor(), visto.get()).isPresent();
    }
}
