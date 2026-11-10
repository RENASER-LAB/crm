package com.renaser.crm.renaser_crm.agentes.aplicacion;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración de los agentes, bajo {@code renaser.agentes}.
 *
 * @param habilitado          apagado por defecto en producción hasta que haya sesión de ChatGPT del agente; encendido en
 *                            {@code dev} y en las pruebas. Apagado, no hay rutas ni trabajo en segundo plano
 * @param topeTokensPorTarea  tokens que puede pesar el contexto de una tarea (estimado: 3 caracteres por token)
 * @param topeGastoMensualUsd gasto en USD del mes (de Lima) a partir del cual las tareas nuevas quedan {@code PAUSADA_POR_TOPE}
 * @param precioEntradaUsdMtok USD por millón de tokens de entrada, para estimar el costo cuando el agente no lo informa
 * @param precioSalidaUsdMtok  ídem, de salida
 * @param intervalo           cada cuánto mira el trabajo si hay una tarea pendiente
 * @param enCursoMaximo       una tarea {@code EN_CURSO} más vieja que esto se da por interrumpida y queda {@code FALLIDA}
 * @param maxPropuestas       propuestas por marca y semana (spec 032, D-01)
 * @param muestraVisitas      visitas mínimas para que una propuesta tenga evidencia (D-03)
 * @param muestraRegistros    registros mínimos, la otra manera de tener evidencia (D-03)
 * @param mejoraMinimaPct     % de mejora de la cifra objetivo para decir que funcionó (D-03)
 */
@ConfigurationProperties(prefix = "renaser.agentes")
public record AgentesProperties(@DefaultValue("false") boolean habilitado,
                                @DefaultValue("60000") int topeTokensPorTarea,
                                @DefaultValue("20") BigDecimal topeGastoMensualUsd,
                                @DefaultValue("0.30") BigDecimal precioEntradaUsdMtok,
                                @DefaultValue("1.20") BigDecimal precioSalidaUsdMtok,
                                @DefaultValue("5s") Duration intervalo,
                                @DefaultValue("30m") Duration enCursoMaximo,
                                @DefaultValue("3") int maxPropuestas,
                                @DefaultValue("30") int muestraVisitas,
                                @DefaultValue("10") int muestraRegistros,
                                @DefaultValue("15") BigDecimal mejoraMinimaPct) {

    public AgentesProperties {
        if (topeTokensPorTarea < 1 || topeGastoMensualUsd.signum() < 0) {
            throw new IllegalArgumentException("renaser.agentes: los topes deben ser positivos");
        }
        if (maxPropuestas < 0 || maxPropuestas > 3 || muestraVisitas < 0 || muestraRegistros < 0
                || mejoraMinimaPct.signum() < 0) {
            throw new IllegalArgumentException("renaser.agentes: max-propuestas va de 0 a 3 y los umbrales no pueden ser negativos");
        }
    }

    /** Los umbrales de la spec 032 (D-03). */
    public com.renaser.crm.renaser_crm.agentes.dominio.CriteriosDeEvidencia criterios() {
        return new com.renaser.crm.renaser_crm.agentes.dominio.CriteriosDeEvidencia(muestraVisitas, muestraRegistros,
                mejoraMinimaPct);
    }
}
