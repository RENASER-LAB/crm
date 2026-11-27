package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Clock;
import java.time.Duration;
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

import com.renaser.crm.renaser_crm.shared.ports.LeccionesDe;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;

/**
 * Las lecciones en la agenda (spec 044, G5, G6): al confirmarse la inscripción, <b>una fila por lección</b> con plantilla {@code leccion:<orden>},
 * ligada al primer día del evento que no terminó. Mismo patrón que {@link AgendaBienvenida}, con su propio prefijo.
 *
 * <ul>
 *   <li><b>Una sola vez por persona</b>: si ya tiene alguna fila {@code leccion:}, no se programa otra aunque el aviso llegue dos veces.</li>
 *   <li><b>Apagado por defecto</b>: sin {@code campana.lecciones_activas}, el puerto no devuelve nada y no se programa nada.</li>
 *   <li><b>A-03, el ritmo</b>: solo la primera lección sale a su día y hora. Las siguientes salen <b>cuando la persona responde</b> la pregunta de la
 *   anterior ({@link LiberarLeccionSiguiente}); su día y hora hacen de piso del plazo: sin respuesta, {@link EnvioLeccion} recuerda la pregunta y
 *   después sigue ({@link RitmoDeLecciones}). La hora local es la zona del evento (D-12).</li>
 *   <li>Una lección cuya hora ya pasó sale ya, <b>en orden y una por vez</b> (un segundo entre una y otra).</li>
 *   <li>Un {@code PEDIDO_RESUMEN} sale {@value #HORAS_TRAS_EL_FIN} horas después del fin del último día (más sus días), <b>una vez</b> por persona;
 *   el calendario de contacto del bot lo difiere si cae fuera de horario. Un evento que ya terminó antes de inscribirse no genera nada.</li>
 * </ul>
 */
@Service
public class AgendaLecciones {

    private static final Logger log = LoggerFactory.getLogger(AgendaLecciones.class);

    static final String PREFIJO = "leccion:";
    static final int HORAS_TRAS_EL_FIN = 3;

    private final ProgramacionEscritor escritor;
    private final com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository agenda;
    private final MessagingContextSource contextos;
    private final ObjectProvider<LeccionesDe> lecciones;
    private final ZoneId zonaEvento;
    private final Clock reloj;

    public AgendaLecciones(ProgramacionEscritor escritor,
                           com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository agenda,
                           MessagingContextSource contextos, ObjectProvider<LeccionesDe> lecciones, ZoneId zonaEvento, Clock reloj) {
        this.escritor = escritor;
        this.agenda = agenda;
        this.contextos = contextos;
        this.lecciones = lecciones;
        this.zonaEvento = zonaEvento;
        this.reloj = reloj;
    }

    public static String plantilla(int orden) {
        return PREFIJO + orden;
    }

    /** La lección de una fila, o vacío si la fila es de otra cosa. */
    public static OptionalInt orden(String plantilla) {
        if (plantilla == null || !plantilla.startsWith(PREFIJO)) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(Integer.parseInt(plantilla.substring(PREFIJO.length())));
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }

    /** {@code AsistenteConfirmado}: programa las lecciones de la campaña de la persona. */
    public void alConfirmar(UUID asistenteId, List<UUID> diaEventoIds) {
        LeccionesDe fuente = lecciones.getIfAvailable();
        if (fuente == null) {
            return;
        }
        Optional<MessagingContext> contexto = contextos.loadForMessaging(asistenteId);
        if (contexto.isEmpty() || !contexto.get().mensajesAceptados()) {
            return;
        }
        UUID eventoId = contexto.get().evento().id();
        Optional<LeccionesDe.Plan> plan;
        try {
            plan = fuente.para(asistenteId, eventoId);
        } catch (RuntimeException e) {
            // Sin lecciones legibles, todo sigue como antes: no puede frenar los recordatorios ni la entrada.
            log.warn("leccion.ilegible asistenteId={} detalle={}", asistenteId, e.getMessage());
            return;
        }
        if (plan.isEmpty()) {
            return;
        }
        Instant ahora = reloj.instant();
        Optional<MessagingContext.Dia> dia = AgendaBienvenida.primerDiaVigente(contexto.get(), diaEventoIds, ahora, zonaEvento);
        if (dia.isEmpty()) {
            log.info("leccion.evento_terminado asistenteId={} - no se programa", asistenteId);
            return;
        }
        if (agenda.existsByAsistenteIdAndPlantillaStartingWith(asistenteId, PREFIJO)) {
            log.debug("leccion.ya_programada asistenteId={}", asistenteId);
            return;
        }
        Instant finDelEvento = finDelUltimoDia(contexto.get());
        for (LeccionesDe.Paso paso : plan.get().pasos()) {
            Instant deseado = "PEDIDO_RESUMEN".equals(paso.tipo())
                    ? finDelEvento.plus(Duration.ofHours(HORAS_TRAS_EL_FIN)).plus(Duration.ofDays(paso.diasDespues()))
                    : ahora.atZone(zonaEvento).toLocalDate().plusDays(paso.diasDespues()).atTime(paso.hora()).atZone(zonaEvento).toInstant();
            // Ya vencida: sale ya, con un segundo entre una y otra para conservar el orden.
            Instant ordenada = ahora.plusSeconds(paso.orden());
            escritor.programar(asistenteId, dia.get().id(), eventoId, plantilla(paso.orden()), 0,
                    deseado.isAfter(ordenada) ? deseado : ordenada, null);
        }
        log.info("leccion.programada asistenteId={} lecciones={}", asistenteId, plan.get().pasos().size());
    }

    private Instant finDelUltimoDia(MessagingContext contexto) {
        return contexto.dias().stream().filter(d -> d.fecha() != null && d.fin() != null)
                .map(d -> d.fecha().atTime(d.fin()).atZone(zonaEvento).toInstant()).max(Comparator.naturalOrder()).orElse(reloj.instant());
    }
}
