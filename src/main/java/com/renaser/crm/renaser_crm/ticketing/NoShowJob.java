package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.InscripcionDia;
import com.renaser.crm.renaser_crm.attendee.InscripcionDiaRepository;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Al cierre de cada día, quien seguía {@code CONFIRMADO} y no escaneó pasa a {@code NO_SHOW}.
 *
 * <p>Idempotente: {@code NO_SHOW} ya no admite la transición otra vez, así que volver a pasar no
 * cambia nada. Mira los últimos 7 días por si el proceso estuvo caído.
 */
@Component
public class NoShowJob {

    private static final Logger log = LoggerFactory.getLogger(NoShowJob.class);
    private static final String ACTOR = "job-noshow";
    private static final int DIAS_ATRAS = 7;

    private final DiaEventoRepository dias;
    private final EventoRepository eventos;
    private final InscripcionDiaRepository inscripciones;
    private final AsistenteRepository asistentes;
    private final EscaneoRepository escaneos;
    private final AsistenteService asistenteService;
    private final Clock reloj;
    private final ZoneId zonaPorDefecto;

    public NoShowJob(DiaEventoRepository dias, EventoRepository eventos,
                     InscripcionDiaRepository inscripciones, AsistenteRepository asistentes,
                     EscaneoRepository escaneos, AsistenteService asistenteService, Clock reloj,
                     ZoneId zonaPorDefecto) {
        this.dias = dias;
        this.eventos = eventos;
        this.inscripciones = inscripciones;
        this.asistentes = asistentes;
        this.escaneos = escaneos;
        this.asistenteService = asistenteService;
        this.reloj = reloj;
        this.zonaPorDefecto = zonaPorDefecto;
    }

    @Scheduled(cron = "${renaser.noshow.cron:-}")
    public void marcarNoShows() {
        int marcados = ejecutar();
        if (marcados > 0) {
            log.info("Job NO_SHOW: {} asistentes marcados", marcados);
        }
    }

    /** Separado del {@code @Scheduled} para poder invocarlo desde los tests. */
    public int ejecutar() {
        Instant ahora = reloj.instant();
        LocalDate hoy = LocalDate.ofInstant(ahora, zonaPorDefecto);
        List<DiaEvento> candidatos = dias.findByFechaBetween(hoy.minusDays(DIAS_ATRAS), hoy);
        int marcados = 0;
        for (DiaEvento dia : candidatos) {
            ZoneId zona = eventos.findById(dia.getEventoId())
                    .map(e -> e.getZona())
                    .orElse(zonaPorDefecto);
            if (dia.finEn(zona).isAfter(ahora)) {
                continue;
            }
            for (InscripcionDia inscripcion : inscripciones.findByDiaEventoId(dia.getId())) {
                marcados += marcarSiCorresponde(inscripcion, dia);
            }
        }
        return marcados;
    }

    private int marcarSiCorresponde(InscripcionDia inscripcion, DiaEvento dia) {
        Asistente asistente = asistentes.findById(inscripcion.getAsistenteId()).orElse(null);
        if (asistente == null || asistente.getEstado() != Estado.CONFIRMADO) {
            return 0;
        }
        if (escaneos.existsByAsistenteIdAndDiaEventoId(asistente.getId(), dia.getId())) {
            return 0;
        }
        return asistenteService.marcarNoShow(asistente.getId(), ACTOR,
                "CIERRE_DIA_" + dia.getFecha()).aplicada() ? 1 : 0;
    }
}
