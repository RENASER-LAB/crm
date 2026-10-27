package com.renaser.crm.renaser_crm.cupos;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración de los cupos, bajo {@code renaser.cupos}.
 *
 * @param reservaLink cuánto se separa el cupo de quien paga con Yape o tarjeta (cada campaña puede poner el suyo)
 * @param reservaCip  cuánto, de quien paga con código CIP (PagoEfectivo: banca por internet o agente)
 * @param lote        reservas vencidas que suelta cada vuelta de la tarea
 */
@ConfigurationProperties(prefix = "renaser.cupos")
public record CuposProperties(@DefaultValue("10m") Duration reservaLink, @DefaultValue("60m") Duration reservaCip,
                              @DefaultValue("100") int lote) {
}
