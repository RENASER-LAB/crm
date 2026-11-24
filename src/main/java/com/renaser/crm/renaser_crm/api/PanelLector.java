package com.renaser.crm.renaser_crm.api;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lee con SQL de solo lectura lo que necesita Inicio (specs/004), de tablas de varios módulos.
 * Mismo motivo y mismas reglas que {@code attendee.web.KpisLector}: {@code api} no importa entidades de otros
 * módulos, los rangos son {@code [desde, hasta)} en instantes ya pasados desde Lima, y en SQL solo
 * se agrega lo que es portable entre H2 y Postgres.
 *
 * <p>Las cifras se cuentan igual que en su pantalla de detalle, para que cuadren: los inscritos
 * como {@code attendee.web.KpisLector#inscritos} (por fecha de alta, sin filtrar por estado) y la asistencia
 * como {@code MetricasService} (escaneados distintos frente a todos los registrados).
 */
@Component
public class PanelLector {

    public record EventoEmpezado(UUID id, String nombre) {
    }

    @PersistenceContext
    private EntityManager em;

    /**
     * El primer contacto de cada teléfono con RENASER, el más temprano entre que fue interesado,
     * se inscribió o escribió, cuando cae en el rango. Un teléfono que ya era conocido antes no
     * vuelve a contar (entrevista de T018).
     */
    @Transactional(readOnly = true)
    public List<Instant> primerosContactos(Instant desde, Instant hasta) {
        return filas("""
                select min(x.t) from (
                    select telefono_normalizado as tel, primer_contacto as t from crm.interesado
                    union all
                    select telefono_normalizado, creado_en from crm.asistente
                    union all
                    select telefono_normalizado, creado_en from crm.conversacion
                ) x
                group by x.tel
                having min(x.t) >= :d and min(x.t) < :h""", desde, hasta)
                .stream().map(t -> instante(t.get(0))).toList();
    }

    /** Inscripciones dadas de alta en el rango, de cualquier evento y en cualquier estado. */
    @Transactional(readOnly = true)
    public long inscritos(Instant desde, Instant hasta) {
        return numero(filas("select count(*) from crm.asistente where creado_en >= :d and creado_en < :h",
                desde, hasta).getFirst().get(0));
    }

    /**
     * El evento que empezó más tarde sin pasarse de {@code hoy}: si hay uno en curso es ese, y si
     * no, el último que ya pasó. Uno que todavía no empieza no cuenta (entrevista de T018).
     */
    @Transactional(readOnly = true)
    public Optional<EventoEmpezado> ultimoEventoEmpezado(LocalDate hoy) {
        List<?> filas = em.createNativeQuery("""
                        select e.id, e.nombre
                        from crm.evento e join crm.dia_evento d on d.evento_id = e.id
                        where not exists (select 1 from crm.campana c where c.evento_id = e.id and c.playbook is not null)
                        group by e.id, e.nombre
                        having min(d.fecha) <= :hoy
                        order by min(d.fecha) desc, e.nombre""", Tuple.class)
                .setParameter("hoy", hoy)
                .setMaxResults(1)
                .getResultList();
        return filas.stream().map(Tuple.class::cast)
                .map(t -> new EventoEmpezado(uuid(t.get(0)), texto(t.get(1))))
                .findFirst();
    }

    /** Personas distintas escaneadas en cualquiera de los días del evento. */
    @Transactional(readOnly = true)
    public long escaneados(UUID eventoId) {
        return numero(em.createNativeQuery("""
                        select count(distinct s.asistente_id)
                        from crm.escaneo s join crm.dia_evento d on d.id = s.dia_evento_id
                        where d.evento_id = :e""")
                .setParameter("e", eventoId)
                .getSingleResult());
    }

    /** Todos los registrados del evento, como los cuenta Métricas. */
    @Transactional(readOnly = true)
    public long registrados(UUID eventoId) {
        return numero(em.createNativeQuery("select count(*) from crm.asistente where evento_id = :e")
                .setParameter("e", eventoId)
                .getSingleResult());
    }

    @SuppressWarnings("unchecked")
    private List<Tuple> filas(String sql, Instant desde, Instant hasta) {
        Query q = em.createNativeQuery(sql, Tuple.class)
                .setParameter("d", desde.atOffset(ZoneOffset.UTC))
                .setParameter("h", hasta.atOffset(ZoneOffset.UTC));
        return q.getResultList().stream().map(Tuple.class::cast).toList();
    }

    private static long numero(Object v) {
        return v == null ? 0 : ((Number) v).longValue();
    }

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
