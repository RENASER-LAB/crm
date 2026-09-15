package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.AccionAgente;

/**
 * <b>PROPUESTA P1 — requiere aprobación de P2. No está en {@code contracts/}.</b>
 *
 * <p>HUECO C del análisis: {@code AgentResult.acciones[]} son <i>propuestas</i> del modelo.
 * P1 no las ejecuta — no valida estados ni audita — pero tampoco puede descartarlas.
 * Este puerto es el punto donde P2 valida contra el estado actual, ejecuta y audita.
 *
 * <p>La autoridad queda clara: el modelo propone, Spring (P2) decide.
 *
 * @see com.renaser.crm.renaser_crm.shared.ports.AgentResult
 */
public interface AgentActionSink {

    /**
     * @param asistenteId persona sobre la que el agente propone actuar
     * @param acciones    propuestas sin validar
     * @param threadId    hilo del agente, para poder auditar de dónde salió la propuesta
     */
    void proponer(UUID asistenteId, List<AccionAgente> acciones, String threadId);
}
