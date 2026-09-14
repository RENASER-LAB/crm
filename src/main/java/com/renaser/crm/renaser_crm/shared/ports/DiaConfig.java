package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.time.LocalTime;

/** Un día de evento tal como viene del frontmatter de {@code vault/eventos/<slug>.md}. */
public record DiaConfig(LocalDate fecha, LocalTime inicio, LocalTime fin) {
}
