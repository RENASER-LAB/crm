package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.pagos.PagoAnulado;
import com.renaser.crm.renaser_crm.pagos.PagoConfirmado;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;
import com.renaser.crm.renaser_crm.ticketing.TicketService;

/**
 * Lo que pasa cuando una orden del CRM se paga o se reembolsa; lo mismo que con Hotmart (specs/009 y 017):
 * pagar emite la entrada de cada día inscrito y confirma (así se programan los recordatorios); reembolsar cancela e
 * invalida las entradas, salvo que la persona tenga otro pago confirmado.
 *
 * <p>Corre en la transacción del aviso, después de guardar la orden: la política de entrada (R0) ya la ve pagada.
 */
@Service
public class EntregaDePago {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(EntregaDePago.class);
    static final String ACTOR = "PAGOS";

    private final AsistenteRepository asistentes;
    private final AsistenteService estados;
    private final DiaEventoRepository dias;
    private final TicketService entradas;
    private final PagosConfirmados pagos;
    private final ApplicationEventPublisher publicador;
    private final Clock reloj;
    private final com.renaser.crm.renaser_crm.shared.audit.AuditoriaService auditoria;

    public EntregaDePago(AsistenteRepository asistentes, AsistenteService estados, DiaEventoRepository dias,
                         TicketService entradas, PagosConfirmados pagos, ApplicationEventPublisher publicador,
                         Clock reloj, com.renaser.crm.renaser_crm.shared.audit.AuditoriaService auditoria) {
        this.auditoria = auditoria;
        this.asistentes = asistentes;
        this.estados = estados;
        this.dias = dias;
        this.entradas = entradas;
        this.pagos = pagos;
        this.publicador = publicador;
        this.reloj = reloj;
    }

    public void entregar(OrdenPago orden, boolean tarde) {
        UUID persona = orden.asistenteId();
        // Quien pagó por el CRM se inscribió en algo de pago: si después se reembolsa, la entrada vuelve a depender del pago.
        asistentes.findById(persona).ifPresent(a -> a.exigirPago(reloj.instant()));
        List<UUID> inscritos = estados.diasDe(persona);
        if (inscritos.isEmpty()) {
            inscritos = dias.findByEventoIdOrderByFechaAsc(orden.eventoId()).stream().map(DiaEvento::getId).toList();
            inscritos.forEach(dia -> estados.asegurarInscripcion(persona, dia));
        }
        inscritos.forEach(dia -> entradas.emitirSiFalta(persona, dia));
        var confirmacion = estados.confirmar(persona, null, ACTOR, "PAGO_APROBADO");
        if (!confirmacion.aplicada() && AsistenteService.PAGO_PENDIENTE.equals(confirmacion.rechazo())) {
            // Un pago ya aplicado y la confirmación rechazada por «pago pendiente»: nunca en silencio, alguien lo mira.
            log.error("pagos.entrega_rechazada orden={} persona={}", orden.id(), persona);
            auditoria.registrarSiempre(ACTOR, Acciones.ENTREGA_RECHAZADA, "ORDEN_PAGO", orden.id(),
                    "PAGO_APLICADO_SIN_ENTRADA", "persona=" + persona);
        }
        publicador.publishEvent(new PagoConfirmado(orden.id(), persona, orden.eventoId(), orden.campanaId(), tarde));
    }

    public void anular(OrdenPago orden) {
        UUID persona = orden.asistenteId();
        if (!pagos.tienePagoConfirmado(persona)) {
            estados.cancelar(persona, ACTOR, "REEMBOLSO");
            estados.diasDe(persona).forEach(dia -> entradas.invalidarVigentes(persona, dia));
        }
        publicador.publishEvent(new PagoAnulado(orden.id(), persona, orden.eventoId()));
    }
}
