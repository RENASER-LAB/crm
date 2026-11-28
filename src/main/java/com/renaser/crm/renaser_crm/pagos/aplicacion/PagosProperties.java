package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración del núcleo de pagos, bajo {@code renaser.pagos}.
 *
 * @param vigenciaOrden    cuánto vale una orden antes de vencer (24 h, decidido el 26/10/2026)
 * @param reconciliarTras  a partir de cuándo se le pregunta a la pasarela por una orden pendiente sin aviso
 * @param reconciliarHasta hasta cuándo se sigue preguntando (después, la vence el plazo)
 * @param lote             órdenes por vuelta de las tareas programadas
 * @param yapeIntentos     códigos de Yape que se dejan probar por orden (specs/022)
 * @param pasarelaConfirma {@code true} cuando la pasarela ya está activa: validar una captura se confirma con ella por el código de la
 *                         orden y, si no lo confirma, la orden se anula y el cupo se libera (spec 042, A-07). {@code false} (por defecto):
 *                         mientras no lo esté, cualquier usuario de la consola valida a mano (A-08)
 */
@ConfigurationProperties(prefix = "renaser.pagos")
public record PagosProperties(@DefaultValue("24h") Duration vigenciaOrden,
                              @DefaultValue("2m") Duration reconciliarTras,
                              @DefaultValue("48h") Duration reconciliarHasta,
                              @DefaultValue("50") int lote,
                              @DefaultValue("5") int yapeIntentos,
                              @DefaultValue("false") boolean pasarelaConfirma) {
}
