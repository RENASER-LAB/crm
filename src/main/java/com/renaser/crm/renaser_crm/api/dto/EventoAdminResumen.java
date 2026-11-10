package com.renaser.crm.renaser_crm.api.dto;

import java.time.LocalDate;
import java.util.UUID;

/** Una fila de la lista de eventos de la consola. */
public record EventoAdminResumen(UUID id, String slug, String nombre, String sede, boolean publicado,
                                 LocalDate primerDia, LocalDate ultimoDia, int dias,
                                 long registrados, long confirmados, boolean archivado, UUID marcaId,
                                 String marcaNombre) {
}
