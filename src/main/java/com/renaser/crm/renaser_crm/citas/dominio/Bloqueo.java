package com.renaser.crm.renaser_crm.citas.dominio;

import java.time.Instant;
import java.util.UUID;

/** Un rango sin horarios (vacaciones, una reunión): quita los horarios que lo tocan. */
public record Bloqueo(UUID id, Instant desde, Instant hasta, String motivo) {
}
