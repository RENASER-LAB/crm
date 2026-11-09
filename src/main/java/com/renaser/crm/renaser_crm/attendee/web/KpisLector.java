package com.renaser.crm.renaser_crm.attendee.web;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lee con SQL las filas que necesitan los KPIs, de tablas de varios módulos.
 *
 * <p>Por el mismo motivo que {@link WhatsAppLector} y {@link TableroLector}:
 * {@code EstructuraModulithTest} prohíbe que {@code api} dependa de las entidades de
 * {@code whatsapp}, {@code consent} o {@code intake}. Los nombres de columna quedan todos aquí.
 *
 * <p><b>Filas, no agregados.</b> Casi todo se trae crudo y se cuenta en Java
 * ({@link KpisService}). El volumen de un mes son cientos o pocos miles de filas, y así se evita
 * lo que no es portable entre H2 y Postgres: agrupar por día en la zona de Lima
 * ({@code AT TIME ZONE} no significa lo mismo en los dos), convertir texto a UUID o calcular
 * medianas. Solo se agrupa en SQL lo que es un {@code count(*)} de toda la vida.
 *
 * <p><b>Rango:</b> siempre {@code [desde, hasta)} en instantes; el servicio ya convirtió las fechas
 * de Lima. El filtro por evento se añade al texto de la consulta en vez de un
 * {@code (:e is null or ...)}: Postgres no sabe de qué tipo es un parámetro nulo y falla.
 */
@Component
public class KpisLector {

    public record Inscrito(UUID id, String telefono, String estado, Instant creadoEn, long escaneos) {
    }

    public record Consentimiento(UUID asistenteId, String canal, Instant otorgadoEn) {
    }

    public record Toque(UUID conversacionId, String telefono, String botonId, String texto) {
    }

    public record Envio(UUID asistenteId, String telefono, String origen, String estado, String motivo,
                        String plantilla) {
    }

    public record MensajeDeHilo(UUID conversacionId, String direccion, String estado, Instant creadoEn) {
    }

    public record InscripcionEnCurso(String telefono, UUID eventoId) {
    }

    public record PasoRecorrido(String telefono, UUID eventoId, UUID respuestaId, String paso, Instant creadoEn) {
    }

    @PersistenceContext
    private EntityManager em;

    /** Cuándo nació cada conversación del rango. */
    @Transactional(readOnly = true)
    public List<Instant> conversacionesCreadas(Instant desde, Instant hasta) {
        return filas("select creado_en from crm.conversacion where creado_en >= :d and creado_en < :h",
                desde, hasta, null).stream().map(t -> instante(t.get(0))).toList();
    }

    /** Asistentes creados en el rango, con cuántas veces se les escaneó en la puerta. */
    @Transactional(readOnly = true)
    public List<Inscrito> inscritos(Instant desde, Instant hasta, UUID eventoId) {
        return filas("""
                select a.id, a.telefono_normalizado, a.estado, a.creado_en,
                       (select count(*) from crm.escaneo s where s.asistente_id = a.id)
                from crm.asistente a
                where a.creado_en >= :d and a.creado_en < :h""" + (eventoId == null ? "" : " and a.evento_id = :e"),
                desde, hasta, eventoId).stream()
                .map(t -> new Inscrito(uuid(t.get(0)), texto(t.get(1)), texto(t.get(2)), instante(t.get(3)),
                        ((Number) t.get(4)).longValue()))
                .toList();
    }

    /** Los consentimientos de los asistentes creados en el rango: dicen por qué canal entraron. */
    @Transactional(readOnly = true)
    public List<Consentimiento> consentimientos(Instant desde, Instant hasta, UUID eventoId) {
        return filas("""
                select c.asistente_id, c.canal_origen, c.otorgado_en
                from crm.consentimiento c join crm.asistente a on a.id = c.asistente_id
                where a.creado_en >= :d and a.creado_en < :h""" + (eventoId == null ? "" : " and a.evento_id = :e"),
                desde, hasta, eventoId).stream()
                .map(t -> new Consentimiento(uuid(t.get(0)), texto(t.get(1)), instante(t.get(2))))
                .toList();
    }

    /** Cuántos mensajes escribió la gente en el rango, por tipo (TEXTO, BOTON, …). */
    @Transactional(readOnly = true)
    public Map<String, Long> entrantesPorTipo(Instant desde, Instant hasta) {
        return filas("""
                select coalesce(tipo, 'SIN_TIPO'), count(*) from crm.mensaje
                where direccion = 'ENTRANTE' and creado_en >= :d and creado_en < :h
                group by coalesce(tipo, 'SIN_TIPO')""", desde, hasta, null).stream()
                .collect(Collectors.toMap(t -> texto(t.get(0)), t -> ((Number) t.get(1)).longValue()));
    }

    /** Botones del bot que la gente tocó en el rango ({@code boton_id} con prefijo {@code bot:}). */
    @Transactional(readOnly = true)
    public List<Toque> toquesDelBot(Instant desde, Instant hasta) {
        return filas("""
                select m.conversacion_id, c.telefono_normalizado, m.boton_id, m.texto
                from crm.mensaje m join crm.conversacion c on c.id = m.conversacion_id
                where m.direccion = 'ENTRANTE' and m.boton_id like 'bot:%'
                  and m.creado_en >= :d and m.creado_en < :h""", desde, hasta, null).stream()
                .map(t -> new Toque(uuid(t.get(0)), texto(t.get(1)), texto(t.get(2)), texto(t.get(3))))
                .toList();
    }

    /** Todos los intentos de envío del rango, hayan salido o no. */
    @Transactional(readOnly = true)
    public List<Envio> envios(Instant desde, Instant hasta) {
        return filas("""
                select asistente_id, telefono_normalizado, origen, estado, motivo, plantilla
                from crm.whatsapp_outbox where creado_en >= :d and creado_en < :h""", desde, hasta, null).stream()
                .map(t -> new Envio(uuid(t.get(0)), texto(t.get(1)), texto(t.get(2)), texto(t.get(3)),
                        texto(t.get(4)), texto(t.get(5))))
                .toList();
    }

    /** Ids de los asistentes de un evento, para quedarse con sus envíos. */
    @Transactional(readOnly = true)
    public List<UUID> asistentesDe(UUID eventoId) {
        return em.createNativeQuery("select id from crm.asistente where evento_id = :e")
                .setParameter("e", eventoId).getResultList().stream().map(KpisLector::uuid).toList();
    }

    /** Los mensajes de las conversaciones nacidas en el rango, en orden: para la primera respuesta. */
    @Transactional(readOnly = true)
    public List<MensajeDeHilo> hilosNuevos(Instant desde, Instant hasta) {
        return filas("""
                select m.conversacion_id, m.direccion, m.estado, m.creado_en
                from crm.mensaje m join crm.conversacion c on c.id = m.conversacion_id
                where c.creado_en >= :d and c.creado_en < :h
                order by m.creado_en""", desde, hasta, null).stream()
                .map(t -> new MensajeDeHilo(uuid(t.get(0)), texto(t.get(1)), texto(t.get(2)), instante(t.get(3))))
                .toList();
    }

    /**
     * Inscripciones por WhatsApp a medias, tocadas en el rango. Al terminar o caducar la fila se
     * borra: esto es lo que está en curso ahora, no todo lo que se empezó.
     */
    @Transactional(readOnly = true)
    public List<InscripcionEnCurso> inscripcionesEnCurso(Instant desde, Instant hasta, UUID eventoId) {
        return filas("""
                select telefono_normalizado, evento_id from crm.inscripcion_chat
                where actualizado_en >= :d and actualizado_en < :h"""
                        + (eventoId == null ? "" : " and evento_id = :e"), desde, hasta, eventoId).stream()
                .map(t -> new InscripcionEnCurso(texto(t.get(0)), uuid(t.get(1))))
                .toList();
    }

    /** Por dónde anduvo la gente en el bot (V13: flujos abiertos, «Inscribirme», IA), en orden. */
    @Transactional(readOnly = true)
    public List<PasoRecorrido> recorridoDelBot(Instant desde, Instant hasta, UUID eventoId) {
        return filas("""
                select telefono_normalizado, evento_id, respuesta_id, paso, creado_en from crm.bot_recorrido
                where creado_en >= :d and creado_en < :h"""
                        + (eventoId == null ? "" : " and evento_id = :e") + " order by creado_en",
                desde, hasta, eventoId).stream()
                .map(t -> new PasoRecorrido(texto(t.get(0)), uuid(t.get(1)), uuid(t.get(2)), texto(t.get(3)),
                        instante(t.get(4))))
                .toList();
    }

    /** Título de cada respuesta configurada, por id (también las apagadas). */
    @Transactional(readOnly = true)
    public Map<UUID, String> titulosDeRespuestas() {
        List<?> filas = em.createNativeQuery("select id, titulo from crm.bot_respuesta", Tuple.class)
                .getResultList();
        return filas.stream().map(Tuple.class::cast)
                .collect(Collectors.toMap(t -> uuid(t.get(0)), t -> texto(t.get(1))));
    }

    // ------------------------------------------------------------------ interno

    private List<Tuple> filas(String sql, Instant desde, Instant hasta, UUID eventoId) {
        Query q = em.createNativeQuery(sql, Tuple.class)
                .setParameter("d", desde.atOffset(ZoneOffset.UTC))
                .setParameter("h", hasta.atOffset(ZoneOffset.UTC));
        if (eventoId != null) {
            q.setParameter("e", eventoId);
        }
        return q.getResultList().stream().map(Tuple.class::cast).toList();
    }

    /** Postgres da {@code UUID}; H2, en una consulta nativa, los 16 bytes crudos. */
    private static UUID uuid(Object v) {
        if (v instanceof byte[] b && b.length == 16) {
            java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(b);
            return new UUID(bytes.getLong(), bytes.getLong());
        }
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
            case Timestamp ts -> ts.toInstant();
            default -> null;
        };
    }
}
