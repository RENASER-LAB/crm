package com.renaser.crm.renaser_crm.coach.aplicacion;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración del coach, bajo {@code renaser.coach} (spec 043). Todo nace apagado: sin {@code habilitado=true} no hay informes programados ni
 * llamadas al modelo, y regenerar da 409.
 *
 * @param habilitado       el interruptor general; además cada marca tiene el suyo
 * @param topeDiarioUsd    gasto en USD de informes en el día de Lima a partir del cual los nuevos quedan {@code PAUSADO_POR_TOPE} hasta mañana
 * @param maxCambios       cambios por informe (de 1 a 3)
 * @param intervalo        cada cuánto mira si hay un informe pendiente
 * @param enCursoMaximo    un informe {@code EN_CURSO} más viejo que esto se da por interrumpido
 */
@ConfigurationProperties(prefix = "renaser.coach")
public record CoachProperties(@DefaultValue("false") boolean habilitado, @DefaultValue("2") BigDecimal topeDiarioUsd,
                              @DefaultValue("3") int maxCambios, @DefaultValue("5s") Duration intervalo,
                              @DefaultValue("30m") Duration enCursoMaximo) {

    public CoachProperties {
        if (topeDiarioUsd.signum() < 0 || maxCambios < 1 || maxCambios > 3) {
            throw new IllegalArgumentException("renaser.coach: el tope no puede ser negativo y max-cambios va de 1 a 3");
        }
    }
}
