package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.util.Optional;
import java.util.function.Predicate;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot.Captura;

/**
 * La orden de pago de una captura (spec 042, R22): la pendiente de esa persona y campaña; si no, la ya pagada o la que anuló esta misma captura (un reintento
 * no reserva el cupo otra vez; una anulada por otra captura, más antigua, no cuenta); y solo si no hay ninguna, una nueva al precio de la campaña. Se lee con la fila bloqueada (primero la campaña y
 * después la orden, el orden de siempre) para decidir sobre lo que hay de verdad y no sobre lo que había hace un instante.
 */
@Service
public class OrdenDeCaptura {

    private final OrdenesPago ordenes;
    private final SolicitarCobro solicitar;
    private final Cupos cupos;
    private final AuditoriaService auditoria;

    public OrdenDeCaptura(OrdenesPago ordenes, SolicitarCobro solicitar, Cupos cupos, AuditoriaService auditoria) {
        this.ordenes = ordenes;
        this.solicitar = solicitar;
        this.cupos = cupos;
        this.auditoria = auditoria;
    }

    /** Debe llamarse dentro de una transacción. */
    public OrdenPago de(Captura captura) {
        if (captura.campanaId() == null) {
            throw sinOrden();
        }
        Optional<OrdenPago> existente = ordenes.pendienteDe(captura.asistenteId(), captura.campanaId())
                .or(() -> reciente(captura, EstadoOrden.PAGADA, o -> true)).or(() -> reciente(captura, EstadoOrden.ANULADA, o -> anuladaPor(o, captura)));
        if (existente.isPresent()) {
            cupos.bloquear(captura.campanaId());
            return ordenes.paraActualizar(existente.get().id()).orElse(existente.get());
        }
        OrdenPago nueva = solicitar.para(captura.asistenteId(), captura.campanaId(), null).orden();
        if (nueva == null) {
            throw sinOrden();
        }
        return nueva;
    }

    private Optional<OrdenPago> reciente(Captura captura, EstadoOrden estado, Predicate<OrdenPago> ademas) {
        return ordenes.deAsistente(captura.asistenteId()).stream()
                .filter(o -> o.campanaId().equals(captura.campanaId()) && o.estado() == estado).filter(ademas).findFirst();
    }

    /** La anulación quedó auditada con el id de la captura como motivo ({@link AnulacionDeOrdenDeCaptura}). */
    private boolean anuladaPor(OrdenPago orden, Captura captura) {
        return auditoria.existe(Acciones.PAGO_NO_CONFIRMADO, "ORDEN_PAGO", orden.id(), captura.id().toString());
    }

    private static RechazoConCodigoException sinOrden() {
        return new RechazoConCodigoException(409, "sin_orden",
                "Esta persona no tiene una orden de pago para validar: revisa que su campaña cobre con el CRM y tenga cupo.");
    }
}
