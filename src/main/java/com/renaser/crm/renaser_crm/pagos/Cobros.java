package com.renaser.crm.renaser_crm.pagos;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CuentasCobro;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ElegirMetodoDePago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.CondicionesDeCobro;

/**
 * La puerta pública del núcleo de pagos para los demás módulos (el bot, la consola): la instrucción de pago de una
 * persona inscrita. Lo de adentro (órdenes, pasarelas, avisos) no sale de {@code pagos}.
 *
 * <p>La campaña sale de donde vino la persona (su atribución) y, si llegó sin código, de la única campaña de su evento
 * que cobra con el CRM. Sin campaña que cobre con el CRM, no hay instrucción: se cobra como antes.
 */
@Service
public class Cobros {

    /** Lo que se le dice a la persona; {@code estado} es el de {@link SolicitarCobro.Estado}. */
    public record InstruccionDePago(String estado, String codigo, String texto, Instant venceEn, BigDecimal monto,
                                    String moneda, List<String> metodos) {

        public boolean lista() {
            return SolicitarCobro.Estado.LISTA.name().equals(estado);
        }
    }

    private final SolicitarCobro solicitar;
    private final AsistenteRepository asistentes;
    private final AtribucionSink atribuciones;
    private final CondicionesDeCobro condiciones;
    private final OrdenesPago ordenes;
    private final ElegirMetodoDePago metodos;
    private final CuentasCobro cuentas;

    public Cobros(SolicitarCobro solicitar, AsistenteRepository asistentes, AtribucionSink atribuciones,
                  CondicionesDeCobro condiciones, OrdenesPago ordenes, ElegirMetodoDePago metodos,
                  CuentasCobro cuentas) {
        this.ordenes = ordenes;
        this.metodos = metodos;
        this.cuentas = cuentas;
        this.solicitar = solicitar;
        this.asistentes = asistentes;
        this.atribuciones = atribuciones;
        this.condiciones = condiciones;
    }

    @Transactional
    public InstruccionDePago instruccionPara(UUID asistenteId) {
        return instruccionPara(asistenteId, campanaQueCobra(asistenteId));
    }

    /**
     * La instrucción de la oferta que la persona eligió (specs/021): solo una campaña de su evento que cobre con el CRM.
     * Cualquier otra se trata como «no cobra el CRM», igual que sin elección.
     */
    @Transactional
    public InstruccionDePago instruccionPara(UUID asistenteId, UUID campanaElegida) {
        Optional<UUID> deSuEvento = asistentes.findById(asistenteId)
                .flatMap(a -> condiciones.de(campanaElegida)
                        .filter(c -> c.eventoId().equals(a.getEventoId()) && c.dePago() && c.cobraElCrm()))
                .map(CondicionesDeCobro.Cobro::campanaId);
        deSuEvento.ifPresent(elegida -> soltarLasOtrasOrdenes(asistenteId, elegida));
        return instruccionPara(asistenteId, deSuEvento);
    }

    /** Una persona no tiene dos códigos vivos para el mismo evento: al elegir una oferta, la orden pendiente de otra se suelta. */
    private void soltarLasOtrasOrdenes(UUID asistenteId, UUID elegida) {
        UUID evento = condiciones.de(elegida).map(CondicionesDeCobro.Cobro::eventoId).orElse(null);
        ordenes.deAsistente(asistenteId).stream()
                .filter(o -> o.estado() == EstadoOrden.PENDIENTE && o.eventoId().equals(evento)
                        && !o.campanaId().equals(elegida))
                .filter(OrdenPago::dejarDeEstarViva)
                .forEach(ordenes::actualizar);
    }

    private InstruccionDePago instruccionPara(UUID asistenteId, Optional<UUID> campana) {
        if (campana.isEmpty()) {
            return new InstruccionDePago(SolicitarCobro.Estado.NO_COBRA_EL_CRM.name(), null, null, null, null, null, List.of());
        }
        SolicitarCobro.Resultado r = solicitar.para(asistenteId, campana.get(), null);
        OrdenPago o = r.orden();
        if (o == null || o.instruccion() == null) {
            return new InstruccionDePago(r.estado().name(), o == null ? null : o.codigo().valor(), null, null, null, null,
                    List.of());
        }
        return new InstruccionDePago(r.estado().name(), o.codigo().valor(), o.instruccion().textoParaPersona(),
                o.venceEn(), o.importe().monto(), o.importe().moneda().getCurrencyCode(), metodosOfrecidos(o));
    }

    /** Solo se listan cuando hay de dónde elegir: con la tarjeta sola, el bot sigue como siempre. */
    private List<String> metodosOfrecidos(OrdenPago o) {
        return cuentas.porId(o.cuentaCobroId()).map(metodos::ofrecidos).filter(m -> m.size() > 1)
                .map(m -> m.stream().sorted().map(Enum::name).toList()).orElse(List.of());
    }

    /**
     * Lo que dice el bot cuando la persona eligió cómo pagar (specs/022). {@code estado} es el de
     * {@link ElegirMetodoDePago.Estado}. Sin transacción propia: Yape llama a la pasarela y no debe retener la base.
     */
    public record RespuestaDeMetodo(String estado, String codigo, String texto, boolean puedeReintentar) {
    }

    /**
     * @param metodo TARJETA, YAPE o CIP
     * @throws IllegalArgumentException si no es ninguno de ellos
     */
    public RespuestaDeMetodo elegirMetodo(UUID asistenteId, UUID campanaElegida, String metodo, String celular,
                                          String codigoAprobacion) {
        return elegirMetodo(asistenteId, campanaElegida, MetodoPago.valueOf(metodo), celular, codigoAprobacion);
    }

    public RespuestaDeMetodo elegirMetodo(UUID asistenteId, UUID campanaElegida, MetodoPago metodo, String celular,
                                          String codigoAprobacion) {
        // Quien ya pagó esa campaña no recibe otra orden ni se le cobra de nuevo: un reintento del bot es inofensivo.
        Optional<UUID> candidata = campanaElegida != null ? Optional.of(campanaElegida) : campanaQueCobra(asistenteId);
        if (candidata.isPresent() && ordenes.deAsistente(asistenteId).stream()
                .anyMatch(o -> o.estado() == EstadoOrden.PAGADA && o.campanaId().equals(candidata.get()))) {
            return new RespuestaDeMetodo(ElegirMetodoDePago.Estado.PAGADO.name(), null, null, false);
        }
        InstruccionDePago base = campanaElegida == null ? instruccionPara(asistenteId)
                : instruccionPara(asistenteId, campanaElegida);
        if (!base.lista()) {
            return new RespuestaDeMetodo(base.estado(), base.codigo(), null, false);
        }
        UUID campana = campanaElegida != null ? campanaElegida : campanaQueCobra(asistenteId).orElseThrow();
        OrdenPago orden = ordenes.pendienteDe(asistenteId, campana).orElseThrow();
        ElegirMetodoDePago.Resultado r = switch (metodo) {
            case TARJETA -> metodos.tarjeta(orden.id());
            case CIP -> {
                var a = asistentes.findById(asistenteId).orElseThrow();
                yield metodos.cip(orden.id(), a.getNombre(), a.getEmail());
            }
            case YAPE -> metodos.yape(orden.id(), celular, codigoAprobacion);
        };
        return new RespuestaDeMetodo(r.estado().name(), orden.codigo().valor(), r.texto(), r.puedeReintentar());
    }

    private Optional<UUID> campanaQueCobra(UUID asistenteId) {
        Optional<UUID> atribuida = atribuciones.ultimaDe(asistenteId)
                .map(AtribucionSink.CampanaAtribuida::campanaId)
                .filter(id -> condiciones.de(id).filter(c -> c.dePago() && c.cobraElCrm()).isPresent());
        if (atribuida.isPresent()) {
            return atribuida;
        }
        return asistentes.findById(asistenteId)
                .flatMap(a -> condiciones.unicaQueCobraElCrm(a.getEventoId()))
                .map(CondicionesDeCobro.Cobro::campanaId);
    }
}
