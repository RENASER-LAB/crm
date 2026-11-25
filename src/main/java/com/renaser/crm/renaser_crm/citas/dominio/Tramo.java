package com.renaser.crm.renaser_crm.citas.dominio;

import java.time.LocalTime;
import java.util.UUID;

/** Un tramo semanal: {@code diaSemana} de 1 (lunes) a 7 (domingo), en la hora local de la agenda. */
public record Tramo(UUID id, int diaSemana, LocalTime desde, LocalTime hasta) {
}
