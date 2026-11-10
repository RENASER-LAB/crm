package com.renaser.crm.renaser_crm.agentes.aplicacion;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * El reporte semanal de cada marca con eventos, que corre solo los lunes a las 5:00 de Lima (spec 032, D-06), antes de que
 * se usen las landings. Pide el de la semana que acaba de terminar. Solo deja las tareas en la cola: la IA no se llama aquí, y
 * si las cifras no cambiaron desde la última vez, {@link ProcesarTareas} tampoco la llama.
 */
@Service
public class ProgramarReportesDeMarca {

    private static final Logger log = LoggerFactory.getLogger(ProgramarReportesDeMarca.class);
    static final String ACTOR = "PROGRAMADO";

    private final FuenteDeCifrasDeMarca marcas;
    private final GenerarReporte generar;
    private final Clock reloj;
    private final ZoneId zona;

    public ProgramarReportesDeMarca(FuenteDeCifrasDeMarca marcas, GenerarReporte generar, Clock reloj, ZoneId zona) {
        this.marcas = marcas;
        this.generar = generar;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** El lunes de la semana anterior a la de {@code hoy}: lunes a domingo, ya terminada. */
    static LocalDate semanaQueTermino(LocalDate hoy) {
        return hoy.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
    }

    /** @return cuántos reportes pidió (uno por marca con eventos; una que falle no detiene a las demás) */
    public int programar() {
        LocalDate semana = semanaQueTermino(reloj.instant().atZone(zona).toLocalDate());
        int pedidos = 0;
        for (var marcaId : marcas.marcasConEventos()) {
            try {
                generar.pedirDeMarca(marcaId, semana, ACTOR);
                pedidos++;
            } catch (RuntimeException e) {
                log.warn("agentes.programado marca={} falló ({})", marcaId, e.getClass().getSimpleName());
            }
        }
        log.info("agentes.programado semana={} reportes={}", semana, pedidos);
        return pedidos;
    }
}
