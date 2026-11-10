package com.renaser.crm.renaser_crm.agentes.infraestructura;

import com.renaser.crm.renaser_crm.agentes.aplicacion.MedirResultados;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cada día a las 6:00 de Lima mide las propuestas hechas cuyo plazo (7 o 14 días) ya venció (spec 032, FR-009).
 * {@code renaser.agentes.cron-medicion=-} lo apaga.
 */
@Component
@ConditionalOnProperty(name = "renaser.agentes.habilitado", havingValue = "true")
class TrabajoDeMedicion {

    private static final Logger log = LoggerFactory.getLogger(TrabajoDeMedicion.class);
    static final String NOMBRE = "agentes-medir-resultados";

    private final MedirResultados medir;

    TrabajoDeMedicion(MedirResultados medir) {
        this.medir = medir;
    }

    @Scheduled(cron = "${renaser.agentes.cron-medicion:0 0 6 * * *}", zone = "${renaser.zona-horaria:America/Lima}")
    @SchedulerLock(name = NOMBRE, lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    void correr() {
        try {
            medir.medirVencidos();
        } catch (RuntimeException e) {
            log.warn("agentes.medicion falló ({})", e.getClass().getSimpleName());
        }
    }
}
