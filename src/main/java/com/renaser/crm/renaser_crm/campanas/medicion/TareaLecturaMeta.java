package com.renaser.crm.renaser_crm.campanas.medicion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Cada 30 minutos lee de Meta los Pixel de las landings con medición (specs/025, AC-13). Con ShedLock: si el CRM
 * corre en más de una instancia, la lectura la hace una sola. {@code renaser.meta-anuncios.lectura-cron = -} la apaga.
 */
@Component
public class TareaLecturaMeta {

    private static final Logger log = LoggerFactory.getLogger(TareaLecturaMeta.class);
    static final String NOMBRE = "lectura-meta-pixeles";

    private final LecturasMeta lecturas;

    public TareaLecturaMeta(LecturasMeta lecturas) {
        this.lecturas = lecturas;
    }

    @Scheduled(cron = "${renaser.meta-anuncios.lectura-cron:0 */30 * * * *}")
    @SchedulerLock(name = NOMBRE, lockAtMostFor = "PT25M", lockAtLeastFor = "PT30S")
    public void leer() {
        try {
            log.info("meta.lectura programada: {} Pixel leídos", lecturas.leerTodos());
        } catch (RuntimeException e) {
            // Nunca el detalle: podría repetir algo de Meta.
            log.warn("meta.lectura programada falló ({})", e.getClass().getSimpleName());
        }
    }
}
