package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.Map;

/**
 * Una página de conversaciones, con el total para que la vista sepa si hay más.
 *
 * @param conteos cuántas quedarían al tocar cada chip de filtro ({@code atencion.RESPONDER},
 *                {@code sinLeer}, {@code ultimo.PERSONA}, {@code ventana.ABIERTA},
 *                {@code temperatura.CALIENTE}, {@code todas}…). Cada uno se cuenta con los demás
 *                filtros puestos menos el suyo
 */
public record ConversacionPage(List<ConversacionResumen> items, long total, Map<String, Long> conteos) {

    public ConversacionPage(List<ConversacionResumen> items, long total) {
        this(items, total, Map.of());
    }
}
