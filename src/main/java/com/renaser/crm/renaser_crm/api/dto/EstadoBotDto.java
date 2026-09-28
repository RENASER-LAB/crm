package com.renaser.crm.renaser_crm.api.dto;

import java.time.Instant;

/**
 * El interruptor de {@code /bot}. {@code cambiadoPor} y {@code cambiadoEn} vienen nulos si nadie lo
 * tocó nunca (el bot está activo).
 */
public record EstadoBotDto(boolean activo, String cambiadoPor, Instant cambiadoEn) {
}
