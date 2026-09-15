package com.renaser.crm.renaser_crm.devsupport;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.shared.ports.AccionAgente;
import com.renaser.crm.renaser_crm.shared.ports.AgentActionSink;

/**
 * STAND-IN DE P2 para el puerto propuesto {@code AgentActionSink}.
 *
 * <p><b>Registra la propuesta y no la ejecuta.</b> Es exactamente el comportamiento correcto
 * mientras P2 no exista: el modelo propone, nadie aplica nada al dominio. Un stub que
 * «ejecutara por adelantado» sería peor que no tener el puerto.
 */
public class LogAgentActionSink implements AgentActionSink {

    private static final Logger log = LoggerFactory.getLogger(LogAgentActionSink.class);

    @Override
    public void proponer(UUID asistenteId, List<AccionAgente> acciones, String threadId) {
        log.info("agent.acciones.no_ejecutadas asistenteId={} threadId={} acciones={} "
                        + "(pendiente de AgentActionSink real de P2)",
                asistenteId, threadId, acciones.stream().map(AccionAgente::tipo).toList());
    }
}
