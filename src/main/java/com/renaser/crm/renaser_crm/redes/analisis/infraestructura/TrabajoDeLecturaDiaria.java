package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LecturaDiaria;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * La tarea programada de la lectura de Meta, en la hora de Lima. Solo existe con el módulo encendido: apagado, no hay
 * ninguna tarea y por lo tanto ninguna consulta a Meta (FR-003). Con ShedLock, aunque el CRM corra en más de una instancia,
 * lee una sola. El {@code cron} vacío vale el de por defecto y {@code -} la apaga (pruebas).
 */
@Component
@ConditionalOnProperty(name = "renaser.redes.analisis.habilitado", havingValue = "true")
class TrabajoDeLecturaDiaria {

    private static final Logger log = LoggerFactory.getLogger(TrabajoDeLecturaDiaria.class);
    static final String NOMBRE = "analisis-lectura-diaria";

    private final LecturaDiaria lectura;

    TrabajoDeLecturaDiaria(LecturaDiaria lectura) {
        this.lectura = lectura;
    }

    @Scheduled(cron = "#{T(com.renaser.crm.renaser_crm.redes.analisis.AnalisisProperties)"
            + ".cron(environment.getProperty('renaser.redes.analisis.cron'))}", zone = "America/Lima")
    @SchedulerLock(name = NOMBRE, lockAtMostFor = "PT70M", lockAtLeastFor = "PT1M")
    void programada() {
        try {
            LecturaDiaria.Resultado resultado = lectura.correr();
            if (resultado == LecturaDiaria.Resultado.LEIDA) log.info("redes.analisis lectura programada hecha");
        } catch (RuntimeException e) {
            // Nunca el detalle: no debe llevar nada de las publicaciones.
            log.warn("redes.analisis la lectura programada falló ({})", e.getClass().getSimpleName());
        }
    }
}
