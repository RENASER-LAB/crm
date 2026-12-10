package com.renaser.crm.renaser_crm.coach.aplicacion;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * El informe de los lunes a las 7:00 de Lima (spec 043, FR-17): deja una tarea por cada marca con el informe encendido, de la semana que acaba de
 * terminar. Sin {@code renaser.coach.habilitado} no hace nada. No llama al modelo; el reporte de marca de la 032 (5:00) no cambia.
 */
@Service
public class ProgramarInformes {

    private static final Logger log = LoggerFactory.getLogger(ProgramarInformes.class);
    private final RepositorioDelCoach repositorio;
    private final GenerarInforme generar;
    private final CoachProperties propiedades;
    private final Clock reloj;
    private final ZoneId zona;

    ProgramarInformes(RepositorioDelCoach repositorio, GenerarInforme generar, CoachProperties propiedades, Clock reloj, ZoneId zona) {
        this.repositorio = repositorio;
        this.generar = generar;
        this.propiedades = propiedades;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** El lunes de la semana anterior a la de {@code hoy}: lunes a domingo, ya terminada. */
    static LocalDate semanaQueTermino(LocalDate hoy) {
        return hoy.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
    }

    /** @return cuántos informes pidió (una marca que falle no detiene a las demás) */
    public int programar() {
        if (!propiedades.habilitado()) return 0;
        LocalDate semana = semanaQueTermino(reloj.instant().atZone(zona).toLocalDate());
        int pedidos = 0;
        for (var marca : repositorio.marcasConInforme()) {
            try {
                generar.pedir(marca, semana, false);
                pedidos++;
            } catch (RuntimeException e) {
                log.warn("coach.programado marca={} falló ({})", marca, e.getClass().getSimpleName());
            }
        }
        log.info("coach.programado semana={} informes={}", semana, pedidos);
        return pedidos;
    }
}
