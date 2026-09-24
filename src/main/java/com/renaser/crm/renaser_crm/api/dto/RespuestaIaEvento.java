package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.constraints.NotNull;

/** El interruptor «Responder con IA cuando nada coincide» de un evento (V13). */
public record RespuestaIaEvento(@NotNull Boolean activo) {
}
