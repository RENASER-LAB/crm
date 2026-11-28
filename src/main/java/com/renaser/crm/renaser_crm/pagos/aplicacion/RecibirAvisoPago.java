package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.PagoDuplicado;
import com.renaser.crm.renaser_crm.pagos.PagoSinCupo;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.dominio.ResultadoAviso;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

/**
 * Un aviso de una pasarela, de punta a punta: verificar la firma con el adaptador, guardar el aviso tal como llegó
 * (los repetidos se reconocen y no se procesan), aplicarlo a su orden con la fila bloqueada y entregar o anular.
 *
 * <p>La reconciliación usa el mismo {@link #aplicar}: un pago visto por consulta es igual que uno visto por webhook.
 */
@Service
public class RecibirAvisoPago {

    /** El medio de un pago confirmado por una persona del equipo al validar una captura (spec 042, A-08). */
    static final String MANUAL = "MANUAL";

    private static final Logger log = LoggerFactory.getLogger(RecibirAvisoPago.class);

    public enum Resultado {
        PROCESADO,
        REPETIDO,
        /** No coincide con ninguna orden: queda guardado para revisarlo. */
        SIN_ORDEN,
        FIRMA_INVALIDA,
        /** Auténtico pero sin nada que aplicar (por ejemplo, un enlace que venció): se responde 200 y no se guarda. */
        IGNORADO,
        /** Proveedor o cuenta que este CRM no tiene: la URL del webhook está mal configurada. */
        DESCONOCIDO
    }

    private final CuentasCobro cuentas;
    private final RegistroProveedores proveedores;
    private final AvisosPago avisos;
    private final OrdenesPago ordenes;
    private final EntregaDePago entrega;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final Cupos cupos;
    private final Devoluciones devoluciones;
    private final ApplicationEventPublisher publicador;

    public RecibirAvisoPago(CuentasCobro cuentas, RegistroProveedores proveedores, AvisosPago avisos,
                            OrdenesPago ordenes, EntregaDePago entrega, AuditoriaService auditoria, Clock reloj,
                            Cupos cupos, Devoluciones devoluciones, ApplicationEventPublisher publicador) {
        this.cupos = cupos;
        this.devoluciones = devoluciones;
        this.publicador = publicador;
        this.cuentas = cuentas;
        this.proveedores = proveedores;
        this.avisos = avisos;
        this.ordenes = ordenes;
        this.entrega = entrega;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Resultado recibir(String codigoProveedor, UUID cuentaId, ProveedorPago.AvisoCrudo crudo) {
        Optional<CuentaCobro> cuenta = cuentas.porId(cuentaId).filter(c -> c.proveedor().equalsIgnoreCase(codigoProveedor));
        Optional<ProveedorPago> proveedor = proveedores.buscar(codigoProveedor);
        if (cuenta.isEmpty() || proveedor.isEmpty()) {
            log.warn("pagos.aviso_desconocido proveedor={} cuenta={}", codigoProveedor, cuentaId);
            return Resultado.DESCONOCIDO;
        }
        AvisoPago aviso;
        try {
            aviso = proveedor.get().leerAviso(crudo, cuenta.get());
        } catch (ProveedorPago.FirmaInvalida e) {
            // No se guarda nada que no venga de la pasarela.
            log.warn("pagos.firma_invalida proveedor={} cuenta={} motivo={}", codigoProveedor, cuentaId, e.getMessage());
            return Resultado.FIRMA_INVALIDA;
        } catch (ProveedorPago.SinEfecto e) {
            log.info("pagos.aviso_sin_efecto proveedor={} cuenta={} motivo={}", codigoProveedor, cuentaId, e.getMessage());
            return Resultado.IGNORADO;
        }
        String codigo = proveedor.get().codigo();
        if (!avisos.registrar(codigo, cuentaId, aviso.idAviso(), new String(crudo.cuerpo(), StandardCharsets.UTF_8),
                reloj.instant())) {
            return Resultado.REPETIDO;
        }
        return aplicar(codigo, aviso).isPresent() ? Resultado.PROCESADO : Resultado.SIN_ORDEN;
    }

    /** @return el resultado sobre la orden, o vacío si el aviso no es de ninguna orden de este CRM */
    @Transactional
    public Optional<ResultadoAviso> aplicar(String codigoProveedor, AvisoPago aviso) {
        Optional<OrdenPago> encontrada = buscarOrden(codigoProveedor, aviso)
                .flatMap(o -> {
                    // Primero la campaña y después la orden: el mismo orden de bloqueo que la tarea de cupos.
                    cupos.bloquear(o.campanaId());
                    return ordenes.paraActualizar(o.id());
                });
        if (encontrada.isEmpty()) {
            avisos.anotarResultado(codigoProveedor, aviso.idAviso(), "SIN_ORDEN", null);
            log.warn("pagos.aviso_sin_orden proveedor={} referencia={} codigo={}", codigoProveedor,
                    aviso.referenciaProveedor(), aviso.codigoOrden());
            return Optional.empty();
        }
        OrdenPago orden = encontrada.get();
        boolean yaPagada = orden.estado() == EstadoOrden.PAGADA;
        String medioPrevio = orden.medio();
        ResultadoAviso resultado = orden.aplicar(aviso);
        if (yaPagada && resultado == ResultadoAviso.YA_ESTABA && aviso.tipo() == AvisoPago.Tipo.PAGADO
                && aviso.medio() != null && medioPrevio != null && !aviso.medio().equalsIgnoreCase(medioPrevio)
                && !MANUAL.equalsIgnoreCase(aviso.medio()) && !MANUAL.equalsIgnoreCase(medioPrevio)) {
            // Pagó por un camino y luego por otro (Yape y el link, CIP y la tarjeta): son dos cobros de la misma orden. La validación a mano
            // de una captura (MANUAL) es la misma plata vista por otra puerta: si el webhook ganó la carrera, o al revés, es «ya estaba».
            resultado = ResultadoAviso.PAGO_DUPLICADO;
        }
        boolean tarde = resultado == ResultadoAviso.PAGADA_TARDE;
        if (resultado.pago() && sinCupo(orden)) {
            // Red de seguridad (specs/023): el pago entró pero el cupo ya no es suyo. Se devuelve, no se emite entrada y
            // queda primera en la lista de espera. La devolución sale después de confirmar esta transacción.
            orden.devolverPorFaltaDeCupo();
            resultado = ResultadoAviso.DEVUELTA_SIN_CUPO;
        }
        ordenes.actualizar(orden);
        avisos.anotarResultado(codigoProveedor, aviso.idAviso(), resultado.name(), orden.id());
        auditoria.registrar(EntregaDePago.ACTOR,
                resultado == ResultadoAviso.MONTO_DISTINTO ? Acciones.PAGO_MONTO_DISTINTO : Acciones.AVISO_PAGO,
                "ORDEN_PAGO", orden.id(), resultado.name(),
                "{\"aviso\":\"" + aviso.idAviso() + "\",\"importe\":\"" + aviso.importe() + "\",\"orden\":\""
                        + orden.importe() + "\"}");
        if (resultado == ResultadoAviso.PAGO_DUPLICADO) {
            auditoria.registrarSiempre(EntregaDePago.ACTOR, Acciones.PAGO_DUPLICADO, "ORDEN_PAGO", orden.id(),
                    medioPrevio + " y " + aviso.medio(), "{\"aviso\":\"" + aviso.idAviso() + "\",\"operacion\":\""
                            + aviso.numeroOperacion() + "\"}");
            log.error("pagos.pago_duplicado orden={} codigo={} primero={} segundo={}", orden.id(), orden.codigo(),
                    medioPrevio, aviso.medio());
            devoluciones.programarDuplicado(orden, aviso, reloj.instant());
            publicador.publishEvent(new PagoDuplicado(orden.id(), orden.asistenteId()));
        } else if (resultado == ResultadoAviso.DEVUELTA_SIN_CUPO) {
            devoluciones.programar(orden, "SIN_CUPO", reloj.instant());
            publicador.publishEvent(new PagoSinCupo(orden.id(), orden.asistenteId(), orden.campanaId(), orden.eventoId()));
        } else if (resultado.pago()) {
            entrega.entregar(orden, tarde);
        } else if (resultado.deshizoElPago()) {
            entrega.anular(orden);
            cupos.soltar(orden.campanaId(), orden.asistenteId(), reloj.instant());
        } else if (resultado == ResultadoAviso.ANULADA) {
            // Una orden anulada sin haberse pagado no se queda con el cupo reservado (spec 042, A-07): mismo camino que al devolver.
            cupos.soltar(orden.campanaId(), orden.asistenteId(), reloj.instant());
        }
        log.info("pagos.aviso_aplicado orden={} codigo={} resultado={}", orden.id(), orden.codigo(), resultado);
        return Optional.of(resultado);
    }

    /** Confirma el cupo de quien pagó; {@code true} si ya no hay (otra persona lo ocupó o lo tiene reservado). */
    private boolean sinCupo(OrdenPago orden) {
        Cupos.Resultado cupo = cupos.confirmarPago(orden.campanaId(), orden.asistenteId(), reloj.instant());
        if (cupo.estado() != Cupos.Estado.SIN_CUPO) {
            return false;
        }
        cupos.esperar(orden.campanaId(), orden.asistenteId(), true, reloj.instant());
        return true;
    }

    private Optional<OrdenPago> buscarOrden(String proveedor, AvisoPago aviso) {
        if (aviso.referenciaProveedor() != null) {
            Optional<OrdenPago> porReferencia = ordenes.porReferencia(proveedor, aviso.referenciaProveedor());
            if (porReferencia.isPresent()) {
                return porReferencia;
            }
        }
        return aviso.codigoOrden() == null ? Optional.empty() : ordenes.porCodigo(aviso.codigoOrden());
    }
}
