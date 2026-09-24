package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.UUID;

/** «Activar todos los borradores»: las que quedaron activas y las que aún tienen algo por completar. */
public record BorradoresActivadosDto(List<RespuestaBotDto> activadas, List<Pendiente> pendientes) {

    public record Pendiente(UUID id, String titulo, String motivo) {
    }
}
