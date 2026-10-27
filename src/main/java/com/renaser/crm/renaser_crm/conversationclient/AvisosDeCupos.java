package com.renaser.crm.renaser_crm.conversationclient;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.PoliticaEntrada;
import com.renaser.crm.renaser_crm.cupos.CupoLiberado;
import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.cupos.ReservaVencida;
import com.renaser.crm.renaser_crm.pagos.Cobros;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.CondicionesDeCobro;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Los dos avisos de los cupos que no los pide la persona en ese momento (specs/023). Los dos <b>solo salen con la ventana
 * de 24 h abierta</b>: se verifica antes de enviar y, si está cerrada, no se manda nada (hay miedo a un baneo).
 *
 * <ul>
 *   <li><b>Venció la reserva sin pago:</b> «Se venció el tiempo para tu pago (N minutos)…», con el botón «Generar otro».
 *       El botón vuelve al bot como {@code oferta:<registro>:<campaña>}, el mismo camino de quien elige una oferta, que
 *       le pide un cobro nuevo al CRM.</li>
 *   <li><b>Se liberó un cupo:</b> se le ofrece al primero de la lista de espera, y solo a él. Si su ventana está cerrada,
 *       el cupo queda libre para quien llegue (y si esa persona escribe después, se le dice si hay cupo). Con pago se
 *       le reserva y se le manda su instrucción; gratis se le inscribe y se le emite la entrada.</li>
 * </ul>
 *
 * <p>Corren {@code AFTER_COMMIT} y en su propia transacción: lo que decidió el cupo ya está confirmado y un fallo al
 * enviar no lo deshace.
 */
@Component
public class AvisosDeCupos {

    private static final Logger log = LoggerFactory.getLogger(AvisosDeCupos.class);

    public static final String BOTON_GENERAR_OTRO = "Generar otro";

    private final Cupos cupos;
    private final AsistenteRepository asistentes;
    private final AsistenteService estados;
    private final PoliticaEntrada politicaEntrada;
    private final TicketService tickets;
    private final Cobros cobros;
    private final CondicionesDeCobro condiciones;
    private final PoliticaDeCupos politicas;
    private final MensajeriaSaliente mensajeria;
    private final ObjectProvider<ChannelPolicy> canal;
    private final Clock reloj;

    public AvisosDeCupos(Cupos cupos, AsistenteRepository asistentes, AsistenteService estados,
                         PoliticaEntrada politicaEntrada, TicketService tickets, Cobros cobros,
                         CondicionesDeCobro condiciones, PoliticaDeCupos politicas, MensajeriaSaliente mensajeria,
                         ObjectProvider<ChannelPolicy> canal, Clock reloj) {
        this.cupos = cupos;
        this.asistentes = asistentes;
        this.estados = estados;
        this.politicaEntrada = politicaEntrada;
        this.tickets = tickets;
        this.cobros = cobros;
        this.condiciones = condiciones;
        this.politicas = politicas;
        this.mensajeria = mensajeria;
        this.canal = canal;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ venció la reserva

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alVencerLaReserva(ReservaVencida evento) {
        try {
            Asistente a = asistentes.findById(evento.asistenteId()).orElse(null);
            if (a == null || !ventanaAbierta(a.getTelefonoNormalizado())) {
                log.info("cupos.aviso_vencida_sin_ventana asistente={}", evento.asistenteId());
                return;
            }
            MensajeInteractivo menu = MensajeInteractivo.conBotones(textoVencida(evento.minutos()), List.of(
                    MensajeInteractivo.Opcion.de("oferta:" + a.getId() + ":" + evento.campanaId(), BOTON_GENERAR_OTRO)));
            enviar(PeticionEnvio.interactivo(a.getId(), a.getTelefonoNormalizado(), menu, OrigenEnvio.A_PEDIDO)
                    .conClave("cupos:vencida:" + a.getId() + ":" + evento.campanaId() + ":" + reloj.instant().getEpochSecond(),
                            reloj.instant()));
        } catch (RuntimeException e) {
            log.warn("cupos.aviso_vencida_fallo asistente={} causa={}", evento.asistenteId(), e.toString());
        }
    }

    public static String textoVencida(int minutos) {
        return "Se venció el tiempo para tu pago (" + minutos + " minutos) y liberamos tu cupo. "
                + "Si todavía quieres ir, te genero un nuevo pago.";
    }

    // ------------------------------------------------------------------ se liberó un cupo

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alLiberarseUnCupo(CupoLiberado evento) {
        try {
            ofrecer(evento.campanaId());
        } catch (RuntimeException e) {
            log.warn("cupos.oferta_fallo campana={} causa={}", evento.campanaId(), e.toString());
        }
    }

    /** @return si se le ofreció el cupo al primero de la lista */
    boolean ofrecer(UUID campanaId) {
        Optional<UUID> primero = cupos.primeroEnEspera(campanaId);
        if (primero.isEmpty()) {
            return false;
        }
        Asistente a = asistentes.findById(primero.get()).orElse(null);
        if (a == null || !ventanaAbierta(a.getTelefonoNormalizado())) {
            // Nada proactivo fuera de la ventana: el cupo queda libre para quien llegue.
            log.info("cupos.oferta_sin_ventana campana={} asistente={}", campanaId, primero.get());
            return false;
        }
        Instant ahora = reloj.instant();
        String campana = politicas.de(campanaId).map(PoliticaDeCupos.Politica::nombre).orElse("tu campaña");
        boolean dePago = condiciones.de(campanaId).filter(c -> c.dePago() && c.cobraElCrm()).isPresent();
        String texto;
        if (dePago) {
            Cobros.InstruccionDePago i = cobros.instruccionPara(a.getId(), campanaId);
            if (!i.lista()) {
                return false;
            }
            texto = "¡Buenas noticias, " + primerNombre(a) + "! Se liberó un cupo en " + campana
                    + " y te lo estamos guardando. " + i.texto() + " Apenas se confirme tu pago te llega tu entrada por aquí.";
        } else {
            if (!cupos.ocupar(campanaId, a.getId(), ahora).hayCupo()) {
                return false;
            }
            if (politicaEntrada.puedeTenerEntrada(a.getId())) {
                estados.diasDe(a.getId()).forEach(d -> tickets.emitirSiFalta(a.getId(), d));
            }
            texto = "¡Buenas noticias, " + primerNombre(a) + "! Se liberó un cupo en " + campana
                    + " y ya quedaste inscrito. Tu entrada te llega por aquí.";
        }
        enviar(PeticionEnvio.texto(a.getId(), a.getTelefonoNormalizado(), texto, OrigenEnvio.A_PEDIDO)
                .conClave("cupos:oferta:" + a.getId() + ":" + campanaId + ":" + ahora.getEpochSecond(), ahora));
        log.info("cupos.oferta campana={} asistente={} dePago={}", campanaId, a.getId(), dePago);
        return true;
    }

    // ------------------------------------------------------------------ interno

    private boolean ventanaAbierta(String telefono) {
        ChannelPolicy politica = canal.getIfAvailable();
        return politica != null && politica.ventanaAbiertaPorTelefono(telefono);
    }

    private void enviar(PeticionEnvio peticion) {
        ResultadoEnvio r = mensajeria.enviar(peticion);
        log.info("cupos.aviso estado={} motivo={}", r.estado(), r.motivo());
    }

    private static String primerNombre(Asistente a) {
        String n = a.getNombre();
        return n == null || n.isBlank() ? "" : n.strip().split("\\s+")[0];
    }
}
