package com.renaser.crm.renaser_crm.scheduling.application;

import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;
import com.renaser.crm.renaser_crm.shared.events.HorarioDeDiaCambiado;
import com.renaser.crm.renaser_crm.shared.events.PlantillasDeEventoCambiadas;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.ModalidadDeInscripcion;
import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;

/**
 * Traduce los eventos de P2 en filas de agenda.
 *
 * <p><b>Ningún offset está en el código.</b> 120, 60, 30, 15 y 60 salen de
 * {@code EventConfigSource}, que los lee del vault. En la demo esos mismos campos valen 4, 3,
 * 2 y 1 minutos y el mismo código reproduce el ciclo completo en menos de diez.
 *
 * <p>Convención de {@code offsetMin}: negativo = antes del inicio del día, positivo = después
 * del fin, 0 = inmediato. Así el «recordatorio más lejano» es simplemente el más negativo.
 */
@Service
public class AgendaService {

    private static final Logger log = LoggerFactory.getLogger(AgendaService.class);

    /** Las horas de contacto de la víspera en que puede salir la entrada de un día (specs/021). */
    static final LocalTime VISPERA_DESDE = LocalTime.of(8, 0);
    static final LocalTime VISPERA_HASTA = LocalTime.of(19, 0);

    private final ProgramacionEscritor escritor;
    private final EnvioProgramadoRepository agenda;
    private final MessagingContextSource contextos;
    private final EventConfigSource eventos;
    private final SchedulingProperties propiedades;
    private final ZoneId zonaEvento;
    private final Clock reloj;
    private final PagosConfirmados pagos;
    private final ModalidadDeInscripcion modalidad;

    public AgendaService(ProgramacionEscritor escritor,
                         EnvioProgramadoRepository agenda,
                         MessagingContextSource contextos,
                         EventConfigSource eventos,
                         SchedulingProperties propiedades,
                         ZoneId zonaEvento,
                         Clock reloj,
                         PagosConfirmados pagos,
                         ModalidadDeInscripcion modalidad) {
        this.modalidad = modalidad;
        this.pagos = pagos;
        this.escritor = escritor;
        this.agenda = agenda;
        this.contextos = contextos;
        this.eventos = eventos;
        this.propiedades = propiedades;
        this.zonaEvento = zonaEvento;
        this.reloj = reloj;
    }

    /** {@code AsistenteRegistrado} → confirmación inmediata. */
    public void programarConfirmacion(UUID asistenteId) {
        configuracionDe(asistenteId).ifPresent(par -> escritor.programarYa(
                asistenteId, null, par.contexto().evento().id(),
                par.config().plantillas().confirmacion(), 0, null));
    }

    /**
     * {@code AsistenteConfirmado} → por cada día aplicable: recordatorios, ubicación y encuesta.
     *
     * <p>La ubicación va «con el último recordatorio» ({@code docs/P1-canal-y-agenda.md}), es
     * decir con el último elemento de {@code recordatorios_min}, el más cercano al evento.
     */
    public void programarParaDias(UUID asistenteId, List<UUID> diaEventoIds) {
        Optional<ConfigYContexto> par = configuracionDe(asistenteId);
        if (par.isEmpty() || diaEventoIds == null) {
            return;
        }
        EventConfig config = par.get().config();
        UUID eventoId = par.get().contexto().evento().id();
        ZoneId zona = zonaEvento;

        for (UUID diaEventoId : diaEventoIds) {
            MessagingContext.Dia dia = diaDe(par.get().contexto(), diaEventoId);
            if (dia == null) {
                log.warn("schedule.dia_desconocido asistenteId={} diaEventoId={}", asistenteId, diaEventoId);
                continue;
            }
            Instant inicio = dia.fecha().atTime(dia.inicio()).atZone(zona).toInstant();
            Instant fin = dia.fecha().atTime(dia.fin()).atZone(zona).toInstant();
            if (yaTermino(fin)) {
                // Confirmó en un mensaje viejo: ese día ya fue. Nada que recordar, ni dónde es, ni encuesta.
                log.info("schedule.dia_terminado asistenteId={} diaEventoId={} - no se programa nada", asistenteId,
                        diaEventoId);
                continue;
            }

            List<Integer> recordatorios = config.recordatoriosMin();
            // Ya empezó: un «falta poco» o «es mañana» llega tarde y confunde. La ubicación sí sirve, sale ya.
            if (yaEmpezo(inicio)) {
                log.info("schedule.dia_en_curso asistenteId={} diaEventoId={} - sin recordatorios", asistenteId,
                        diaEventoId);
            } else {
                for (Integer minutos : recordatorios) {
                    escritor.programar(asistenteId, diaEventoId, eventoId,
                            config.plantillas().recordatorio(), -minutos,
                            inicio.minusSeconds(minutos * 60L), null);
                }
            }
            if (!recordatorios.isEmpty()) {
                int ultimo = recordatorios.get(recordatorios.size() - 1);
                escritor.programar(asistenteId, diaEventoId, eventoId,
                        config.plantillas().ubicacion(), -ultimo,
                        inicio.minusSeconds(ultimo * 60L), null);
            }
            escritor.programar(asistenteId, diaEventoId, eventoId,
                    config.plantillas().encuesta(), config.encuestaPostMin(),
                    fin.plusSeconds(config.encuestaPostMin() * 60L), null);
        }
    }

    /**
     * {@code TicketEmitido} con el evento en «recordar sin confirmar» (V44) → recordatorios, ubicación y
     * encuesta de ese día, aunque la persona no haya confirmado. Tener entrada es la condición: quien debe un
     * pago no la tiene (R0) y no recibe nada. Lo ya vencido se omite, no se manda tarde. Si después confirma,
     * {@link #programarParaDias} no duplica: la agenda no admite dos filas iguales.
     */
    public void programarConEntrada(UUID asistenteId, UUID diaEventoId) {
        Optional<ConfigYContexto> par = configuracionDe(asistenteId);
        if (par.isEmpty() || !par.get().config().recordarSinConfirmar()) {
            return;
        }
        EventConfig config = par.get().config();
        UUID eventoId = par.get().contexto().evento().id();
        MessagingContext.Dia dia = diaDe(par.get().contexto(), diaEventoId);
        if (dia == null) {
            log.warn("schedule.dia_desconocido asistenteId={} diaEventoId={} origen=entrada", asistenteId, diaEventoId);
            return;
        }
        Instant inicio = dia.fecha().atTime(dia.inicio()).atZone(zonaEvento).toInstant();
        Instant fin = dia.fecha().atTime(dia.fin()).atZone(zonaEvento).toInstant();
        if (yaTermino(fin)) {
            return;
        }
        List<Integer> recordatorios = config.recordatoriosMin();
        for (Integer minutos : recordatorios) {
            escritor.programarSiNoVencio(asistenteId, diaEventoId, eventoId, config.plantillas().recordatorio(),
                    -minutos, inicio.minusSeconds(minutos * 60L));
        }
        if (!recordatorios.isEmpty()) {
            int ultimo = recordatorios.get(recordatorios.size() - 1);
            escritor.programarSiNoVencio(asistenteId, diaEventoId, eventoId, config.plantillas().ubicacion(),
                    -ultimo, inicio.minusSeconds(ultimo * 60L));
        }
        escritor.programarSiNoVencio(asistenteId, diaEventoId, eventoId, config.plantillas().encuesta(),
                config.encuestaPostMin(), fin.plusSeconds(config.encuestaPostMin() * 60L));
    }

    /**
     * {@code TicketEmitido} → la entrada a −{@code qr_min} del inicio de ese día.
     *
     * <p><b>Reemisión.</b> Si ese día ya tenía una entrada programada, el ticket es un reemplazo
     * (la persona la pidió otra vez, o la consola la reenvió): la anterior pendiente se cancela
     * —su ticket ya no abre la puerta— y la nueva sale ahora, no a −{@code qr_min}.
     */
    public void programarQr(UUID asistenteId, UUID diaEventoId, UUID ticketId) {
        programarQr(asistenteId, diaEventoId, ticketId, false);
    }

    /** @param entregarYa la persona la pidió ahora: sale en el momento, como respuesta. */
    public void programarQr(UUID asistenteId, UUID diaEventoId, UUID ticketId, boolean entregarYa) {
        Optional<ConfigYContexto> par = configuracionDe(asistenteId);
        if (par.isEmpty()) {
            return;
        }
        if (modalidad.esVirtual(asistenteId, par.get().contexto().evento().id())) {
            // Una campaña virtual no tiene puerta: ni entrada con QR ni reemisión (spec 047, B4).
            log.info("schedule.qr_campana_virtual asistenteId={} diaEventoId={}", asistenteId, diaEventoId);
            return;
        }
        EventConfig config = par.get().config();
        MessagingContext.Dia dia = diaDe(par.get().contexto(), diaEventoId);
        if (dia == null) {
            log.warn("schedule.dia_desconocido asistenteId={} diaEventoId={} plantilla=qr",
                    asistenteId, diaEventoId);
            return;
        }
        if (yaTermino(dia.fecha().atTime(dia.fin()).atZone(zonaEvento).toInstant())) {
            // La entrada de un día que ya terminó no abre ninguna puerta: no se manda.
            log.info("schedule.qr_dia_terminado asistenteId={} diaEventoId={}", asistenteId, diaEventoId);
            return;
        }
        String plantilla = config.plantillas().qr();
        if (!entregarYa) {
            // Volver a anunciar el mismo ticket (ACEPTO tras haber pagado «sin mensajes», specs/021 D4): si su entrega
            // pagada ya salió, no se reprograma la de la víspera; si sigue pendiente, la manda la agenda normal.
            if (agenda.existsByAsistenteIdAndDiaEventoIdAndPlantillaAndTicketIdAndEstado(asistenteId, diaEventoId,
                    plantilla, ticketId, EstadoEnvio.ENVIADO)) {
                log.info("schedule.qr_ya_entregada asistenteId={} diaEventoId={}", asistenteId, diaEventoId);
                return;
            }
            Instant inicioDia = dia.fecha().atTime(dia.inicio()).atZone(zonaEvento).toInstant();
            Instant cuandoSale = momentoDeLaEntrada(inicioDia, config.qrMin());
            int offset = (int) -Duration.between(cuandoSale, inicioDia).toMinutes();
            int canceladas = agenda.cancelarEntregaPendienteDelTicket(asistenteId, diaEventoId, plantilla, ticketId,
                    offset);
            // Con el mismo desfase la fila no puede repetirse: la pendiente pasa a la hora de la agenda normal.
            int movidas = agenda.reprogramarEntregaPendienteDelTicket(asistenteId, diaEventoId, plantilla, ticketId,
                    offset, cuandoSale);
            if (canceladas + movidas > 0) {
                log.info("schedule.entrega_pagada_reemplazada asistenteId={} diaEventoId={} canceladas={} movidas={}",
                        asistenteId, diaEventoId, canceladas, movidas);
            }
            if (movidas > 0) {
                return;
            }
        }
        boolean reemision = agenda.existsByAsistenteIdAndDiaEventoIdAndPlantillaAndTicketIdNot(asistenteId,
                diaEventoId, plantilla, ticketId);
        if (reemision) {
            int cancelados = agenda.cancelarQrDeOtrosTickets(asistenteId, diaEventoId, plantilla, ticketId);
            log.info("schedule.qr_reemitido asistenteId={} diaEventoId={} pendientesCancelados={}",
                    asistenteId, diaEventoId, cancelados);
        }
        UUID eventoId = par.get().contexto().evento().id();
        if (reemision || entregarYa) {
            // Una reemisión la pidió alguien (la persona por WhatsApp, o la consola por ella).
            escritor.programarAPedido(asistenteId, diaEventoId, eventoId, plantilla, -config.qrMin(), ticketId);
            return;
        }
        Instant inicio = dia.fecha().atTime(dia.inicio()).atZone(zonaEvento).toInstant();
        Instant cuando = momentoDeLaEntrada(inicio, config.qrMin());
        // El desfase real (no -qr_min): la bienvenida y el cambio de hora de un día se anclan a él.
        long minutos = Duration.between(cuando, inicio).toMinutes();
        escritor.programar(asistenteId, diaEventoId, eventoId, plantilla, (int) -minutos, cuando, ticketId);
    }

    /**
     * {@code TicketEmitido} de quien eligió «sin recibir mensajes» y <b>ya pagó</b> (specs/021, D4): la entrada que
     * compró le llega igual, una vez por cada día que no ha pasado y que tiene ticket. Es lo único: ni recordatorios,
     * ni ubicación, ni encuesta, ni bienvenida, ni la pregunta «¿vienes?». Sale en cuanto el pago se confirma (el
     * calendario de contacto del bot la retiene si es de noche) y con el origen
     * {@link com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio#ENTREGA_PAGADA}, que es la excepción del gate.
     *
     * <p>Idempotente: el pago repetido no emite otro ticket y la agenda no admite dos filas del mismo ticket.
     * Quien se inscribió sin pagar (o un evento gratuito) no entra aquí: sin pago confirmado no se programa nada.
     *
     * @return {@code true} si quedó programada
     */
    public boolean programarEntregaPagada(UUID asistenteId, UUID diaEventoId, UUID ticketId) {
        Optional<MessagingContext> contexto = contextos.loadForMessaging(asistenteId);
        if (contexto.isEmpty() || contexto.get().mensajesAceptados() || !pagos.tienePagoConfirmado(asistenteId)) {
            return false;
        }
        if (modalidad.esVirtual(asistenteId, contexto.get().evento().id())) {
            log.info("schedule.entrega_pagada_campana_virtual asistenteId={} diaEventoId={}", asistenteId, diaEventoId);
            return false; // sin puerta no hay entrada que entregar (spec 047, B4)
        }
        EventConfig config = cargarConfig(contexto.get().evento().slug());
        MessagingContext.Dia dia = diaDe(contexto.get(), diaEventoId);
        if (config == null || dia == null) {
            return false;
        }
        if (yaTermino(dia.fecha().atTime(dia.fin()).atZone(zonaEvento).toInstant())) {
            log.info("schedule.entrega_pagada_dia_terminado asistenteId={} diaEventoId={}", asistenteId, diaEventoId);
            return false;
        }
        boolean nueva = escritor.programarYa(asistenteId, diaEventoId, contexto.get().evento().id(),
                config.plantillas().qr(), -config.qrMin(), ticketId).isPresent();
        log.info("schedule.entrega_pagada asistenteId={} diaEventoId={} nueva={}", asistenteId, diaEventoId, nueva);
        return nueva;
    }

    /**
     * Cuándo sale sola la entrada de un día (specs/021): <b>la víspera</b>, 24 h antes del inicio de ese día pero a una
     * hora de contacto (entre las 08:00 y las 19:00 de la víspera), que es lo que le promete el bot a quien se inscribe.
     * Quien se inscribe cuando esa hora ya pasó la recibe como antes: a -{@code qr_min} del inicio (o ya, si eso
     * también pasó). Un evento que configura {@code qr_min} de un día o más conserva su hora.
     */
    Instant momentoDeLaEntrada(Instant inicio, int qrMin) {
        Instant tardio = inicio.minusSeconds(qrMin * 60L);
        ZonedDateTime visperaExacta = inicio.minus(Duration.ofHours(24)).atZone(zonaEvento);
        LocalTime hora = visperaExacta.toLocalTime();
        LocalTime deContacto = hora.isBefore(VISPERA_DESDE) ? VISPERA_DESDE
                : hora.isAfter(VISPERA_HASTA) ? VISPERA_HASTA : hora;
        Instant vispera = visperaExacta.toLocalDate().atTime(deContacto).atZone(zonaEvento).toInstant();
        Instant candidato = vispera.isBefore(tardio) ? vispera : tardio;
        return reloj.instant().isBefore(candidato) ? candidato : tardio;
    }

    /**
     * La hora de un día cambió: lo pendiente se mueve con ella, con el mismo desfase. La encuesta
     * cuenta desde el fin; todo lo demás, desde el inicio. Lo que ya debió salir, sale ahora.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int moverDia(HorarioDeDiaCambiado cambio) {
        String encuesta;
        try {
            encuesta = eventos.load(cambio.eventoSlug()).plantillas().encuesta();
        } catch (RuntimeException e) {
            encuesta = PlantillasEvento.porDefecto().encuesta();
        }
        Instant ahora = Instant.now();
        List<EnvioProgramadoEntity> pendientes = agenda.pendientesDelDia(cambio.diaEventoId());
        for (EnvioProgramadoEntity fila : pendientes) {
            if (AgendaBienvenida.posicion(fila.getPlantilla()).isPresent() && fila.getOffsetMin() == 0) {
                // La bienvenida «antes de la entrada» sale al confirmarse, no a una hora del día: no se mueve.
                continue;
            }
            Instant base = fila.getPlantilla().equals(encuesta) ? cambio.fin() : cambio.inicio();
            Instant nuevo = base.plusSeconds(fila.getOffsetMin() * 60L);
            fila.moverA(nuevo.isBefore(ahora) ? ahora : nuevo);
        }
        log.info("schedule.dia_movido diaEventoId={} pendientesMovidos={}", cambio.diaEventoId(), pendientes.size());
        return pendientes.size();
    }

    /**
     * Otra plantilla para algún paso del evento: lo pendiente con la de antes pasa a la nueva, o el
     * ejecutor no reconocería el paso al despertar.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int renombrarPlantillas(PlantillasDeEventoCambiadas cambio) {
        int total = 0;
        for (Map.Entry<String, String> r : cambio.renombres().entrySet()) {
            total += agenda.renombrarPendientes(cambio.eventoId(), r.getKey(), r.getValue());
        }
        log.info("schedule.plantillas_renombradas eventoId={} pendientes={}", cambio.eventoId(), total);
        return total;
    }

    /**
     * {@code AsistenteEstadoCambiado} a {@code CANCELADO}/{@code BAJA} → todo lo pendiente pasa
     * a {@code CANCELADO}. Idempotente por construcción: el {@code UPDATE} filtra por estado,
     * así que repetirlo no cambia nada y nunca toca lo ya enviado.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int cancelarPendientes(UUID asistenteId, String motivo) {
        int cancelados = agenda.cancelarPendientesDe(asistenteId, motivo);
        if (cancelados > 0) {
            log.info("schedule.cancelled asistenteId={} cantidad={} motivo={}",
                    asistenteId, cancelados, motivo);
        }
        return cancelados;
    }

    /** Los días que la persona quitó de su inscripción dejan de recordarse. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int cancelarDeDias(UUID asistenteId, List<UUID> dias, String motivo) {
        return dias.isEmpty() ? 0 : agenda.cancelarPendientesDeDias(asistenteId, dias, motivo);
    }

    /**
     * El día por su id, tomado del contexto de P2 y no del vault.
     *
     * <p>El vault no declara ids: los asigna la base al sembrar {@code dia_evento}. Pedirle al
     * lector del vault que los resuelva lo obligaría a consultar la base y a cachear ids que se
     * quedan viejos. {@code MessagingContextSource} ya los trae, con sus horas, desde el dominio.
     */
    private static MessagingContext.Dia diaDe(MessagingContext contexto, UUID diaEventoId) {
        if (contexto.dias() == null || diaEventoId == null) {
            return null;
        }
        return contexto.dias().stream()
                .filter(d -> diaEventoId.equals(d.id()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Contexto de la persona y configuración de su evento. Ambos vienen de puertos de P2:
     * P1 no consulta ni una tabla de dominio.
     */
    private boolean yaTermino(Instant fin) {
        return !fin.isAfter(reloj.instant());
    }

    private boolean yaEmpezo(Instant inicio) {
        return !inicio.isAfter(reloj.instant());
    }

    private Optional<ConfigYContexto> configuracionDe(UUID asistenteId) {
        Optional<MessagingContext> contexto = contextos.loadForMessaging(asistenteId);
        if (contexto.isEmpty()) {
            // En dev, demo y test manda el registro en memoria de devsupport/ (es @Primary), y
            // sólo conoce a quien haya pasado por el harness: alguien dado de alta por el intake
            // real no está ahí. Fuera de esos perfiles significa que esa persona no existe en el
            // dominio, o que no tiene teléfono con el que escribirle.
            log.warn("schedule.sin_contexto asistenteId={} - no se programa nada para esa persona",
                    asistenteId);
            return Optional.empty();
        }
        if (!contexto.get().mensajesAceptados()) {
            // Se inscribió «sin recibir mensajes» (specs/021): nada proactivo, ni recordatorios ni entrada.
            log.info("schedule.sin_mensajes asistenteId={} - no se programa nada", asistenteId);
            return Optional.empty();
        }
        String slug = contexto.get().evento().slug();
        EventConfig config = cargarConfig(slug);
        if (config == null) {
            log.warn("schedule.sin_config_evento asistenteId={} slug={}", asistenteId, slug);
            return Optional.empty();
        }
        return Optional.of(new ConfigYContexto(config, contexto.get()));
    }

    /**
     * El lector del vault de P2 lanza si la nota no existe o esta mal formada. Aqui eso no puede
     * tumbar la programacion de las demas personas: se traduce a "no hay configuracion".
     */
    private EventConfig cargarConfig(String slug) {
        try {
            return eventos.load(slug);
        } catch (RuntimeException e) {
            log.warn("schedule.config_evento_ilegible slug={} detalle={}", slug, e.getMessage());
            return null;
        }
    }

    private record ConfigYContexto(EventConfig config, MessagingContext contexto) {
    }
}
