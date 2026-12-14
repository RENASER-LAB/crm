package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.ProcesarExplicaciones;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * El trabajo en segundo plano de las explicaciones: cada vuelta atiende <b>una</b>. Con ShedLock, aunque el CRM corra en más de
 * una instancia, atiende una a la vez; el candado dura más que el timeout de la IA. Solo existe con el módulo encendido.
 */
@Component
@ConditionalOnProperty(name = "renaser.redes.analisis.habilitado", havingValue = "true")
class TrabajoDeExplicaciones {

    private static final Logger log = LoggerFactory.getLogger(TrabajoDeExplicaciones.class);
    static final String NOMBRE = "analisis-explicaciones";

    private final ProcesarExplicaciones procesar;

    TrabajoDeExplicaciones(ProcesarExplicaciones procesar) {
        this.procesar = procesar;
    }

    @Scheduled(fixedDelayString = "${renaser.redes.analisis.intervalo:5s}", initialDelayString = "${renaser.redes.analisis.intervalo:5s}")
    @SchedulerLock(name = NOMBRE, lockAtMostFor = "PT40M", lockAtLeastFor = "PT1S")
    void correr() {
        try {
            procesar.procesarSiguiente();
        } catch (RuntimeException e) {
            // Nunca el detalle: podría traer textos de publicaciones.
            log.warn("redes.analisis el trabajo de explicaciones falló ({})", e.getClass().getSimpleName());
        }
    }
}
