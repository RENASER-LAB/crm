package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.UUID;

/** Una respuesta del bot en la consola. {@code eventoId} null: es general. */
public record RespuestaBotDto(UUID id, UUID eventoId, String titulo, List<String> disparadores, String texto,
                              List<BotonBot> botones, boolean activo, int orden) {
}
