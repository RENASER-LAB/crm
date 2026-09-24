package com.renaser.crm.renaser_crm.api.dto;

import java.util.UUID;

/**
 * Un botón del bot (o una opción del menú). {@code accion} va como texto para poder responder con
 * los valores válidos si llega uno desconocido; {@code destino} solo con {@code RESPUESTA}.
 */
public record BotonBot(String titulo, String accion, UUID destino) {
}
