package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteEstadoCambiado;
import com.renaser.crm.renaser_crm.shared.events.DiaConfirmado;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Máquina de estados del asistente. <b>Único sitio donde cambia {@code asistente.estado}</b>:
 * {@code Asistente.aplicarEstado} es de paquete y solo se llama desde aquí.
 *
 * <p>Toda transición aplicada escribe en {@code auditoria} y publica
 * {@link AsistenteEstadoCambiado}; toda transición rechazada también se audita, con el motivo.
 * {@link Estado#BAJA} es terminal: no hay forma de salir.
 */
@Service
public class AsistenteService {

    private static final Logger log = LoggerFactory.getLogger(AsistenteService.class);
    public static final String PAGO_PENDIENTE = "PAGO_PENDIENTE";

    private final AsistenteRepository asistentes;
    private final InscripcionDiaRepository inscripciones;
    private final AuditoriaService auditoria;
    private final ApplicationEventPublisher eventos;
    private final PoliticaEntrada politica;
    private final Clock reloj;

    public AsistenteService(AsistenteRepository asistentes, InscripcionDiaRepository inscripciones,
                            AuditoriaService auditoria, ApplicationEventPublisher eventos,
                            PoliticaEntrada politica, Clock reloj) {
        this.asistentes = asistentes;
        this.inscripciones = inscripciones;
        this.auditoria = auditoria;
        this.eventos = eventos;
        this.politica = politica;
        this.reloj = reloj;
    }

    /**
     * Confirma la asistencia. Si viene {@code diaEventoId}, se asegura la inscripción a ese día
     * antes de confirmar. Publica {@link AsistenteConfirmado} para que {@code ticketing} emita los
     * tickets y P1 programe los envíos.
     */
    @Transactional
    public ResultadoTransicion confirmar(UUID asistenteId, UUID diaEventoId, String actor,
                                         String motivo) {
        Optional<Asistente> encontrado = asistentes.findById(asistenteId);
        if (encontrado.isEmpty()) {
            return noEncontrado(asistenteId, Estado.CONFIRMADO, actor);
        }
        Asistente asistente = encontrado.get();
        // Confirmar es pedir la entrada: en una inscripción de pago, solo con el pago confirmado (R0).
        if (!politica.puedeTenerEntrada(asistenteId)) {
            auditoria.registrar(actor, Acciones.TRANSICION_RECHAZADA, "ASISTENTE", asistenteId,
                    PAGO_PENDIENTE, detalle(asistente.getEstado(), Estado.CONFIRMADO, motivo));
            return ResultadoTransicion.rechazada(asistente.getEstado(), Estado.CONFIRMADO, PAGO_PENDIENTE);
        }
        boolean inscripcionNueva = false;
        if (diaEventoId != null && !asistente.getEstado().esTerminal()) {
            inscripcionNueva = asegurarInscripcion(asistenteId, diaEventoId);
        }
        ResultadoTransicion resultado = transicionar(asistente, Estado.CONFIRMADO, actor, motivo);
        if (resultado.aplicada() || inscripcionNueva) {
            eventos.publishEvent(new AsistenteConfirmado(asistenteId, diasDe(asistenteId)));
        }
        return resultado;
    }

    @Transactional
    public ResultadoTransicion cancelar(UUID asistenteId, String actor, String motivo) {
        return mover(asistenteId, Estado.CANCELADO, actor, motivo);
    }

    @Transactional
    public ResultadoTransicion marcarAsistio(UUID asistenteId, String actor, String motivo) {
        return mover(asistenteId, Estado.ASISTIO, actor, motivo);
    }

    @Transactional
    public ResultadoTransicion marcarNoShow(UUID asistenteId, String actor, String motivo) {
        return mover(asistenteId, Estado.NO_SHOW, actor, motivo);
    }

    @Transactional
    public ResultadoTransicion marcarRespondio(UUID asistenteId, String actor, String motivo) {
        return mover(asistenteId, Estado.RESPONDIO, actor, motivo);
    }

    /** Baja definitiva. La supresión por teléfono la escribe {@code consent}. */
    @Transactional
    public ResultadoTransicion darDeBaja(UUID asistenteId, String actor, String motivo) {
        return mover(asistenteId, Estado.BAJA, actor, motivo);
    }

    /** {@code EstadoEntregaActualizado} de P1: última vez que se le habló. */
    @Transactional
    public void registrarContacto(UUID asistenteId, Instant cuando) {
        asistentes.findById(asistenteId).ifPresent(a -> a.marcarContacto(cuando));
    }

    /** Flow {@code seleccion_dias}: deja la inscripción exactamente en los días elegidos. */
    @Transactional
    public void actualizarDias(UUID asistenteId, List<UUID> diasElegidos, String actor) {
        Optional<Asistente> encontrado = asistentes.findById(asistenteId);
        if (encontrado.isEmpty() || encontrado.get().getEstado().esTerminal()) {
            auditoria.registrar(actor, Acciones.ACCION_AGENTE_RECHAZADA, "ASISTENTE", asistenteId,
                    "ASISTENTE_INVALIDO", "flow=seleccion_dias");
            return;
        }
        List<InscripcionDia> actuales = inscripciones.findByAsistenteId(asistenteId);
        List<UUID> aBorrar = actuales.stream()
                .map(InscripcionDia::getDiaEventoId)
                .filter(dia -> !diasElegidos.contains(dia))
                .toList();
        if (!aBorrar.isEmpty()) {
            inscripciones.deleteByAsistenteIdAndDiaEventoIdIn(asistenteId, aBorrar);
        }
        for (UUID dia : diasElegidos) {
            asegurarInscripcion(asistenteId, dia);
        }
        encontrado.get().registrarCambioInscripcion(reloj.instant());
        auditoria.registrar(actor, Acciones.DIAS_ACTUALIZADOS, "ASISTENTE", asistenteId, null,
                "dias=" + diasElegidos);
    }

    /**
     * «Confirmo» en la entrada de un día (specs/021): marca solo ese día, sin tocar el estado de la inscripción
     * ni los demás días. Lo pide quien está inscrito (no cancelado ni de baja) y puede tener entrada (R0); el día
     * tiene que ser uno de los suyos. Confirmar dos veces no hace nada más. Publica {@link DiaConfirmado} para que
     * la agenda le recuerde ese día.
     *
     * @return true si el día quedó confirmado (ahora o antes)
     */
    @Transactional
    public boolean confirmarDia(UUID asistenteId, UUID diaEventoId, String actor) {
        Optional<Asistente> encontrado = asistentes.findById(asistenteId);
        boolean inscrito = encontrado.map(a -> a.getEstado() == Estado.REGISTRADO || a.getEstado() == Estado.CONFIRMADO)
                .orElse(false);
        Optional<InscripcionDia> delDia = inscripciones.findByAsistenteIdAndDiaEventoId(asistenteId, diaEventoId);
        if (!inscrito || delDia.isEmpty() || !politica.puedeTenerEntrada(asistenteId)) {
            auditoria.registrar(actor, Acciones.TRANSICION_RECHAZADA, "ASISTENTE", asistenteId,
                    "DIA_NO_CONFIRMABLE", "dia=" + diaEventoId);
            return false;
        }
        if (delDia.get().getConfirmadoEn() == null) {
            delDia.get().confirmar(reloj.instant());
            auditoria.registrar(actor, Acciones.DIA_CONFIRMADO, "ASISTENTE", asistenteId, null, "dia=" + diaEventoId);
            eventos.publishEvent(new DiaConfirmado(asistenteId, diaEventoId));
        }
        return true;
    }

    /** @return true si la inscripción no existía y se creó. */
    @Transactional
    public boolean asegurarInscripcion(UUID asistenteId, UUID diaEventoId) {
        if (inscripciones.existsByAsistenteIdAndDiaEventoId(asistenteId, diaEventoId)) {
            return false;
        }
        inscripciones.save(new InscripcionDia(asistenteId, diaEventoId, reloj.instant()));
        return true;
    }

    @Transactional(readOnly = true)
    public List<UUID> diasDe(UUID asistenteId) {
        return inscripciones.findByAsistenteId(asistenteId).stream()
                .map(InscripcionDia::getDiaEventoId)
                .toList();
    }

    private ResultadoTransicion mover(UUID asistenteId, Estado destino, String actor,
                                      String motivo) {
        return asistentes.findById(asistenteId)
                .map(a -> transicionar(a, destino, actor, motivo))
                .orElseGet(() -> noEncontrado(asistenteId, destino, actor));
    }

    private ResultadoTransicion transicionar(Asistente asistente, Estado destino, String actor,
                                             String motivo) {
        Estado desde = asistente.getEstado();
        if (!desde.puedeIrA(destino)) {
            String rechazo = desde.esTerminal()
                    ? "ESTADO_TERMINAL_BAJA"
                    : "TRANSICION_INVALIDA_" + desde + "_A_" + destino;
            auditoria.registrar(actor, Acciones.TRANSICION_RECHAZADA, "ASISTENTE",
                    asistente.getId(), rechazo, detalle(desde, destino, motivo));
            log.debug("Transición rechazada {}→{} para {}: {}", desde, destino, asistente.getId(),
                    rechazo);
            return ResultadoTransicion.rechazada(desde, destino, rechazo);
        }
        asistente.aplicarEstado(destino, reloj.instant());
        auditoria.registrar(actor, Acciones.TRANSICION, "ASISTENTE", asistente.getId(), motivo,
                detalle(desde, destino, motivo));
        eventos.publishEvent(new AsistenteEstadoCambiado(asistente.getId(), desde, destino));
        return ResultadoTransicion.aplicada(desde, destino);
    }

    private ResultadoTransicion noEncontrado(UUID asistenteId, Estado destino, String actor) {
        auditoria.registrar(actor, Acciones.TRANSICION_RECHAZADA, "ASISTENTE", asistenteId,
                "ASISTENTE_INEXISTENTE", "destino=" + destino);
        return ResultadoTransicion.rechazada(null, destino, "ASISTENTE_INEXISTENTE");
    }

    private String detalle(Estado desde, Estado hacia, String motivo) {
        List<String> partes = new ArrayList<>();
        partes.add("\"de\":\"" + desde + "\"");
        partes.add("\"a\":\"" + hacia + "\"");
        if (motivo != null && !motivo.isBlank()) {
            partes.add("\"motivo\":\"" + motivo.replace("\"", "'") + "\"");
        }
        return "{" + String.join(",", partes) + "}";
    }
}
