package com.renaser.crm.renaser_crm.coach.infraestructura;

import com.renaser.crm.renaser_crm.coach.aplicacion.ProcesarInformes;
import com.renaser.crm.renaser_crm.coach.aplicacion.ProgramarInformes;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Los trabajos del coach (spec 043, FR-17): pide el informe de cada marca encendida los lunes a las 7:00 de Lima ({@code renaser.coach.cron-informe},
 * {@code -} lo apaga) y procesa la cola. Con ShedLock: aunque el CRM corra en más de una instancia, corre una sola. <b>Solo existe con
 * {@code renaser.coach.habilitado=true}</b> (apagado por defecto: sin él no hay llamadas al modelo).
 */
@Component
@ConditionalOnProperty(name = "renaser.coach.habilitado", havingValue = "true")
class TrabajoDeInformeDelCoach {

    private static final Logger log = LoggerFactory.getLogger(TrabajoDeInformeDelCoach.class);
    static final String CRON_POR_DEFECTO = "0 0 7 * * MON";

    private final ProgramarInformes programar;
    private final ProcesarInformes procesar;

    TrabajoDeInformeDelCoach(ProgramarInformes programar, ProcesarInformes procesar) {
        this.programar = programar;
        this.procesar = procesar;
    }

    @Scheduled(cron = "${renaser.coach.cron-informe:" + CRON_POR_DEFECTO + "}", zone = "${renaser.zona-horaria:America/Lima}")
    @SchedulerLock(name = "coach-programar-informes", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    void programar() {
        try {
            programar.programar();
        } catch (RuntimeException e) {
            log.warn("coach.programado falló ({})", e.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${renaser.coach.intervalo:5s}", initialDelayString = "${renaser.coach.intervalo:5s}")
    @SchedulerLock(name = "coach-procesar-informes", lockAtMostFor = "PT40M", lockAtLeastFor = "PT1S")
    void procesar() {
        try {
            procesar.procesarSiguiente();
        } catch (RuntimeException e) {
            log.warn("coach.trabajo falló ({})", e.getClass().getSimpleName());
        }
    }
}
