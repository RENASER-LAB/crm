package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * Acción que propone el agente (P4). <b>Propone, no ejecuta.</b> P2 la valida contra el estado
 * actual del asistente antes de aplicarla; una acción inválida se rechaza y se audita.
 */
public record AccionAgente(Tipo tipo, UUID diaEventoId) {

    public enum Tipo {
        CONFIRMAR_ASISTENCIA,
        CANCELAR_ASISTENCIA,
        REENVIAR_QR,
        SOLICITAR_BAJA,
        ELEGIR_DIAS
    }
}
