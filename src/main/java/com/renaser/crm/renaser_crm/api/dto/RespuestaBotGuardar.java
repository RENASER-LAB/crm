package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * Cuerpo de {@code POST} y {@code PUT} de una respuesta. {@code eventoId} solo cuenta al crear (una
 * respuesta no se muda de evento); {@code activo} null: al crear, activa; al editar, como estaba.
 */
public record RespuestaBotGuardar(UUID eventoId, String titulo, List<String> disparadores, String texto,
                                  List<BotonBot> botones, Boolean activo) {
}
