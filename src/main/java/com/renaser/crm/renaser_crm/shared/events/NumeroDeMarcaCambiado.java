package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/** A un número del bot se le asignó una marca, o se le quitó ({@code marcaId} nulo). Lo escucha {@code conversationclient} para reconciliar los clientes de ese número (spec 040, C8). */
public record NumeroDeMarcaCambiado(UUID cuentaId, UUID marcaId) {
}
