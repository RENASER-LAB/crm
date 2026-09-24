package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Lo que alguien del equipo escribe en el cuadro de respuesta de {@code /conversaciones}.
 *
 * @param texto 4096 caracteres es el máximo que acepta WhatsApp en un mensaje de texto: más
 *              largo, Meta lo rechaza después y el equipo se entera tarde
 */
public record MensajeConsola(
        @NotBlank(message = "escribe algo antes de enviar")
        @Size(max = 4096, message = "máximo 4096 caracteres")
        String texto) {
}
