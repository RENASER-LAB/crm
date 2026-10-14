package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.UUID;

/**
 * Un borrador de la IA tal como lo ve la consola ({@code Borrador} del contrato): qué es, en qué va y, si
 * falló, por qué, en llano.
 *
 * @param varianteId la landing donde caerá (solo en los de tipo {@code LANDING}); no viaja en el contrato,
 *                   pero sirve para ponerlo junto a su landing en la lista para publicar
 */
public record BorradorVista(UUID id, String tipo, String estado, String etapa, String motivo,
                            @com.fasterxml.jackson.annotation.JsonIgnore UUID varianteId, int intentos) {
}
