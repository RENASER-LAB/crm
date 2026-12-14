package com.renaser.crm.renaser_crm.redes.analisis;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code renaser.redes.analisis.*} (spec 050, plan «Forma»).
 *
 * @param habilitado     el interruptor (FR-003): apagado, no hay lectura, trabajo ni rutas (salvo {@code /estado}) y el CRM no
 *                       hace ninguna consulta nueva a Meta. Apagado por defecto
 * @param asincrono      «Actualizar ahora» y la explicación corren en segundo plano; las pruebas lo apagan para leer su resultado
 * @param cron           la lectura diaria, en la hora de Lima: por defecto cada hora de 06:00 a 23:00, solo si hoy no hay una
 *                       lectura completa. {@code -} la apaga. Vacío vale el de por defecto, porque {@code deploy/compose.yaml}
 *                       manda la variable vacía cuando el {@code .env} no la tiene y Spring no arranca con un {@code cron} vacío
 * @param intervalo      cada cuánto mira si hay una explicación pendiente
 * @param falsoFallaEn   con el Meta falso, ids de cuenta cuya lectura falla (para ver el aviso en {@code dev} y en las pruebas)
 */
@ConfigurationProperties(prefix = "renaser.redes.analisis")
public record AnalisisProperties(@DefaultValue("false") boolean habilitado,
                                 @DefaultValue("true") boolean asincrono,
                                 @DefaultValue("") String cron,
                                 @DefaultValue("5s") Duration intervalo,
                                 @DefaultValue List<String> falsoFallaEn) {

    public static final String CRON_POR_DEFECTO = "0 0 6-23 * * *";

    public AnalisisProperties {
        cron = cron == null ? "" : cron.strip();
        falsoFallaEn = falsoFallaEn == null ? List.of() : falsoFallaEn.stream().filter(s -> s != null && !s.isBlank())
                .map(String::strip).toList();
    }

    /** La expresión que usa {@code @Scheduled}. */
    public static String cron(String configurado) {
        return configurado == null || configurado.isBlank() ? CRON_POR_DEFECTO : configurado.strip();
    }
}
