package com.renaser.crm.renaser_crm.api.dto;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** El teléfono sale siempre enmascarado: la consola no muestra números completos. */
public record AsistenteResumen(UUID id, String nombre, String telefonoEnmascarado, Estado estado,
                               List<LocalDate> dias, Instant ultimoContacto) {
}
