package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * La bitácora de agentes: un paso, una fila de auditoría (spec 028, regla 7). <b>Nada de datos personales ni del texto del
 * reporte</b>: solo ids, estados, reglas, modelos y costos. Se une a la transacción en curso.
 */
@Component
public class Bitacora {

    static final String ENTIDAD = "agente_tarea";

    private final AuditoriaService auditoria;

    public Bitacora(AuditoriaService auditoria) {
        this.auditoria = auditoria;
    }

    /** @param motivo {@code NUEVA}, {@code REINTENTO} o {@code REGENERAR} */
    public void tareaCreada(String actor, UUID tareaId, String alcanceTipo, UUID alcanceId, LocalDate desde,
                            String motivo) {
        auditoria.registrar(actor, Acciones.AGENTE_TAREA_CREADA, ENTIDAD, tareaId, motivo,
                "{\"alcance\":\"" + alcanceTipo + ":" + alcanceId + "\",\"semana\":\"" + desde + "\"}");
    }

    public void propuesta(UUID tareaId, UUID propuestaId, String proveedor, String modelo, Integer tokensEntrada,
                          Integer tokensSalida, BigDecimal costoUsd) {
        auditoria.registrar("agentes", Acciones.AGENTE_PROPUESTA, ENTIDAD, tareaId, proveedor,
                "{\"propuesta\":\"" + propuestaId + "\",\"modelo\":\"" + modelo + "\",\"tokens\":\""
                        + tokensEntrada + "/" + tokensSalida + "\",\"costoUsd\":\"" + costoUsd.toPlainString() + "\"}");
    }

    public void validacion(UUID tareaId, UUID propuestaId, String resultado, String regla) {
        auditoria.registrar("validador", Acciones.AGENTE_VALIDACION, ENTIDAD, tareaId, resultado,
                "{\"propuesta\":\"" + propuestaId + "\",\"regla\":\"" + regla + "\"}");
    }

    /** Una propuesta de mejora nació, con lo que dijo el Validador (nunca el texto). */
    public void mejoraPropuesta(UUID tareaId, UUID mejoraId, String tipo, String resultado, String regla) {
        auditoria.registrar("agentes", Acciones.AGENTE_MEJORA_PROPUESTA, "agente_mejora", mejoraId, resultado,
                "{\"tarea\":\"" + tareaId + "\",\"tipo\":\"" + tipo + "\",\"regla\":\"" + regla + "\"}");
    }

    /** @param accion {@code EDITADA}, {@code APROBADA}, {@code DESCARTADA}, {@code TAREA_CAMBIADA}, {@code HECHA} o {@code REEMPLAZADA} */
    public void mejoraDecision(String quien, UUID mejoraId, String accion) {
        auditoria.registrar(quien, Acciones.AGENTE_MEJORA_DECISION, "agente_mejora", mejoraId, accion, "{}");
    }

    public void mejoraResultado(UUID mejoraId, int plazoDias, String veredicto) {
        auditoria.registrar("agentes", Acciones.AGENTE_MEJORA_RESULTADO, "agente_mejora", mejoraId, veredicto,
                "{\"plazoDias\":\"" + plazoDias + "\"}");
    }

    public void decision(String quien, UUID tareaId, UUID propuestaId, String accion) {
        auditoria.registrar(quien, Acciones.AGENTE_DECISION, ENTIDAD, tareaId, accion,
                "{\"propuesta\":\"" + propuestaId + "\"}");
    }
}
