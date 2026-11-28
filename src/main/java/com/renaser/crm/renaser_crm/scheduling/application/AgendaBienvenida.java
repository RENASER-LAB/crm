package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;
import com.renaser.crm.renaser_crm.shared.ports.BienvenidaDe;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;

/**
 * La bienvenida en la agenda (specs/019): una fila por paso, con plantilla {@code bienvenida:<n>}, ligada al primer
 * día del evento que todavía no terminó.
 *
 * <p><b>Cuándo sale</b>, según lo que eligió el equipo:
 * <ul>
 *   <li>{@code ANTES_DE_LA_ENTRADA}: al confirmarse, en el momento, un segundo entre paso y paso para que salgan en
 *       orden. La entrada sale después, a su hora de siempre (−{@code qr_min} del inicio).</li>
 *   <li>{@code DESPUES_DE_LA_ENTRADA}: un minuto tras otro después de la entrada del primer día. Si la entrada ya
 *       salió o sale ahora (inscripción por chat, envío tardío), la bienvenida sale enseguida detrás.</li>
 * </ul>
 *
 * <p><b>Una sola vez por persona</b>: si ya tiene alguna fila de bienvenida, no se programa otra, aunque se confirme
 * otra vez, llegue un aviso de pago repetido o tenga entradas para varios días. La clave única de la agenda cubre la
 * carrera de dos eventos a la vez. <b>Nada si el evento ya terminó</b>, como los recordatorios (spec 017).
 */
@Service
public class AgendaBienvenida {

    private static final Logger log = LoggerFactory.getLogger(AgendaBienvenida.class);

    static final String PREFIJO = "bienvenida:";

    private final ProgramacionEscritor escritor;
    private final EnvioProgramadoRepository agenda;
    private final MessagingContextSource contextos;
    private final EventConfigSource eventos;
    private final ObjectProvider<BienvenidaDe> bienvenidas;
    private final ZoneId zonaEvento;
    private final Clock reloj;

    public AgendaBienvenida(ProgramacionEscritor escritor, EnvioProgramadoRepository agenda,
                            MessagingContextSource contextos, EventConfigSource eventos,
                            ObjectProvider<BienvenidaDe> bienvenidas, ZoneId zonaEvento, Clock reloj) {
        this.escritor = escritor;
        this.agenda = agenda;
        this.contextos = contextos;
        this.eventos = eventos;
        this.bienvenidas = bienvenidas;
        this.zonaEvento = zonaEvento;
        this.reloj = reloj;
    }

    /** La plantilla lógica de la fila del paso {@code posicion}. */
    public static String plantilla(int posicion) {
        return PREFIJO + posicion;
    }

    /** El paso de una fila de bienvenida, o vacío si la fila es de otra cosa. */
    public static OptionalInt posicion(String plantilla) {
        if (plantilla == null || !plantilla.startsWith(PREFIJO)) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(Integer.parseInt(plantilla.substring(PREFIJO.length())));
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }

    /** {@code AsistenteConfirmado}: la bienvenida que va antes de la entrada sale ya. */
    public void alConfirmar(UUID asistenteId, List<UUID> diaEventoIds) {
        Optional<Programable> p = programable(asistenteId, diaEventoIds, true);
        if (p.isEmpty()) {
            return;
        }
        Instant ahora = reloj.instant();
        for (BienvenidaDe.Paso paso : p.get().plan().pasos()) {
            escritor.programar(asistenteId, p.get().dia().id(), p.get().eventoId(), plantilla(paso.posicion()), 0,
                    ahora.plusSeconds(paso.posicion() - 1L), null);
        }
        log.info("bienvenida.programada asistenteId={} orden=ANTES pasos={}", asistenteId,
                p.get().plan().pasos().size());
    }

    /** {@code TicketEmitido}: la bienvenida que va después de la entrada sale detrás de ella. */
    public void alEmitirEntrada(UUID asistenteId, UUID diaEventoId) {
        Optional<Programable> p = programable(asistenteId, diaEventoId == null ? List.of() : List.of(diaEventoId),
                false);
        if (p.isEmpty()) {
            return;
        }
        EventConfig config = cargarConfig(p.get().slug());
        if (config == null) {
            return;
        }
        MessagingContext.Dia dia = p.get().dia();
        // Detrás de la entrada que de verdad se programó (la víspera, specs/021), no de una hora supuesta.
        int desfase = -config.qrMin();
        Instant entrada = inicio(dia).minusSeconds(config.qrMin() * 60L);
        Optional<EnvioProgramadoEntity> programada = entradaProgramada(asistenteId, dia, config);
        if (programada.isPresent()) {
            desfase = programada.get().getOffsetMin();
            entrada = programada.get().getSendAt();
        }
        Instant ahora = reloj.instant();
        for (BienvenidaDe.Paso paso : p.get().plan().pasos()) {
            int n = paso.posicion();
            // Ya vencida (entrada a pedido o tardía): sale ya, con un segundo entre pasos para conservar el orden.
            Instant deseado = entrada.plusSeconds(60L * n);
            Instant sendAt = deseado.isAfter(ahora) ? deseado : ahora.plusSeconds(n);
            escritor.programar(asistenteId, dia.id(), p.get().eventoId(), plantilla(n), n + desfase, sendAt, null);
        }
        log.info("bienvenida.programada asistenteId={} orden=DESPUES pasos={}", asistenteId,
                p.get().plan().pasos().size());
    }

    /** La fila de la entrada de ese día, la más reciente que no se canceló; vacía si todavía no se programó. */
    private Optional<EnvioProgramadoEntity> entradaProgramada(UUID asistenteId, MessagingContext.Dia dia,
                                                              EventConfig config) {
        return agenda.findByAsistenteIdOrderBySendAtAsc(asistenteId).stream()
                .filter(f -> dia.id().equals(f.getDiaEventoId()) && config.plantillas().qr().equals(f.getPlantilla()))
                .filter(f -> f.getEstado() != EstadoEnvio.CANCELADO)
                .reduce((primera, ultima) -> ultima);
    }

    private Optional<Programable> programable(UUID asistenteId, List<UUID> diaEventoIds, boolean antes) {
        BienvenidaDe fuente = bienvenidas.getIfAvailable();
        if (fuente == null) {
            return Optional.empty();
        }
        Optional<MessagingContext> contexto = contextos.loadForMessaging(asistenteId);
        if (contexto.isEmpty() || !contexto.get().mensajesAceptados()) {
            return Optional.empty();
        }
        UUID eventoId = contexto.get().evento().id();
        Optional<BienvenidaDe.Plan> plan;
        try {
            plan = fuente.para(asistenteId, eventoId);
        } catch (RuntimeException e) {
            // Sin bienvenida legible, todo sigue como antes: no puede frenar los recordatorios ni la entrada.
            log.warn("bienvenida.ilegible asistenteId={} detalle={}", asistenteId, e.getMessage());
            return Optional.empty();
        }
        if (plan.isEmpty() || plan.get().antesDeLaEntrada() != antes) {
            return Optional.empty();
        }
        Optional<MessagingContext.Dia> dia = primerDiaVigente(contexto.get(), diaEventoIds);
        if (dia.isEmpty()) {
            log.info("bienvenida.evento_terminado asistenteId={} - no se programa", asistenteId);
            return Optional.empty();
        }
        if (agenda.existsByAsistenteIdAndPlantillaStartingWith(asistenteId, PREFIJO)) {
            log.debug("bienvenida.ya_programada asistenteId={}", asistenteId);
            return Optional.empty();
        }
        return Optional.of(new Programable(plan.get(), dia.get(), eventoId, contexto.get().evento().slug()));
    }

    /** De los días dados (o, sin días, de todos los del evento), el primero que todavía no terminó. */
    private Optional<MessagingContext.Dia> primerDiaVigente(MessagingContext contexto, List<UUID> diaEventoIds) {
        return primerDiaVigente(contexto, diaEventoIds, reloj.instant(), zonaEvento);
    }

    /** Lo mismo, sin estado: lo comparten la bienvenida y las lecciones (spec 044) para decidir si el evento ya terminó. */
    static Optional<MessagingContext.Dia> primerDiaVigente(MessagingContext contexto, List<UUID> diaEventoIds, Instant ahora,
                                                           ZoneId zona) {
        if (contexto.dias() == null) {
            return Optional.empty();
        }
        return contexto.dias().stream()
                .filter(d -> diaEventoIds == null || diaEventoIds.isEmpty() || diaEventoIds.contains(d.id()))
                .filter(d -> d.fecha() != null && d.inicio() != null && d.fin() != null)
                .filter(d -> d.fecha().atTime(d.fin()).atZone(zona).toInstant().isAfter(ahora))
                .min(Comparator.comparing(d -> d.fecha().atTime(d.inicio()).atZone(zona).toInstant()));
    }

    private Instant inicio(MessagingContext.Dia dia) {
        return dia.fecha().atTime(dia.inicio()).atZone(zonaEvento).toInstant();
    }

    private EventConfig cargarConfig(String slug) {
        try {
            return eventos.load(slug);
        } catch (RuntimeException e) {
            log.warn("bienvenida.config_evento_ilegible slug={} detalle={}", slug, e.getMessage());
            return null;
        }
    }

    private record Programable(BienvenidaDe.Plan plan, MessagingContext.Dia dia, UUID eventoId, String slug) {
    }
}
