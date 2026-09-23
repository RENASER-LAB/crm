package com.renaser.crm.renaser_crm.api;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lee con SQL lo que el tablero de un evento necesita de la agenda y del historial de WhatsApp.
 *
 * <p>Por el mismo motivo que {@link WhatsAppLector}: {@code EstructuraModulithTest} prohíbe que
 * {@code api} dependa de las entidades de {@code scheduling} y {@code whatsapp}. El coste es
 * quedar atado a los nombres de columna, así que están todos aquí y a la vista.
 */
@Component
public class TableroLector {

    /** Una fila de {@code crm.envio_programado} contada por plantilla, offset y estado. */
    public record Conteo(String plantilla, int offsetMin, String estado, long cantidad) {
    }

    public record Pendiente(UUID asistenteId, String plantilla, Instant cuando) {
    }

    public record Mensaje(UUID asistenteId, String texto, String plantilla, String botonId,
                          String direccion, String estado, Instant cuando) {
    }

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public List<Conteo> conteos(UUID eventoId) {
        return filas("""
                select plantilla, offset_min, estado, count(*)
                from crm.envio_programado where evento_id = :e
                group by plantilla, offset_min, estado""", eventoId).stream()
                .map(t -> new Conteo(texto(t.get(0)), ((Number) t.get(1)).intValue(), texto(t.get(2)),
                        ((Number) t.get(3)).longValue()))
                .toList();
    }

    /** Lo pendiente de cada persona, del más próximo al más lejano. */
    @Transactional(readOnly = true)
    public List<Pendiente> pendientes(UUID eventoId) {
        return filas("""
                select asistente_id, plantilla, send_at
                from crm.envio_programado
                where evento_id = :e and estado in ('PENDIENTE','DIFERIDO')
                order by send_at""", eventoId).stream()
                .map(t -> new Pendiente(uuid(t.get(0)), texto(t.get(1)), instante(t.get(2))))
                .toList();
    }

    /** Los mensajes de las conversaciones de este evento, en orden cronológico. */
    @Transactional(readOnly = true)
    public List<Mensaje> mensajes(UUID eventoId) {
        return filas("""
                select c.asistente_id, m.texto, m.plantilla, m.boton_id, m.direccion, m.estado, m.creado_en
                from crm.mensaje m join crm.conversacion c on c.id = m.conversacion_id
                where c.asistente_id in (select id from crm.asistente where evento_id = :e)
                order by m.creado_en""", eventoId).stream()
                .map(t -> new Mensaje(uuid(t.get(0)), texto(t.get(1)), texto(t.get(2)), texto(t.get(3)),
                        texto(t.get(4)), texto(t.get(5)), instante(t.get(6))))
                .toList();
    }

    private List<Tuple> filas(String sql, UUID eventoId) {
        return em.createNativeQuery(sql, Tuple.class).setParameter("e", eventoId).getResultList()
                .stream().map(Tuple.class::cast).toList();
    }

    private static UUID uuid(Object v) {
        return v == null ? null : v instanceof UUID u ? u : UUID.fromString(v.toString());
    }

    private static String texto(Object v) {
        return v == null ? null : v.toString();
    }

    private static Instant instante(Object v) {
        return switch (v) {
            case null -> null;
            case Instant i -> i;
            case OffsetDateTime o -> o.toInstant();
            case java.sql.Timestamp ts -> ts.toInstant();
            default -> null;
        };
    }
}
