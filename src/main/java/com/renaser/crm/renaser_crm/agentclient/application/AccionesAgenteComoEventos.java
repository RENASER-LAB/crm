package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.AsistenteCancelo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteEligioDias;
import com.renaser.crm.renaser_crm.shared.events.AsistentePidioReenvioQr;
import com.renaser.crm.renaser_crm.shared.ports.AccionAgente;
import com.renaser.crm.renaser_crm.shared.ports.AgentActionSink;

/**
 * Convierte cada acción que propone el agente en el mismo evento de dominio que ya produce el
 * canal determinista: {@code CONFIRMAR_ASISTENCIA} es un botón {@code CONFIRMO} escrito con otras
 * palabras.
 *
 * <p><b>Aquí no se decide nada.</b> Quien valida contra el estado actual, aplica y audita es P2,
 * en sus listeners: un {@code AsistenteConfirmo} sobre alguien en {@code BAJA} lo rechaza la
 * máquina de estados, venga de un botón o del modelo. Así el agente no tiene un camino propio
 * para mover estados y no hay una segunda copia de las reglas.
 *
 * <p>La única que no se traduce es {@code SOLICITAR_BAJA}: es irreversible y no puede depender de
 * cómo interpretó el modelo una frase. La baja se aplica cuando la persona escribe la palabra
 * {@code BAJA} (camino determinista de {@code TextoBaja}), y el agente se lo indica.
 */
@Service
public class AccionesAgenteComoEventos implements AgentActionSink {

    private static final Logger log = LoggerFactory.getLogger(AccionesAgenteComoEventos.class);
    private static final String ACTOR = "agente";

    private final ApplicationEventPublisher eventos;
    private final AuditoriaService auditoria;

    public AccionesAgenteComoEventos(ApplicationEventPublisher eventos, AuditoriaService auditoria) {
        this.eventos = eventos;
        this.auditoria = auditoria;
    }

    @Override
    public void proponer(UUID asistenteId, List<AccionAgente> acciones, String threadId) {
        if (acciones == null) {
            return;
        }
        for (AccionAgente accion : acciones) {
            log.info("agent.accion tipo={} asistenteId={} threadId={}", accion.tipo(), asistenteId, threadId);
            switch (accion.tipo()) {
                case CONFIRMAR_ASISTENCIA ->
                        eventos.publishEvent(new AsistenteConfirmo(asistenteId, accion.diaEventoId()));
                case CANCELAR_ASISTENCIA -> eventos.publishEvent(new AsistenteCancelo(asistenteId));
                case ELEGIR_DIAS -> eventos.publishEvent(new AsistenteEligioDias(asistenteId, accion.dias()));
                case REENVIAR_QR ->
                        eventos.publishEvent(new AsistentePidioReenvioQr(asistenteId, accion.diaEventoId()));
                case SOLICITAR_BAJA -> rechazarBaja(asistenteId, threadId);
            }
        }
    }

    private void rechazarBaja(UUID asistenteId, String threadId) {
        // registrarSiempre: la traza tiene que sobrevivir aunque la transacción de quien llama
        // acabe deshaciéndose.
        auditoria.registrarSiempre(ACTOR, Acciones.ACCION_AGENTE_RECHAZADA, "ASISTENTE", asistenteId,
                "BAJA_SOLO_POR_PALABRA_CLAVE", "{\"threadId\":\"" + threadId + "\"}");
    }
}
