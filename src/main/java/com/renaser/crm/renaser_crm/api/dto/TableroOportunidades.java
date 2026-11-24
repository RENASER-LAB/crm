package com.renaser.crm.renaser_crm.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * El pipeline de un evento: una columna por etapa, en orden, con sus tarjetas.
 *
 * <p>Se deriva de lo que ya pasa; no hay que cargar nada a mano para que se llene. Lo único que se
 * guarda es «Perdido» puesto por el equipo.
 */
public record TableroOportunidades(UUID eventoId, String evento, long total, List<Columna> columnas) {

    public record Columna(String etapa, String etiqueta, long total, List<Tarjeta> tarjetas) {
    }

    /**
     * Una persona en este evento.
     *
     * @param contactoId  para abrir su ficha
     * @param telefono    enmascarado
     * @param motivo      por qué está perdida ({@code BAJA}, {@code CANCELADO}, {@code NO_SHOW},
     *                    {@code A_MANO}); {@code null} en otra etapa
     * @param motivoTexto el motivo dicho para el equipo, más la nota que dejó si fue a mano
     * @param manual      la puso alguien del equipo (Perdido, Cita o Cliente): se puede «volver»
     * @param desde       lo último que pasó con ella en este evento
     * @param origen      de qué campaña, variante o anuncio llegó; {@code null} si no se sabe
     */
    public record Tarjeta(UUID contactoId, String nombre, String telefono, String temperatura,
                          String estadoAsistente, String motivo, String motivoTexto, boolean manual,
                          Instant desde, UUID conversacionId, List<String> etiquetas, OrigenOportunidad origen) {
    }
}
