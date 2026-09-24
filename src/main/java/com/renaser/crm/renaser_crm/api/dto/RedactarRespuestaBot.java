package com.renaser.crm.renaser_crm.api.dto;

import java.util.UUID;

/**
 * Cuerpo de {@code POST /api/admin/bot/redactar}.
 *
 * @param descripcion en una línea, qué debe responder el bot
 * @param eventoId    null: respuesta general. Si viene, Spring manda al agente los datos del evento
 * @param tono        opcional («formal», «juvenil»…)
 */
public record RedactarRespuestaBot(String descripcion, UUID eventoId, String tono) {
}
