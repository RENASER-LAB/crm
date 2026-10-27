package com.renaser.crm.renaser_crm.pagos;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CuentasCobro;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ElegirMetodoDePago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.CondicionesDeCobro;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos;

/**
 * La puerta pública del núcleo de pagos para los demás módulos (el bot, la consola): la instrucción de pago de una
 * persona inscrita. Lo de adentro (órdenes, pasarelas, avisos) no sale de {@code pagos}.
 *
 * <p>La campaña sale de donde vino la persona (su atribución) y, si llegó sin código, de la única campaña de su evento
 * que cobra con el CRM. Sin campaña que cobre con el CRM, no hay instrucción: se cobra como antes.
 */
@Service
public class Cobros {

    /**
     * Lo que se le dice a la persona; {@code estado} es el de {@link SolicitarCobro.Estado}.
     *
     * @param nombre       solo con {@code SIN_CUPO}: cómo se llama la persona, para el mensaje
     * @param campana      solo con {@code SIN_CUPO}: el nombre de la campaña que se llenó
     * @param alternativas solo con {@code SIN_CUPO}: otras campañas del mismo evento que todavía tienen cupo
     * @param primera      solo con {@code SIN_CUPO}: quedó primera en la lista de espera (ya había reservado antes)
     */
    public record InstruccionDePago(String estado, String codigo, String texto, Instant venceEn, BigDecimal monto,
                                    String moneda, List<String> metodos, String nombre, String campana,
                                    List<String> alternativas, boolean primera) {

        /** Sin los datos de «no hay aforo» (specs/023), que solo van con {@code SIN_CUPO}. */
        InstruccionDePago(String estado, String codigo, String texto, Instant venceEn, BigDecimal monto,
                          String moneda, List<String> metodos) {
            this(estado, codigo, texto, venceEn, monto, moneda, metodos, null, null, List.of(), false);
        }

        public boolean lista() {
            return SolicitarCobro.Estado.LISTA.name().equals(estado);
        }
    }

    private final SolicitarCobro solicitar;
    private final AsistenteRepository asistentes;
    private final AtribucionSink atribuciones;
    private final CondicionesDeCobro condiciones;
    private final OrdenesPago ordenes;
    private final Cupos cupos;
    private final PoliticaDeCupos politicas;
    private final Clock reloj;
    private final ElegirMetodoDePago metodos;
    private final CuentasCobro cuentas;

    public Cobros(SolicitarCobro solicitar, AsistenteRepository asistentes, AtribucionSink atribuciones,
                  CondicionesDeCobro condiciones, OrdenesPago ordenes, ElegirMetodoDePago metodos,
                  CuentasCobro cuentas, Cupos cupos, PoliticaDeCupos politicas, Clock reloj) {
        this.ordenes = ordenes;
        this.metodos = metodos;
        this.cuentas = cuentas;
        this.cupos = cupos;
        this.politicas = politicas;
        this.reloj = reloj;
        this.solicitar = solicitar;
        this.asistentes = asistentes;
        this.atribuciones = atribuciones;
        this.condiciones = condiciones;
    }

    @Transactional
    public InstruccionDePago instruccionPara(UUID asistenteId) {
        return instruccionPara(asistenteId, Cupos.Medio.LINK);
    }

    /** @param medio cómo va a pagar: de eso depende cuánto dura su reserva (specs/023). */
    @Transactional
    public InstruccionDePago instruccionPara(UUID asistenteId, Cupos.Medio medio) {
        return instruccionPara(asistenteId, campanaQueCobra(asistenteId), medio);
    }

    /**
     * La instrucción de la oferta que la persona eligió (specs/021): solo una campaña de su evento que cobre con el CRM.
     * Cualquier otra se trata como «no cobra el CRM», igual que sin elección.
     */
    @Transactional
    public InstruccionDePago instruccionPara(UUID asistenteId, UUID campanaElegida) {
        return instruccionPara(asistenteId, campanaElegida, Cupos.Medio.LINK);
    }

    @Transactional
    public InstruccionDePago instruccionPara(UUID asistenteId, UUID campanaElegida, Cupos.Medio medio) {
        Optional<UUID> deSuEvento = asistentes.findById(asistenteId)
                .flatMap(a -> condiciones.de(campanaElegida)
                        .filter(c -> c.eventoId().equals(a.getEventoId()) && c.dePago() && c.cobraElCrm()))
                .map(CondicionesDeCobro.Cobro::campanaId);
        deSuEvento.ifPresent(elegida -> {
            bloquearCampanas(asistenteId, elegida);
            soltarLasOtrasOrdenes(asistenteId, elegida);
        });
        return instruccionPara(asistenteId, deSuEvento, medio);
    }

    /**
     * Bloquea de una vez las campañas que se van a tocar (la elegida y las de las órdenes que se sueltan), ordenadas por id:
     * dos personas que cambian de oferta a la vez no se esperan en círculo (specs/023).
     */
    private void bloquearCampanas(UUID asistenteId, UUID elegida) {
        UUID evento = condiciones.de(elegida).map(CondicionesDeCobro.Cobro::eventoId).orElse(null);
        java.util.TreeSet<UUID> campanas = new java.util.TreeSet<>();
        campanas.add(elegida);
        ordenes.deAsistente(asistenteId).stream()
                .filter(o -> o.estado() == EstadoOrden.PENDIENTE && o.eventoId().equals(evento))
                .forEach(o -> campanas.add(o.campanaId()));
        campanas.forEach(cupos::bloquear);
    }

    /** Una persona no tiene dos códigos vivos para el mismo evento: al elegir una oferta, la orden pendiente de otra se suelta. */
    private void soltarLasOtrasOrdenes(UUID asistenteId, UUID elegida) {
        UUID evento = condiciones.de(elegida).map(CondicionesDeCobro.Cobro::eventoId).orElse(null);
        ordenes.deAsistente(asistenteId).stream()
                .filter(o -> o.estado() == EstadoOrden.PENDIENTE && o.eventoId().equals(evento)
                        && !o.campanaId().equals(elegida))
                .forEach(o -> {
                    // La reserva de esa oferta ya no hace falta: el cupo vuelve a quien lo espera (campaña primero, luego orden).
                    cupos.soltar(o.campanaId(), asistenteId, reloj.instant());
                    if (o.dejarDeEstarViva()) {
                        ordenes.actualizar(o);
                    }
                });
    }

    private InstruccionDePago instruccionPara(UUID asistenteId, Optional<UUID> campana, Cupos.Medio medio) {
        if (campana.isEmpty()) {
            return new InstruccionDePago(SolicitarCobro.Estado.NO_COBRA_EL_CRM.name(), null, null, null, null, null, List.of());
        }
        SolicitarCobro.Resultado r = solicitar.para(asistenteId, campana.get(), null, medio);
        if (r.estado() == SolicitarCobro.Estado.SIN_CUPO) {
            return sinCupo(asistenteId, campana.get());
        }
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
    public record RespuestaDeMetodo(String estado, String codigo, String texto, boolean puedeReintentar,
                                    SinAforo sinAforo) {

        public RespuestaDeMetodo(String estado, String codigo, String texto, boolean puedeReintentar) {
            this(estado, codigo, texto, puedeReintentar, null);
        }
    }

    /** Con lo que el bot arma el «no hay aforo» (specs/023); es el mismo de {@link InstruccionDePago}. */
    public record SinAforo(String nombre, String campana, List<String> alternativas, boolean primera) {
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
        if (base.estado().equals(SolicitarCobro.Estado.SIN_CUPO.name())) {
            return sinAforo(base);
        }
        if (!base.lista()) {
            return new RespuestaDeMetodo(base.estado(), base.codigo(), null, false);
        }
        UUID campana = campanaElegida != null ? campanaElegida : campanaQueCobra(asistenteId).orElseThrow();
        OrdenPago orden = ordenes.pendienteDe(asistenteId, campana).orElseThrow();
        ElegirMetodoDePago.Resultado r = switch (metodo) {
            case TARJETA -> metodos.tarjeta(orden.id());
            case CIP -> {
                // El CIP amplía la reserva y la orden (una sola vez, después de crearse), sin perder el cupo (specs/023).
                var a = asistentes.findById(asistenteId).orElseThrow();
                yield metodos.cip(orden.id(), a.getNombre(), a.getEmail());
            }
            case YAPE -> metodos.yape(orden.id(), celular, codigoAprobacion);
        };
        if (r.estado() == ElegirMetodoDePago.Estado.DEVUELTO_SIN_CUPO) {
            // Cobró y no había cupo: ya se devuelve solo. No se le reserva nada nuevo; se le explica el aforo.
            return sinAforo(sinCupo(asistenteId, campana));
        }
        if (r.estado() == ElegirMetodoDePago.Estado.SIN_CUPO) {
            // La reserva venció antes de cobrar: no se cobró nada. Un solo «no hay aforo» para todo el bot: si todavía hay
            // cupo se le genera una reserva nueva; si no, queda en la lista de espera (specs/023).
            InstruccionDePago otra = campanaElegida == null ? instruccionPara(asistenteId)
                    : instruccionPara(asistenteId, campanaElegida);
            if (otra.estado().equals(SolicitarCobro.Estado.SIN_CUPO.name())) {
                return sinAforo(otra);
            }
            if (otra.lista()) {
                return new RespuestaDeMetodo(ElegirMetodoDePago.Estado.LISTA.name(), otra.codigo(),
                        "Se venció el tiempo de tu reserva y generamos otra. " + otra.texto(), false);
            }
        }
        return new RespuestaDeMetodo(r.estado().name(), orden.codigo().valor(), r.texto(), r.puedeReintentar());
    }

    private static RespuestaDeMetodo sinAforo(InstruccionDePago i) {
        return new RespuestaDeMetodo(SolicitarCobro.Estado.SIN_CUPO.name(), null, null, false,
                new SinAforo(i.nombre(), i.campana(), i.alternativas(), i.primera()));
    }

    /** Sin cupo: con lo que el bot arma un mensaje cálido, sin culpar a nadie, y las alternativas que sí tienen lugar. */
    private InstruccionDePago sinCupo(UUID asistenteId, UUID campanaId) {
        Instant ahora = reloj.instant();
        PoliticaDeCupos.Politica politica = politicas.de(campanaId).orElse(null);
        List<String> alternativas = politica == null ? List.of() : politicas.delEvento(politica.eventoId()).stream()
                .filter(p -> !p.campanaId().equals(campanaId) && cupos.hayLibre(p.campanaId(), ahora))
                .map(PoliticaDeCupos.Politica::nombre).toList();
        String nombre = asistentes.findById(asistenteId).map(a -> a.getNombre()).orElse(null);
        return new InstruccionDePago(SolicitarCobro.Estado.SIN_CUPO.name(), null, null, null, null, null, List.of(),
                nombre, politica == null ? null : politica.nombre(), alternativas,
                cupos.conPrioridad(campanaId, asistenteId));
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
