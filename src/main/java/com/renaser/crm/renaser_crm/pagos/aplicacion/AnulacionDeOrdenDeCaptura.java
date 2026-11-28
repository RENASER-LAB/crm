package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Clock;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.dominio.ResultadoAviso;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ValidarCapturaDePago.Resultado;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ValidarCapturaDePago.Validacion;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot.Captura;

/**
 * Anula la orden de una captura que la pasarela no confirmó (spec 042, A-07) con lo que ya existe: un aviso {@code ANULADO} por
 * {@link RecibirAvisoPago#aplicar} suelta el cupo. Si la orden ya estaba pagada (ganó el webhook), no se anula: se devuelve {@code VALIDADA}.
 */
@Service
public class AnulacionDeOrdenDeCaptura {

    private final RecibirAvisoPago recibir;
    private final OrdenesPago ordenes;
    private final Cupos cupos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AnulacionDeOrdenDeCaptura(RecibirAvisoPago recibir, OrdenesPago ordenes, Cupos cupos, AuditoriaService auditoria, Clock reloj) {
        this.recibir = recibir;
        this.ordenes = ordenes;
        this.cupos = cupos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    public Validacion anular(OrdenPago orden, Captura captura, String operador) {
        AvisoPago anulado = new AvisoPago("anulada:" + captura.id(), null, orden.codigo().valor(), AvisoPago.Tipo.ANULADO, null, null,
                null, reloj.instant());
        Optional<ResultadoAviso> resultado = recibir.aplicar(orden.proveedor(), anulado);
        if (resultado.isPresent() && resultado.get() == ResultadoAviso.ANULADA) {
            auditoria.registrar(operador, Acciones.PAGO_NO_CONFIRMADO, "ORDEN_PAGO", orden.id(), captura.id().toString(),
                    "{\"captura\":\"" + captura.id() + "\",\"orden\":\"" + orden.codigo() + "\"}");
            return new Validacion(Resultado.ORDEN_ANULADA, orden.codigo().valor());
        }
        // No se pudo anular: se relee la orden. Pagada = ganó el webhook; anulada = ya estaba; otra cosa se revisa en Cobros.
        EstadoOrden actual = ordenes.porCodigo(orden.codigo().valor()).map(OrdenPago::estado).orElse(orden.estado());
        return switch (actual) {
            case PAGADA -> new Validacion(Resultado.VALIDADA, orden.codigo().valor());
            case ANULADA -> new Validacion(Resultado.ORDEN_ANULADA, orden.codigo().valor());
            default -> throw new RechazoConCodigoException(409, "pago_no_aplicado",
                    "La orden " + orden.codigo() + " no se pudo anular (" + actual + "). Revísala en Cobros.");
        };
    }
}
