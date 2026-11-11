package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EventoConDatosException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.EventoEliminado;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Eliminar un evento de forma definitiva (spec 030), solo si está limpio.
 *
 * <p><b>Nunca se borran datos de personas ni de dinero.</b> Si el evento tiene asistentes, inscripciones, pagos,
 * entradas, escaneos, registros de intake, interesados, envíos programados, encuestas o datos de sus campañas y del bot,
 * no se borra nada y se informan los conteos: lo que corresponde es archivarlo ({@link GestionEventos#archivar}).
 *
 * <p>Si está limpio, en una sola transacción se borra el evento y lo que cuelga solo de él (días, información,
 * números, campañas con sus variantes, versiones, flyers, borradores, recorridos y reglas de redes, respuestas del
 * bot, producto de Hotmart y claves de idempotencia de altas), respetando las claves ajenas: hijos antes que padres,
 * y soltando primero las referencias circulares.
 */
@Service
public class EliminacionDeEventos {

    private static final String ACTOR = "consola";

    /** Las campañas del evento: lo que hay que mirar o borrar «de sus campañas». */
    private static final String CAMPANAS = "(select id from crm.campana where evento_id = :e)";
    private static final String VARIANTES = "(select id from crm.campana_variante where campana_id in " + CAMPANAS + ")";

    private final EventoRepository eventos;
    private final JdbcClient jdbc;
    private final AuditoriaService auditoria;
    private final ApplicationEventPublisher publicador;

    public EliminacionDeEventos(EventoRepository eventos, JdbcClient jdbc, AuditoriaService auditoria,
                                ApplicationEventPublisher publicador) {
        this.eventos = eventos;
        this.jdbc = jdbc;
        this.auditoria = auditoria;
        this.publicador = publicador;
    }

    /**
     * Lo que tiene el evento y bloquea su eliminación, por categoría (solo las que no son cero van al error).
     */
    @Transactional(readOnly = true)
    public Map<String, Long> conteos(UUID eventoId) {
        Map<String, Long> c = new LinkedHashMap<>();
        c.put("inscritos", contar("select count(*) from crm.asistente where evento_id = :e", eventoId));
        c.put("inscripciones", contar("""
                select count(*) from crm.inscripcion_dia
                where dia_evento_id in (select id from crm.dia_evento where evento_id = :e)""", eventoId));
        c.put("pagos", contar("select count(*) from crm.orden_pago where evento_id = :e", eventoId)
                + contar("select count(*) from crm.compra_hotmart where evento_id = :e", eventoId));
        c.put("entradas", contar("""
                select count(*) from crm.ticket_checkin
                where dia_evento_id in (select id from crm.dia_evento where evento_id = :e)""", eventoId));
        c.put("escaneos", contar("""
                select count(*) from crm.escaneo
                where dia_evento_id in (select id from crm.dia_evento where evento_id = :e)""", eventoId));
        c.put("registrosDeIntake", contar("select count(*) from crm.inscripcion_chat where evento_id = :e", eventoId));
        c.put("interesados", contar("select count(*) from crm.interesado where evento_id = :e", eventoId)
                + contar("select count(*) from crm.interesado_landing where evento_id = :e", eventoId));
        c.put("enviosProgramados", contar("select count(*) from crm.envio_programado where evento_id = :e", eventoId)
                + contar("""
                select count(*) from crm.envio_programado
                where evento_id is null and dia_evento_id in (select id from crm.dia_evento where evento_id = :e)""",
                eventoId));
        c.put("encuestas", contar("select count(*) from crm.feedback where evento_id = :e", eventoId));
        c.put("datosDeCampanas",
                contar("select count(*) from crm.campana_atribucion where campana_id in " + CAMPANAS, eventoId)
                + contar("select count(*) from crm.cupo where campana_id in " + CAMPANAS, eventoId)
                + contar("select count(*) from crm.lista_espera where campana_id in " + CAMPANAS, eventoId)
                + contar("select count(*) from crm.recorrido_persona where campana_id in " + CAMPANAS, eventoId)
                + contar("select count(*) from crm.contacto_red where campana_id in " + CAMPANAS, eventoId)
                + contar("select count(*) from crm.campana_publicada where variante_id in " + VARIANTES, eventoId)
                + contar("select count(*) from crm.campana_medicion where variante_id in " + VARIANTES, eventoId));
        c.put("datosDelBot",
                contar("select count(*) from crm.conversacion_atribucion where evento_id = :e", eventoId)
                + contar("select count(*) from crm.bot_recorrido where evento_id = :e", eventoId)
                + contar("select count(*) from crm.oportunidad_etapa where evento_id = :e", eventoId));
        return c;
    }

    /**
     * @throws RecursoNoEncontradoException 404 si no existe
     * @throws EventoConDatosException      409 {@code evento_con_datos} si tiene algo de lo anterior (no se borra nada)
     */
    @Transactional
    public void eliminar(UUID eventoId) {
        Evento evento = eventos.findById(eventoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + eventoId));
        Map<String, Long> conteos = conteos(eventoId);
        if (conteos.values().stream().anyMatch(n -> n > 0)) {
            throw new EventoConDatosException(mensaje(conteos) + ": archívalo en vez de eliminarlo", conteos);
        }

        // Lo que ya se publicó al bot se retira antes de borrar (sin el evento, el feed no sabría qué retirar).
        publicador.publishEvent(new EventoEliminado(eventoId));

        // Flyers: soltar las referencias circulares y luego hijos antes que padres.
        borrar("update crm.flyer_version set version_base_id = null where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.flyer_mensaje where autor = 'AGENTE' and campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.flyer_mensaje where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.uso_ia where campana_id in " + CAMPANAS, eventoId);
        String versionesFlyer = "(select id from crm.flyer_version where campana_id in " + CAMPANAS + ")";
        borrar("delete from crm.flyer_hallazgo where version_id in " + versionesFlyer, eventoId);
        borrar("delete from crm.flyer_maquetacion where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.flyer where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.flyer_version where campana_id in " + CAMPANAS, eventoId);

        // Recorridos: el flujo apunta a su versión vigente y la versión al flujo.
        String flujos = "(select id from crm.recorrido_flujo where campana_id in " + CAMPANAS + ")";
        borrar("update crm.recorrido_flujo set version_vigente_id = null where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.recorrido_auditoria where flujo_id in " + flujos, eventoId);
        borrar("delete from crm.recorrido_version where flujo_id in " + flujos, eventoId);
        borrar("delete from crm.recorrido_flujo where campana_id in " + CAMPANAS, eventoId);

        // Redes: ideas, reglas con sus variaciones y el propósito de cada cuenta para la campaña.
        borrar("delete from crm.idea_contenido where evento_id = :e or campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.red_regla_variacion where regla_id in "
                + "(select id from crm.red_regla where campana_id in " + CAMPANAS + ")", eventoId);
        borrar("delete from crm.red_regla where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.red_cuenta_proposito where campana_id in " + CAMPANAS, eventoId);

        // Variantes y todo lo que cuelga de ellas.
        borrar("delete from crm.borrador_ia where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.campana_etapa where variante_id in " + VARIANTES, eventoId);
        // Los pasos de cada landing (specs/033): su estado, las marcas y las pruebas recibidas, sin datos de nadie.
        borrar("delete from crm.campana_prueba_recibida where variante_id in " + VARIANTES, eventoId);
        borrar("delete from crm.campana_marca_prueba where variante_id in " + VARIANTES, eventoId);
        borrar("delete from crm.campana_paso where variante_id in " + VARIANTES, eventoId);
        String versiones = "(select id from crm.campana_version where variante_id in " + VARIANTES + ")";
        borrar("delete from crm.campana_hallazgo where revision_id in "
                + "(select id from crm.campana_revision where version_id in " + versiones + ")", eventoId);
        borrar("delete from crm.campana_revision where version_id in " + versiones, eventoId);
        borrar("delete from crm.campana_version where variante_id in " + VARIANTES, eventoId);
        borrar("update crm.campana_variante set duplicada_de = null where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.campana_variante where campana_id in " + CAMPANAS, eventoId);

        // Campañas, sus días y lo que dice el bot por evento o campaña.
        borrar("delete from crm.bot_respuesta where evento_id = :e or campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.campana_dia where campana_id in " + CAMPANAS, eventoId);
        borrar("delete from crm.campana where evento_id = :e", eventoId);

        // Lo propio del evento.
        borrar("delete from crm.dia_evento where evento_id = :e", eventoId);
        borrar("delete from crm.evento_info where evento_id = :e", eventoId);
        borrar("delete from crm.evento_numero where evento_id = :e", eventoId);
        borrar("delete from crm.hotmart_producto where evento_id = :e", eventoId);
        borrar("delete from crm.alta_idempotencia where evento_id = :e", eventoId);

        eventos.delete(evento);
        eventos.flush();
        auditoria.registrar(ACTOR, Acciones.EVENTO_ELIMINADO, "EVENTO", eventoId, null, null);
    }

    /** «Tiene 3 inscritos y 2 pagos» (solo lo que hay; lo demás, junto como «otros registros»). */
    static String mensaje(Map<String, Long> c) {
        List<String> partes = new ArrayList<>();
        long inscritos = c.getOrDefault("inscritos", 0L);
        long pagos = c.getOrDefault("pagos", 0L);
        if (inscritos > 0) partes.add(inscritos + (inscritos == 1 ? " inscrito" : " inscritos"));
        if (pagos > 0) partes.add(pagos + (pagos == 1 ? " pago" : " pagos"));
        long otros = c.entrySet().stream()
                .filter(e -> !e.getKey().equals("inscritos") && !e.getKey().equals("pagos")
                        && !e.getKey().equals("inscripciones"))
                .mapToLong(Map.Entry::getValue).sum();
        if (otros > 0 || partes.isEmpty()) {
            long cuantos = otros > 0 ? otros : c.getOrDefault("inscripciones", 0L);
            partes.add(cuantos + (cuantos == 1 ? " registro más" : " registros más"));
        }
        String texto = partes.size() == 1 ? partes.getFirst()
                : String.join(", ", partes.subList(0, partes.size() - 1)) + " y " + partes.getLast();
        return "Tiene " + texto;
    }

    private long contar(String sql, UUID eventoId) {
        return jdbc.sql(sql).param("e", eventoId).query(Long.class).single();
    }

    private void borrar(String sql, UUID eventoId) {
        jdbc.sql(sql).param("e", eventoId).update();
    }
}
