package com.renaser.crm.renaser_crm.agentes.infraestructura;

import com.renaser.crm.renaser_crm.agentes.aplicacion.ProgramarReportesDeMarca;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Pide el reporte de cada marca los lunes a las 5:00 de Lima (spec 032, D-06), antes de que se usen las landings. Con
 * ShedLock: aunque el CRM corra en más de una instancia, lo pide una sola. {@code renaser.agentes.cron-semanal=-} lo apaga.
 * Solo deja las tareas en la cola; las procesa {@link TrabajoDeAgentes}.
 */
@Component
@ConditionalOnProperty(name = "renaser.agentes.habilitado", havingValue = "true")
class TrabajoSemanalDeMarcas {

    private static final Logger log = LoggerFactory.getLogger(TrabajoSemanalDeMarcas.class);
    static final String NOMBRE = "agentes-reportes-de-marca";
    static final String CRON_POR_DEFECTO = "0 0 5 * * MON";

    private final ProgramarReportesDeMarca programar;

    TrabajoSemanalDeMarcas(ProgramarReportesDeMarca programar) {
        this.programar = programar;
    }

    @Scheduled(cron = "${renaser.agentes.cron-semanal:" + CRON_POR_DEFECTO + "}", zone = "${renaser.zona-horaria:America/Lima}")
    @SchedulerLock(name = NOMBRE, lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    void correr() {
        try {
            programar.programar();
        } catch (RuntimeException e) {
            log.warn("agentes.programado falló ({})", e.getClass().getSimpleName());
        }
    }
}
