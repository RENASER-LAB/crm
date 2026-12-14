package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Instant;
import java.util.UUID;

import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;

/**
 * Una cuenta tal como quedó guardada.
 *
 * @param marcaId     la marca de {@code red_cuenta.marca_id}; nula si la cuenta no está registrada o no tiene marca («Sin marca»)
 * @param ultimaCompleta la última vez que se leyó entera; nula si todavía no
 * @param ultimoFalloEn  nulo si la última vez salió bien
 */
public record CuentaGuardada(Red red, String id, String nombre, Long seguidores, UUID marcaId, String marcaNombre,
                             Instant ultimaCompleta, Instant ultimoFalloEn, String ultimoFalloMotivo) {
}
