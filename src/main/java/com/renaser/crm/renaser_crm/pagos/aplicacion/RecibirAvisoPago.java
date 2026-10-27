package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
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

    public RecibirAvisoPago(CuentasCobro cuentas, RegistroProveedores proveedores, AvisosPago avisos,
                            OrdenesPago ordenes, EntregaDePago entrega, AuditoriaService auditoria, Clock reloj) {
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
                .flatMap(o -> ordenes.paraActualizar(o.id()));
        if (encontrada.isEmpty()) {
            avisos.anotarResultado(codigoProveedor, aviso.idAviso(), "SIN_ORDEN", null);
            log.warn("pagos.aviso_sin_orden proveedor={} referencia={} codigo={}", codigoProveedor,
                    aviso.referenciaProveedor(), aviso.codigoOrden());
            return Optional.empty();
        }
        OrdenPago orden = encontrada.get();
        ResultadoAviso resultado = orden.aplicar(aviso);
        ordenes.actualizar(orden);
        avisos.anotarResultado(codigoProveedor, aviso.idAviso(), resultado.name(), orden.id());
        auditoria.registrar(EntregaDePago.ACTOR,
                resultado == ResultadoAviso.MONTO_DISTINTO ? Acciones.PAGO_MONTO_DISTINTO : Acciones.AVISO_PAGO,
                "ORDEN_PAGO", orden.id(), resultado.name(),
                "{\"aviso\":\"" + aviso.idAviso() + "\",\"importe\":\"" + aviso.importe() + "\",\"orden\":\""
                        + orden.importe() + "\"}");
        if (resultado.pago()) {
            entrega.entregar(orden, resultado == ResultadoAviso.PAGADA_TARDE);
        } else if (resultado.deshizoElPago()) {
            entrega.anular(orden);
        }
        log.info("pagos.aviso_aplicado orden={} codigo={} resultado={}", orden.id(), orden.codigo(), resultado);
        return Optional.of(resultado);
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
