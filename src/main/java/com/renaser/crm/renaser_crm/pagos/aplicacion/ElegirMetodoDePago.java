package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.dominio.ResultadoAviso;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

/**
 * Cómo paga la persona su orden (specs/022): tarjeta (el enlace que ya trae la orden), un CIP de PagoEfectivo para la
 * banca por internet o un agente, o Yape sin enlace con el código que genera en su app. Todo entra por la misma pasarela
 * y la misma cuenta, y se aplica por el mismo camino del núcleo que un aviso: una sola forma de marcar una orden pagada.
 *
 * <p>Qué métodos hay lo decide la cuenta de cobro (los que la pasarela tiene activados para ese comercio) y lo que sabe
 * hacer el adaptador. Yape es síncrono y no abre una transacción durante las llamadas a la pasarela.
 */
@Service
public class ElegirMetodoDePago {

    private static final Logger log = LoggerFactory.getLogger(ElegirMetodoDePago.class);

    public enum Estado {
        /** Hay instrucción para la persona (el enlace o el CIP). */
        LISTA,
        /** El pago se aprobó y la orden quedó pagada. */
        PAGADO,
        /** Yape no aprobó: {@code texto} dice por qué y {@code puedeReintentar} si otro código sirve. */
        RECHAZADO,
        /** Ya se probaron demasiados códigos de Yape en esta orden. */
        INTENTOS_AGOTADOS,
        /** La cuenta o el adaptador no ofrecen ese método. */
        METODO_NO_DISPONIBLE,
        /** La orden ya no está pendiente (venció, se anuló o es de otra persona). */
        SIN_ORDEN,
        /** Se acabó el cupo o la reserva venció: no se cobró nada ni se da ninguna instrucción (specs/023). */
        SIN_CUPO,
        /** Cobró pero no había cupo: se devuelve solo y se le explica el aforo (specs/023). */
        DEVUELTO_SIN_CUPO,
        /** La pasarela no respondió. */
        PROVEEDOR_NO_RESPONDE,
        /** No se sabe si la pasarela cobró, o cobró un importe distinto: lo revisa una persona del equipo. */
        EN_REVISION
    }

    /** @param puedeReintentar solo en {@code RECHAZADO}: un código nuevo podría funcionar */
    public record Resultado(Estado estado, String texto, boolean puedeReintentar, OrdenPago orden) {
        static Resultado de(Estado estado, String texto, OrdenPago orden) {
            return new Resultado(estado, texto, false, orden);
        }
    }

    private final OrdenesPago ordenes;
    private final CuentasCobro cuentas;
    private final RegistroProveedores proveedores;
    private final AvisosPago avisos;
    private final RecibirAvisoPago recibir;
    private final AuditoriaService auditoria;
    private final PagosProperties propiedades;
    private final TransactionTemplate transaccion;
    private final Clock reloj;
    private final Cupos cupos;

    public ElegirMetodoDePago(OrdenesPago ordenes, CuentasCobro cuentas, RegistroProveedores proveedores,
                              AvisosPago avisos, RecibirAvisoPago recibir, AuditoriaService auditoria,
                              PagosProperties propiedades, TransactionTemplate transaccion, Clock reloj, Cupos cupos) {
        this.cupos = cupos;
        this.ordenes = ordenes;
        this.cuentas = cuentas;
        this.proveedores = proveedores;
        this.avisos = avisos;
        this.recibir = recibir;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
        this.transaccion = transaccion;
        this.reloj = reloj;
    }

    /**
     * Los métodos que se pueden ofrecer con esa cuenta: los que ella tiene activados y que su adaptador sabe hacer.
     * Con uno solo (la tarjeta, como siempre) no hay nada que elegir.
     */
    public Set<MetodoPago> ofrecidos(CuentaCobro cuenta) {
        Set<MetodoPago> ofrecidos = EnumSet.of(MetodoPago.TARJETA);
        proveedores.buscar(cuenta.proveedor()).ifPresent(p -> {
            if (cuenta.metodos().contains(MetodoPago.YAPE) && p instanceof PagoConYape) {
                ofrecidos.add(MetodoPago.YAPE);
            }
            if (cuenta.metodos().contains(MetodoPago.CIP) && p instanceof PagoConCip) {
                ofrecidos.add(MetodoPago.CIP);
            }
        });
        return ofrecidos;
    }

    /** Tarjeta: el enlace que la orden ya tiene desde que se creó el cobro. */
    public Resultado tarjeta(UUID ordenId) {
        return transaccion.execute(estado -> ordenes.paraActualizar(ordenId)
                .map(o -> {
                    if (o.estado() == EstadoOrden.PENDIENTE && !o.vigente(reloj.instant())) {
                        return Resultado.de(Estado.SIN_CUPO, SIN_CUPO, o);
                    }
                    if (o.estado() != EstadoOrden.PENDIENTE || o.instruccion() == null) {
                        return Resultado.de(o.estado() == EstadoOrden.PAGADA ? Estado.PAGADO : Estado.SIN_ORDEN, null, o);
                    }
                    return Resultado.de(Estado.LISTA, o.instruccion().textoParaPersona(), o);
                }).orElseGet(() -> Resultado.de(Estado.SIN_ORDEN, null, null)));
    }

    /** CIP: pide uno a la pasarela (una sola vez por orden; si ya lo tiene, devuelve el mismo). */
    public Resultado cip(UUID ordenId, String nombre, String correo) {
        return transaccion.execute(estado -> {
            // Orden de bloqueos: primero la campaña y después la orden (specs/023).
            ordenes.porId(ordenId).ifPresent(o -> cupos.bloquear(o.campanaId()));
            Optional<OrdenPago> encontrada = ordenes.paraActualizar(ordenId);
            if (encontrada.isEmpty()) {
                return Resultado.de(Estado.SIN_ORDEN, null, null);
            }
            OrdenPago orden = encontrada.get();
            if (orden.estado() == EstadoOrden.PENDIENTE && !orden.vigente(reloj.instant())) {
                return Resultado.de(Estado.SIN_CUPO, SIN_CUPO, orden);
            }
            if (orden.estado() != EstadoOrden.PENDIENTE) {
                return Resultado.de(orden.estado() == EstadoOrden.PAGADA ? Estado.PAGADO : Estado.SIN_ORDEN, null, orden);
            }
            CuentaCobro cuenta = cuentas.porId(orden.cuentaCobroId()).orElseThrow();
            if (!ofrecidos(cuenta).contains(MetodoPago.CIP)) {
                return Resultado.de(Estado.METODO_NO_DISPONIBLE, null, orden);
            }
            if (orden.referenciaCip() != null && orden.instruccionCip() != null) {
                return Resultado.de(Estado.LISTA, orden.instruccionCip().textoParaPersona(), orden);
            }
            PagoConCip adaptador = (PagoConCip) proveedores.exigir(orden.proveedor());
            try {
                // El CIP vale más tiempo que el link (60 min contra 10): la reserva y la orden se amplían UNA sola vez y solo
                // si el CIP se creó (si la pasarela falla no se toca nada). Se pide el CIP con el vencimiento ya ampliado.
                Instant ahora = reloj.instant();
                Optional<Instant> ampliado = cupos.venceAmpliado(orden.campanaId(), orden.asistenteId(), Cupos.Medio.CIP, ahora);
                Instant venceParaElCip = ampliado.filter(v -> v.isAfter(orden.venceEn())).orElse(orden.venceEn());
                PagoConCip.CipCreado cip = adaptador.crearCip(
                        new PagoConCip.SolicitudCip(orden.codigo(), orden.importe(), venceParaElCip, cuenta, nombre, correo));
                if (ampliado.isPresent()) {
                    Cupos.Resultado r = cupos.ampliar(orden.campanaId(), orden.asistenteId(), Cupos.Medio.CIP, ahora);
                    if (r.estado() == Cupos.Estado.RESERVADO) {
                        orden.ampliarPlazo(r.venceEn());
                    }
                }
                orden.registrarCip(cip.cip(), cip.instruccion());
                ordenes.actualizar(orden);
                auditoria.registrar(EntregaDePago.ACTOR, Acciones.PAGO_METODO_ELEGIDO, "ORDEN_PAGO", orden.id(), "CIP", null);
                log.info("pagos.cip_creado orden={} codigo={}", orden.id(), orden.codigo());
                return Resultado.de(Estado.LISTA, cip.instruccion().textoParaPersona(), orden);
            } catch (RuntimeException pasarelaCaida) {
                log.warn("pagos.cip_no_creado orden={} causa={}", orden.id(), pasarelaCaida.toString());
                return Resultado.de(Estado.PROVEEDOR_NO_RESPONDE, null, orden);
            }
        });
    }

    /**
     * Yape: cobra con el celular y el código de 6 dígitos. Nada de esto se guarda ni se loguea: solo se cuenta el intento.
     * Con éxito la orden queda pagada por el mismo camino de un aviso (idempotente por la referencia del cobro).
     */
    public Resultado yape(UUID ordenId, String celular, String codigoAprobacion) {
        Intento intento = transaccion.execute(estado -> abrirIntento(ordenId));
        if (intento.fallo() != null) {
            return intento.fallo();
        }
        try {
            return pagarConYape(intento, ordenId, celular, codigoAprobacion);
        } catch (RuntimeException inesperada) {
            cerrarIntento(ordenId, false);
            throw inesperada;
        }
    }

    private Resultado pagarConYape(Intento intento, UUID ordenId, String celular, String codigoAprobacion) {
        PagoConYape adaptador = (PagoConYape) proveedores.exigir(intento.orden().proveedor());
        // Justo antes de autorizar el cobro el adaptador vuelve a preguntar si la orden sigue pendiente y en plazo.
        PagoConYape.ResultadoYape r = adaptador.pagar(new PagoConYape.SolicitudYape(intento.orden().codigo(),
                intento.orden().importe(), intento.numero(), intento.cuenta(), celular, codigoAprobacion,
                () -> sigueVigente(ordenId)));
        return switch (r) {
            case PagoConYape.ResultadoYape.Aprobado a -> {
                cerrarIntento(ordenId, false);
                yield aplicarPagoDeYape(intento.orden(), a.aviso());
            }
            case PagoConYape.ResultadoYape.Incierto i -> {
                // Hasta que una persona lo resuelva no se admite otro intento de Yape en esta orden: podría cobrar dos veces.
                cerrarIntento(ordenId, true);
                auditoria.registrarSiempre(EntregaDePago.ACTOR, Acciones.PAGO_YAPE_INCIERTO, "ORDEN_PAGO",
                        intento.orden().id(), "intento " + intento.numero(), null);
                yield Resultado.de(Estado.EN_REVISION, i.texto(), intento.orden());
            }
            case PagoConYape.ResultadoYape.Rechazado x when x.motivo() == PagoConYape.Motivo.SIN_CUPO -> {
                cerrarIntento(ordenId, false);
                yield Resultado.de(Estado.SIN_CUPO, SIN_CUPO, intento.orden());
            }
            case PagoConYape.ResultadoYape.Rechazado x -> {
                cerrarIntento(ordenId, false);
                boolean quedan = intento.numero() < propiedades.yapeIntentos();
                if (x.motivo() == PagoConYape.Motivo.CODIGO && !quedan) {
                    yield Resultado.de(Estado.INTENTOS_AGOTADOS, AGOTADOS, intento.orden());
                }
                yield new Resultado(Estado.RECHAZADO, x.texto(), x.motivo() == PagoConYape.Motivo.CODIGO && quedan,
                        intento.orden());
            }
        };
    }

    /** Termina el intento: o queda incierto (bloquea los siguientes) o se libera. La compra que se mandó queda guardada. */
    private void cerrarIntento(UUID ordenId, boolean incierto) {
        transaccion.executeWithoutResult(estado -> ordenes.porId(ordenId).ifPresent(o -> {
            cupos.bloquear(o.campanaId());
            ordenes.paraActualizar(ordenId).ifPresent(orden -> {
                if (incierto) {
                    orden.marcarYapeIncierto();
                } else {
                    orden.cerrarIntentoYape();
                }
                ordenes.actualizar(orden);
            });
        }));
    }

    static final String SIN_CUPO = "Ya no hay cupo o tu reserva venció, y no se te cobró nada.";

    /** En una transacción corta y con la fila bloqueada: la orden sigue pendiente y su plazo no ha pasado. */
    private boolean sigueVigente(UUID ordenId) {
        return Boolean.TRUE.equals(transaccion.execute(estado -> ordenes.paraActualizar(ordenId)
                .map(o -> o.vigente(reloj.instant())).orElse(false)));
    }

    static final String SIN_RESOLVER = "Estamos revisando tu pago anterior de Yape. No pagues otra vez: una persona del "
            + "equipo lo revisa y te avisa por aquí.";
    static final String EN_CURSO = "Ese intento ya se estaba procesando. Espera un momento antes de mandar otro código.";
    static final String AGOTADOS = "Ya probaste varias veces con Yape. Elige otra forma de pago: tarjeta o transferencia.";

    private record Intento(OrdenPago orden, CuentaCobro cuenta, int numero, Resultado fallo) {
    }

    /** Valida la orden y el método, y cuenta el intento antes de llamar a la pasarela (así un corte no regala intentos). */
    private Intento abrirIntento(UUID ordenId) {
        ordenes.porId(ordenId).ifPresent(o -> cupos.bloquear(o.campanaId()));
        Optional<OrdenPago> encontrada = ordenes.paraActualizar(ordenId);
        if (encontrada.isEmpty()) {
            return falla(Estado.SIN_ORDEN, null, null);
        }
        OrdenPago orden = encontrada.get();
        // Antes de tocar a la pasarela: pendiente y en plazo. Si no, no se llama a Niubiz.
        if (orden.estado() == EstadoOrden.PENDIENTE && !orden.vigente(reloj.instant())) {
            return falla(Estado.SIN_CUPO, SIN_CUPO, orden);
        }
        if (orden.estado() != EstadoOrden.PENDIENTE) {
            return falla(orden.estado() == EstadoOrden.PAGADA ? Estado.PAGADO : Estado.SIN_ORDEN, null, orden);
        }
        CuentaCobro cuenta = cuentas.porId(orden.cuentaCobroId()).orElseThrow();
        if (!ofrecidos(cuenta).contains(MetodoPago.YAPE)) {
            return falla(Estado.METODO_NO_DISPONIBLE, null, orden);
        }
        if (orden.intentosYape() >= propiedades.yapeIntentos()) {
            return falla(Estado.INTENTOS_AGOTADOS, AGOTADOS, orden);
        }
        // Un solo intento a la vez por orden (esta fila está bloqueada): dos mensajes simultáneos no cobran dos veces, y
        // tras un resultado incierto no se admite otro hasta que el equipo lo resuelva.
        if ("INCIERTO".equals(orden.yapeEstado())) {
            return falla(Estado.EN_REVISION, SIN_RESOLVER, orden);
        }
        if (orden.yapeBloqueado(reloj.instant())) {
            return new Intento(orden, null, 0, new Resultado(Estado.RECHAZADO, EN_CURSO, true, orden));
        }
        orden.contarIntentoYape();
        orden.abrirIntentoYape(orden.codigo().valor() + "-" + orden.intentosYape(), reloj.instant());
        ordenes.actualizar(orden);
        auditoria.registrar(EntregaDePago.ACTOR, Acciones.PAGO_METODO_ELEGIDO, "ORDEN_PAGO", orden.id(),
                "YAPE intento " + orden.intentosYape(), null);
        return new Intento(orden, cuenta, orden.intentosYape(), null);
    }

    private static Intento falla(Estado estado, String texto, OrdenPago orden) {
        return new Intento(orden, null, 0, Resultado.de(estado, texto, orden));
    }

    private Resultado aplicarPagoDeYape(OrdenPago orden, AvisoPago aviso) {
        try {
            Optional<ResultadoAviso> resultado = transaccion.execute(estado -> {
                avisos.registrar(orden.proveedor(), orden.cuentaCobroId(), aviso.idAviso(), "{\"origen\":\"yape\"}",
                        reloj.instant());
                return recibir.aplicar(orden.proveedor(), aviso);
            });
            if (resultado.isPresent() && resultado.get() == ResultadoAviso.DEVUELTA_SIN_CUPO) {
                // Cobró pero ya no había cupo: se devuelve solo y la persona recibe el mismo «no hay aforo» de siempre.
                return Resultado.de(Estado.DEVUELTO_SIN_CUPO, null, orden);
            }
            if (resultado.isPresent() && (resultado.get().pago() || resultado.get() == ResultadoAviso.YA_ESTABA
                    || resultado.get() == ResultadoAviso.PAGO_DUPLICADO)) {
                return Resultado.de(Estado.PAGADO, null, orden);
            }
            return Resultado.de(Estado.EN_REVISION, REVISION, orden);
        } catch (RuntimeException e) {
            // La pasarela ya cobró y no pudimos anotarlo: queda a la vista para que una persona lo concilie.
            log.error("pagos.yape_cobrado_sin_aplicar orden={} aviso={} causa={}", orden.codigo(), aviso.idAviso(),
                    e.toString());
            return Resultado.de(Estado.EN_REVISION, REVISION, orden);
        }
    }

    static final String REVISION = "Recibimos tu pago, pero una persona del equipo tiene que revisarlo. No pagues otra vez: "
            + "te avisamos por aquí apenas quede confirmado.";
}
