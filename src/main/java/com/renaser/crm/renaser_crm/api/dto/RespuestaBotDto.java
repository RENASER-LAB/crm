package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * Una respuesta del bot en la consola. {@code eventoId} null: es general.
 *
 * @param inicio    entrada de un flujo: sale en la tarjeta del evento (V13)
 * @param borrador  sugerida por «Crear flujos sugeridos» y todavía sin activar (V13)
 * @param campanaId de la ruta de esa campaña; null si es del evento o general (V17)
 */
public record RespuestaBotDto(UUID id, UUID eventoId, String titulo, List<String> disparadores, String texto,
                              List<BotonBot> botones, boolean activo, int orden, boolean inicio, boolean borrador,
                              UUID campanaId) {
}
