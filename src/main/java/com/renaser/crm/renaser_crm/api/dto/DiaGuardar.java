package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;

public record DiaGuardar(@NotNull LocalDate fecha, @NotNull LocalTime inicio, @NotNull LocalTime fin) {
}
