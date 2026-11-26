package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.dominio.ResultadoAviso;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot.Captura;

/**
 * El botón «Validar pago» de una captura (spec 042, R22, A-07 y A-08). No inventa un camino de cobro: todo pasa por lo que ya existe.
 *
 * <ol>
 *   <li>La orden es la pendiente de esa persona en esa campaña (o la que ya se pagó; o, si no tiene, la que pide {@link SolicitarCobro}).</li>
 *   <li><b>Con la pasarela activa</b> ({@code renaser.pagos.pasarela-confirma}): se confirma con ella por el código único de la orden
 *       ({@link ConfirmarConPasarela}). Si no lo confirma, la orden se anula y el cupo se libera ({@link RecibirAvisoPago#aplicar} con un aviso
 *       {@code ANULADO}).</li>
 *   <li><b>Sin pasarela</b>: cualquier usuario de la consola valida a mano. Es un aviso de pago de medio {@code MANUAL} por
 *       {@link RecibirAvisoPago#aplicar}: cupo, entrada, auditoría y devolución sin cupo son los de siempre.</li>
 * </ol>
 *
 * <p>Idempotente: una segunda validación (doble clic, otra persona, un reintento tras una caída del bot) no paga dos veces, porque la orden ya
 * pagada se reconoce y {@code aplicar} responde «ya estaba». La captura se cierra en el bot al final, fuera de la transacción.
 */
@Service
public class ValidarCapturaDePago {

    public enum Resultado { VALIDADA, RECHAZADA, ORDEN_ANULADA, DEVUELTA_SIN_CUPO, YA_RESUELTA }

    public record Validacion(Resultado resultado, String ordenCodigo) {
    }

    private final CapturasDelBot capturas;
    private final OrdenesPago ordenes;
    private final SolicitarCobro solicitar;
    private final RecibirAvisoPago recibir;
    private final ConfirmarConPasarela pasarela;
    private final PagosProperties propiedades;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public ValidarCapturaDePago(CapturasDelBot capturas, OrdenesPago ordenes, SolicitarCobro solicitar, RecibirAvisoPago recibir,
                                ConfirmarConPasarela pasarela, PagosProperties propiedades, AuditoriaService auditoria, Clock reloj,
                                PlatformTransactionManager transacciones) {
        this.capturas = capturas;
        this.ordenes = ordenes;
        this.solicitar = solicitar;
        this.recibir = recibir;
        this.pasarela = pasarela;
        this.propiedades = propiedades;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /** @param operador quién valida (nombre corto de la consola); @param clave la {@code Idempotency-Key} de la llamada */
    public Validacion validar(UUID capturaId, String operador, String clave) {
        Captura captura = capturas.obtener(capturaId)
                .orElseThrow(() -> new RechazoConCodigoException(404, "captura_no_existe", "Esa captura no existe."));
        if (captura.estado() != CapturasDelBot.Estado.PENDIENTE) {
            return new Validacion(Resultado.YA_RESUELTA, null);
        }
        Validacion hecho = transaccion.execute(estado -> aplicar(captura, operador));
        boolean pago = hecho.resultado() == Resultado.VALIDADA;
        capturas.resolver(capturaId, pago ? CapturasDelBot.Estado.VALIDADA : CapturasDelBot.Estado.RECHAZADA, operador,
                pago ? null : hecho.resultado().name().toLowerCase(), clave);
        return hecho;
    }

    private Validacion aplicar(Captura captura, String operador) {
        OrdenPago orden = ordenDe(captura);
        if (orden.estado() == EstadoOrden.PAGADA) {
            return new Validacion(Resultado.VALIDADA, orden.codigo().valor());
        }
        Optional<ResultadoAviso> resultado = propiedades.pasarelaConfirma()
                ? pasarela.confirmar(orden)
                : recibir.aplicar(orden.proveedor(), avisoManual(orden, captura));
        if (resultado.isEmpty()) {
            return anular(orden, captura, operador);
        }
        return switch (resultado.get()) {
            case PAGADA, PAGADA_TARDE, YA_ESTABA -> {
                if (!propiedades.pasarelaConfirma()) {
                    auditoria.registrar(operador, Acciones.PAGO_VALIDADO_MANUAL, "ORDEN_PAGO", orden.id(), captura.id().toString(),
                            "{\"captura\":\"" + captura.id() + "\",\"orden\":\"" + orden.codigo() + "\"}");
                }
                yield new Validacion(Resultado.VALIDADA, orden.codigo().valor());
            }
            case DEVUELTA_SIN_CUPO -> new Validacion(Resultado.DEVUELTA_SIN_CUPO, orden.codigo().valor());
            default -> throw new RechazoConCodigoException(409, "pago_no_aplicado",
                    "El pago no se pudo aplicar a la orden " + orden.codigo() + " (" + resultado.get() + "). Revísala en Cobros.");
        };
    }

    /** La orden de esa persona y campaña: la pendiente, la ya pagada, o una nueva al precio de la campaña. */
    private OrdenPago ordenDe(Captura captura) {
        if (captura.campanaId() == null) {
            throw sinOrden();
        }
        Optional<OrdenPago> pendiente = ordenes.pendienteDe(captura.asistenteId(), captura.campanaId());
        if (pendiente.isPresent()) {
            return pendiente.get();
        }
        Optional<OrdenPago> pagada = ordenes.deAsistente(captura.asistenteId()).stream()
                .filter(o -> o.campanaId().equals(captura.campanaId()) && o.estado() == EstadoOrden.PAGADA).findFirst();
        if (pagada.isPresent()) {
            return pagada.get();
        }
        OrdenPago nueva = solicitar.para(captura.asistenteId(), captura.campanaId(), null).orden();
        if (nueva == null) {
            throw sinOrden();
        }
        return nueva;
    }

    private Validacion anular(OrdenPago orden, Captura captura, String operador) {
        AvisoPago anulado = new AvisoPago("anulada:" + captura.id(), null, orden.codigo().valor(), AvisoPago.Tipo.ANULADO, null, null,
                null, reloj.instant());
        recibir.aplicar(orden.proveedor(), anulado);
        auditoria.registrar(operador, Acciones.PAGO_NO_CONFIRMADO, "ORDEN_PAGO", orden.id(), captura.id().toString(),
                "{\"captura\":\"" + captura.id() + "\",\"orden\":\"" + orden.codigo() + "\"}");
        return new Validacion(Resultado.ORDEN_ANULADA, orden.codigo().valor());
    }

    private AvisoPago avisoManual(OrdenPago orden, Captura captura) {
        return new AvisoPago("manual:" + captura.id(), null, orden.codigo().valor(), AvisoPago.Tipo.PAGADO, orden.importe(), "MANUAL",
                captura.id().toString(), reloj.instant());
    }

    private static RechazoConCodigoException sinOrden() {
        return new RechazoConCodigoException(409, "sin_orden",
                "Esta persona no tiene una orden de pago para validar: revisa que su campaña cobre con el CRM y tenga cupo.");
    }
}
