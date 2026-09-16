package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.AccionAgente;
import com.renaser.crm.renaser_crm.shared.ports.AgentActionSink;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * HUECO C: recoge lo que el agente propone, lo deja auditado y <b>no lo ejecuta</b>.
 *
 * <p>Que no ejecute es deliberado, no un descuido a medias. El puerto dice que aquí P2 valida
 * contra el estado actual, aplica y audita; esa validación —transiciones legales, reemisión de
 * tickets, baja irreversible— no está escrita todavía, y un sumidero que aplicara sin validar
 * sería peor que uno que no aplica: dejaría al modelo mover estados por su cuenta.
 *
 * <p>Existe fuera de {@code devsupport} porque <b>sin un bean de este puerto la aplicación no
 * arranca</b> — {@code PuenteAgente} lo exige —, y el {@code LogAgentActionSink} sólo se carga en
 * {@code dev}, {@code demo} y {@code test}.
 *
 * <p>Hoy no se llama nunca: con {@code renaser.agente.modo=fake} toda consulta acaba en
 * {@code FUERA_DE_ALCANCE} con {@code handoff}. El día que el agente se encienda de verdad, cada
 * propuesta dejará una fila en {@code auditoria} y una línea en el log diciendo exactamente qué
 * se quiso hacer y no se hizo. Esa es la lista de trabajo para quien implemente la ejecución.
 */
@Service
public class AccionesAgenteNoCableadas implements AgentActionSink {

    private static final Logger log = LoggerFactory.getLogger(AccionesAgenteNoCableadas.class);
    private static final String ACTOR = "agente";
    private static final String MOTIVO = "EJECUCION_NO_IMPLEMENTADA";

    private final AuditoriaService auditoria;

    public AccionesAgenteNoCableadas(AuditoriaService auditoria) {
        this.auditoria = auditoria;
    }

    @Override
    public void proponer(UUID asistenteId, List<AccionAgente> acciones, String threadId) {
        if (acciones == null || acciones.isEmpty()) {
            return;
        }
        List<AccionAgente.Tipo> tipos = acciones.stream().map(AccionAgente::tipo).toList();
        log.warn("agent.acciones.no_ejecutadas asistenteId={} threadId={} acciones={}",
                asistenteId, threadId, tipos);
        // registrarSiempre y no registrar: esto pasa en el hilo de una respuesta al usuario, y la
        // traza tiene que sobrevivir aunque esa transacción acabe deshaciéndose.
        auditoria.registrarSiempre(ACTOR, Acciones.ACCION_AGENTE_RECHAZADA, "ASISTENTE",
                asistenteId, MOTIVO,
                "{\"threadId\":\"" + threadId + "\",\"acciones\":\"" + tipos + "\"}");
    }
}
