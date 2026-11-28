package com.renaser.crm.renaser_crm.shared.events;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Una persona pasó a ser cliente de una marca, o dejó de serlo (spec 040, C8). Lo publica {@code clientes} después de escribir su bandeja de
 * salida ({@code cliente_sync}); lo escucha {@code conversationclient} para empujar el cambio al bot sin esperar al reloj.
 *
 * @param accion {@code ALTA} o {@code BAJA}
 */
public record ClienteCambiado(UUID marcaId, String telefono, String programa, String accion, LocalDate compradoEn) {
}
