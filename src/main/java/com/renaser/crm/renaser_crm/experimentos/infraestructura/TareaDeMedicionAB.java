package com.renaser.crm.renaser_crm.experimentos.infraestructura;

import com.renaser.crm.renaser_crm.experimentos.aplicacion.MedirExperimentos;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cada hora mide los envíos A/B que ya cumplieron 48 horas (spec 043, FR-13). Con ShedLock: aunque el CRM corra en más de una instancia, mide una
 * sola. {@code renaser.experimentos.cron-medicion=-} lo apaga. Solo lee etapas y guarda la medición: no cambia nada del negocio.
 */
@Component
class TareaDeMedicionAB {

    private static final Logger log = LoggerFactory.getLogger(TareaDeMedicionAB.class);
    static final String NOMBRE = "experimentos-medir-ab";

    private final MedirExperimentos medir;

    TareaDeMedicionAB(MedirExperimentos medir) {
        this.medir = medir;
    }

    @Scheduled(cron = "${renaser.experimentos.cron-medicion:0 10 * * * *}", zone = "${renaser.zona-horaria:America/Lima}")
    @SchedulerLock(name = NOMBRE, lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    void correr() {
        try {
            medir.medirVencidos();
        } catch (RuntimeException e) {
            log.warn("experimentos.medicion falló ({})", e.getClass().getSimpleName());
        }
    }
}
