package com.renaser.crm.renaser_crm.seguimiento.infraestructura;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.PedirAnalisis;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.ProcesarLecturas;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RecalcularPuntajes;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.SeguimientoProperties;
import java.time.Clock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Los trabajos en segundo plano del Seguimiento (spec 031, D-06). Apagados si {@code renaser.seguimiento.habilitado} no es
 * {@code true}; con ShedLock, aunque el CRM corra en más de una instancia solo una trabaja a la vez.
 *
 * <ul>
 *   <li><b>Cola</b>: una lectura con IA por vuelta. Usa el mismo candado que la cola de agentes de la spec 028 para que
 *       nunca corran dos tareas de IA a la vez.</li>
 *   <li><b>Diario 4:30</b>: recalcula el puntaje base de todos y anota los resultados reales (FR-017).</li>
 *   <li><b>Diario 5:00</b>: pide la lectura con IA de los 20 de mayor puntaje base de cada marca.</li>
 * </ul>
 * {@code renaser.seguimiento.cron-calificacion=-} y {@code cron-lectura=-} apagan los diarios.
 */
@Component
@ConditionalOnProperty(name = "renaser.seguimiento.habilitado", havingValue = "true")
class TrabajosDeSeguimiento {

    private static final Logger log = LoggerFactory.getLogger(TrabajosDeSeguimiento.class);
    /** El mismo nombre que {@code TrabajoDeAgentes}: una sola tarea de IA a la vez en todo el CRM. */
    static final String COLA = "agentes-procesar-tareas";

    private final ProcesarLecturas procesar;
    private final RecalcularPuntajes recalcular;
    private final PedirAnalisis pedir;
    private final RepositorioDeSeguimiento repositorio;
    private final SeguimientoProperties propiedades;
    private final Clock reloj;

    TrabajosDeSeguimiento(ProcesarLecturas procesar, RecalcularPuntajes recalcular, PedirAnalisis pedir,
                          RepositorioDeSeguimiento repositorio, SeguimientoProperties propiedades, Clock reloj) {
        this.procesar = procesar;
        this.recalcular = recalcular;
        this.pedir = pedir;
        this.repositorio = repositorio;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${renaser.seguimiento.intervalo:5s}", initialDelayString = "${renaser.seguimiento.intervalo:5s}")
    @SchedulerLock(name = COLA, lockAtMostFor = "PT40M", lockAtLeastFor = "PT0S")
    void cola() {
        try {
            procesar.procesarSiguiente();
        } catch (RuntimeException e) {
            log.warn("seguimiento.cola fallo ({})", e.getClass().getSimpleName());
        }
    }

    @Scheduled(cron = "${renaser.seguimiento.cron-calificacion:0 30 4 * * *}", zone = "${renaser.zona-horaria:America/Lima}")
    @SchedulerLock(name = "seguimiento-calificacion-diaria", lockAtMostFor = "PT20M", lockAtLeastFor = "PT30S")
    void calificacionDiaria() {
        try {
            recalcular.todos();
            repositorio.registrarResultados(reloj.instant());
        } catch (RuntimeException e) {
            log.warn("seguimiento.calificacion_diaria fallo ({})", e.getClass().getSimpleName());
        }
    }

    @Scheduled(cron = "${renaser.seguimiento.cron-lectura:0 0 5 * * *}", zone = "${renaser.zona-horaria:America/Lima}")
    @SchedulerLock(name = "seguimiento-lectura-diaria", lockAtMostFor = "PT20M", lockAtLeastFor = "PT30S")
    void lecturaDiaria() {
        try {
            int pedidos = pedir.lecturaDiaria(propiedades.topPorMarca());
            log.info("seguimiento.lectura_diaria pedidos={}", pedidos);
        } catch (RuntimeException e) {
            log.warn("seguimiento.lectura_diaria fallo ({})", e.getClass().getSimpleName());
        }
    }
}
