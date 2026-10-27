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
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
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
                                    String moneda, String nombre, String campana, List<String> alternativas,
                                    boolean primera) {

        InstruccionDePago(String estado, String codigo, String texto, Instant venceEn, BigDecimal monto,
                          String moneda) {
            this(estado, codigo, texto, venceEn, monto, moneda, null, null, List.of(), false);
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

    public Cobros(SolicitarCobro solicitar, AsistenteRepository asistentes, AtribucionSink atribuciones,
                  CondicionesDeCobro condiciones, OrdenesPago ordenes, Cupos cupos, PoliticaDeCupos politicas,
                  Clock reloj) {
        this.ordenes = ordenes;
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
        deSuEvento.ifPresent(elegida -> soltarLasOtrasOrdenes(asistenteId, elegida));
        return instruccionPara(asistenteId, deSuEvento, medio);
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
            return new InstruccionDePago(SolicitarCobro.Estado.NO_COBRA_EL_CRM.name(), null, null, null, null, null);
        }
        SolicitarCobro.Resultado r = solicitar.para(asistenteId, campana.get(), null, medio);
        if (r.estado() == SolicitarCobro.Estado.SIN_CUPO) {
            return sinCupo(asistenteId, campana.get());
        }
        OrdenPago o = r.orden();
        if (o == null || o.instruccion() == null) {
            return new InstruccionDePago(r.estado().name(), o == null ? null : o.codigo().valor(), null, null, null, null);
        }
        return new InstruccionDePago(r.estado().name(), o.codigo().valor(), o.instruccion().textoParaPersona(),
                o.venceEn(), o.importe().monto(), o.importe().moneda().getCurrencyCode());
    }

    /** Sin cupo: con lo que el bot arma un mensaje cálido, sin culpar a nadie, y las alternativas que sí tienen lugar. */
    private InstruccionDePago sinCupo(UUID asistenteId, UUID campanaId) {
        Instant ahora = reloj.instant();
        PoliticaDeCupos.Politica politica = politicas.de(campanaId).orElse(null);
        List<String> alternativas = politica == null ? List.of() : politicas.delEvento(politica.eventoId()).stream()
                .filter(p -> !p.campanaId().equals(campanaId) && cupos.hayLibre(p.campanaId(), ahora))
                .map(PoliticaDeCupos.Politica::nombre).toList();
        String nombre = asistentes.findById(asistenteId).map(a -> a.getNombre()).orElse(null);
        return new InstruccionDePago(SolicitarCobro.Estado.SIN_CUPO.name(), null, null, null, null, null, nombre,
                politica == null ? null : politica.nombre(), alternativas,
                cupos.filaDeEspera(campanaId).indexOf(asistenteId) == 0);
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
