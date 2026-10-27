package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * ¿Se paga para entrar? ({@code campanas} lo implementa). Lo pregunta {@code intake} al inscribir a
 * alguien, para que la inscripción recuerde si su entrada depende de un pago (specs/018, R0).
 */
public interface CobroDeCampanas {

    /**
     * @param codigo código de campaña o de variante con el que llegó; {@code null} o desconocido = se
     *               decide por el evento: es de pago si todas sus campañas vigentes lo son
     */
    boolean esDePago(UUID eventoId, String codigo);
}
