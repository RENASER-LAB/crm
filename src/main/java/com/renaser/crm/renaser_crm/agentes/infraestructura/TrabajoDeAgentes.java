package com.renaser.crm.renaser_crm.agentes.infraestructura;

import com.renaser.crm.renaser_crm.agentes.aplicacion.ProcesarTareas;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * El trabajo en segundo plano de los agentes: cada vuelta procesa <b>una</b> tarea de la cola. Con ShedLock, aunque el CRM
 * corra en más de una instancia solo una trabaja a la vez; el candado dura más que el timeout del cliente (15 min).
 * Apagado si {@code renaser.agentes.habilitado} no es {@code true}.
 */
@Component
@ConditionalOnProperty(name = "renaser.agentes.habilitado", havingValue = "true")
class TrabajoDeAgentes {

    private static final Logger log = LoggerFactory.getLogger(TrabajoDeAgentes.class);
    static final String NOMBRE = "agentes-procesar-tareas";

    private final ProcesarTareas procesar;

    TrabajoDeAgentes(ProcesarTareas procesar) {
        this.procesar = procesar;
    }

    @Scheduled(fixedDelayString = "${renaser.agentes.intervalo:5s}", initialDelayString = "${renaser.agentes.intervalo:5s}")
    @SchedulerLock(name = NOMBRE, lockAtMostFor = "PT40M", lockAtLeastFor = "PT1S")
    void correr() {
        try {
            procesar.procesarSiguiente();
        } catch (RuntimeException e) {
            // Nunca el detalle: podría traer cifras del negocio.
            log.warn("agentes.trabajo falló ({})", e.getClass().getSimpleName());
        }
    }
}
