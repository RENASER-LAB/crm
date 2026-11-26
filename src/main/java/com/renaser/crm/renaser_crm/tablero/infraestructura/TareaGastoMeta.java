package com.renaser.crm.renaser_crm.tablero.infraestructura;

import com.renaser.crm.renaser_crm.tablero.aplicacion.LeerGastoDeMeta;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Lee el gasto de Meta de la última semana (spec 043, FR-31). <b>Apagada por defecto</b>: {@code renaser.tablero.gasto-meta.lectura-cron=-}; Ricardo
 * pone el cron cuando el permiso {@code ads_read} esté probado. Con ShedLock, como las otras lecturas de Meta.
 */
@Component
class TareaGastoMeta {

    private static final Logger log = LoggerFactory.getLogger(TareaGastoMeta.class);
    private final LeerGastoDeMeta leer;

    TareaGastoMeta(LeerGastoDeMeta leer) {
        this.leer = leer;
    }

    @Scheduled(cron = "${renaser.tablero.gasto-meta.lectura-cron:-}", zone = "${renaser.zona-horaria:America/Lima}")
    @SchedulerLock(name = "tablero-gasto-meta", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    void correr() {
        try {
            leer.leerUltimaSemana();
        } catch (RuntimeException e) {
            log.warn("tablero.gasto_meta falló ({})", e.getClass().getSimpleName());
        }
    }
}
