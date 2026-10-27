package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Borra de verdad una inscripción: pensado para los registros de prueba, que ensucian la lista,
 * las métricas y el aforo. No es la baja de una persona real —esa es {@code BAJA}, que guarda la
 * supresión y respeta que no quiere más mensajes—.
 *
 * <p>Todo en una transacción: o desaparece con sus entradas, escaneos y envíos, o no se toca nada.
 * Lo que es de la persona y no de esta inscripción se queda: la conversación de WhatsApp (va por
 * teléfono y puede servir a otro evento) solo se desvincula, igual que un interesado. La auditoría
 * no se borra nunca: queda quién lo eliminó y qué era.
 */
@Service
public class EliminacionAsistente {

    private static final Logger log = LoggerFactory.getLogger(EliminacionAsistente.class);

    /** Primero lo que apunta a otras filas de esta lista: escaneo → ticket, y el asistente al final. */
    private static final String[] BORRAR = {
            "delete from crm.escaneo where asistente_id = ?",
            "delete from crm.cupo where asistente_id = ?",
            "delete from crm.lista_espera where asistente_id = ?",
            "delete from crm.envio_programado where asistente_id = ?",
            "delete from crm.ticket_checkin where asistente_id = ?",
            "delete from crm.inscripcion_dia where asistente_id = ?",
            "delete from crm.consentimiento where asistente_id = ?",
            "delete from crm.feedback where asistente_id = ?",
    };

    private static final String[] DESVINCULAR = {
            "update crm.interesado set asistente_id = null where asistente_id = ?",
            "update crm.conversacion set asistente_id = null where asistente_id = ?",
    };

    private final JdbcClient jdbc;
    private final AuditoriaService auditoria;

    public EliminacionAsistente(JdbcClient jdbc, AuditoriaService auditoria) {
        this.jdbc = jdbc;
        this.auditoria = auditoria;
    }

    /** @param staffUsuario quien lo pidió desde la consola; va a la auditoría como actor */
    @Transactional
    public void eliminar(UUID asistenteId, String staffUsuario) {
        Borrado borrado = jdbc.sql("""
                        select a.estado, e.slug
                        from crm.asistente a join crm.evento e on e.id = a.evento_id
                        where a.id = ?""")
                .param(asistenteId)
                .query((rs, n) -> new Borrado(rs.getString("estado"), rs.getString("slug")))
                .optional()
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el asistente " + asistenteId));

        for (String sql : BORRAR) {
            jdbc.sql(sql).param(asistenteId).update();
        }
        for (String sql : DESVINCULAR) {
            jdbc.sql(sql).param(asistenteId).update();
        }
        jdbc.sql("delete from crm.asistente where id = ?").param(asistenteId).update();

        auditoria.registrar("consola:" + staffUsuario.strip(), Acciones.ASISTENTE_ELIMINADO, "ASISTENTE",
                asistenteId, "REGISTRO_DE_PRUEBA",
                "{\"evento\":\"" + borrado.slug() + "\",\"estado\":\"" + borrado.estado() + "\"}");
        log.info("asistente.eliminado id={} evento={} estado={} por={}",
                asistenteId, borrado.slug(), borrado.estado(), staffUsuario.strip());
    }

    private record Borrado(String estado, String slug) {
    }
}
