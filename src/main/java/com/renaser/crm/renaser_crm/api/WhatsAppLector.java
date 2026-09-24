package com.renaser.crm.renaser_crm.api;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lee {@code crm.conversacion} y {@code crm.mensaje} con SQL, no por sus entidades.
 *
 * <p><b>Dos motivos, y ninguno es capricho.</b>
 *
 * <p>El primero lo impone la arquitectura: {@code EstructuraModulithTest} prohíbe que {@code api}
 * dependa de tipos no expuestos de {@code whatsapp}, y sus repositorios y entidades lo son. Un
 * {@code import} de {@code ConversacionRepository} desde aquí rompe esa prueba.
 *
 * <p>El segundo es que {@code MensajeEntity} expone {@code getId()} y setters, y nada más: está
 * escrita para el camino de escritura del módulo. Leer {@code texto}, {@code direccion} o
 * {@code plantilla} desde ella exigiría añadirle captadores, y {@code whatsapp/} es de Persona 1.
 *
 * <p>El coste de esta salida es quedar acoplado a los nombres de columna: si alguien renombra una,
 * esto falla en tiempo de ejecución y no al compilar. Por eso el mapeo está en un solo sitio y con
 * los nombres a la vista. La alternativa limpia —que P1 exponga un puerto de lectura desde su
 * módulo— es mejor a medio plazo y queda propuesta.
 */
@Component
public class WhatsAppLector {

    /** Una fila de {@code crm.mensaje}, ya convertida a tipos de Java. */
    public record Fila(UUID id, UUID conversacionId, String direccion, String tipo, String texto,
                       String plantilla, String botonId, String flowId, String flowDatos,
                       String estado, String motivo, String params, Instant creadoEn) {
    }

    /** Una fila de {@code crm.conversacion}. */
    public record Conversacion(UUID id, String telefonoNormalizado, UUID asistenteId,
                               Instant ultimoEntranteEn, Instant ultimoSalienteEn,
                               Instant creadoEn) {
    }

    private static final String CONVERSACIONES = """
            select id, telefono_normalizado, asistente_id,
                   ultimo_entrante_en, ultimo_saliente_en, creado_en
            from crm.conversacion""";

    private static final String COLUMNAS = """
            select id, conversacion_id, direccion, tipo, texto, plantilla,
                   boton_id, flow_id, flow_datos, estado, motivo, params, creado_en
            from crm.mensaje""";

    @PersistenceContext
    private EntityManager em;

    /** Todos los mensajes de una conversación, del más antiguo al más reciente. */
    @Transactional(readOnly = true)
    public List<Fila> deConversacion(UUID conversacionId) {
        List<?> filas = em.createNativeQuery(
                        COLUMNAS + " where conversacion_id = :c order by creado_en", Tuple.class)
                .setParameter("c", conversacionId)
                .getResultList();
        return filas.stream().map(t -> fila((Tuple) t)).toList();
    }

    /**
     * Todos los mensajes agrupados por conversación, para pintar la lista de un tirón.
     *
     * <p>Una consulta para toda la lista en vez de una por conversación: con decenas de hilos la
     * diferencia no se nota, pero el patrón por fila degrada mal y aquí no cuesta nada evitarlo.
     */
    @Transactional(readOnly = true)
    public Map<UUID, List<Fila>> porConversacion() {
        List<?> filas = em.createNativeQuery(COLUMNAS + " order by creado_en", Tuple.class)
                .getResultList();
        return filas.stream()
                .map(t -> fila((Tuple) t))
                .filter(f -> f.conversacionId() != null)
                .collect(Collectors.groupingBy(Fila::conversacionId));
    }

    /**
     * Los salientes que escribió una persona del equipo desde la consola.
     *
     * <p>{@code mensaje} no guarda quién lo mandó; {@code whatsapp_outbox.origen} sí. Se unen por
     * {@code provider_message_id}, que solo tienen los envíos que salieron —justo los que cuentan
     * como respuesta—. Un saliente sin pareja (el bot, la agenda, o uno que no salió) no es del
     * equipo.
     */
    @Transactional(readOnly = true)
    public java.util.Set<UUID> mensajesDelEquipo() {
        List<?> filas = em.createNativeQuery("""
                        select m.id from crm.mensaje m
                        join crm.whatsapp_outbox o on o.provider_message_id = m.provider_message_id
                        where m.direccion = 'SALIENTE' and o.origen = 'CONSOLA'""")
                .getResultList();
        return filas.stream().map(this::uuid).collect(Collectors.toSet());
    }

    /** Todas las conversaciones. Son decenas: no hace falta paginar en SQL. */
    @Transactional(readOnly = true)
    public List<Conversacion> conversaciones() {
        List<?> filas = em.createNativeQuery(CONVERSACIONES, Tuple.class).getResultList();
        return filas.stream().map(t -> conversacion((Tuple) t)).toList();
    }

    /** Una conversación por su id, o vacío si no existe. */
    @Transactional(readOnly = true)
    public java.util.Optional<Conversacion> conversacion(UUID id) {
        List<?> filas = em.createNativeQuery(CONVERSACIONES + " where id = :i", Tuple.class)
                .setParameter("i", id)
                .getResultList();
        return filas.stream().findFirst().map(t -> conversacion((Tuple) t));
    }

    private Conversacion conversacion(Tuple t) {
        return new Conversacion(uuid(t.get(0)), texto(t.get(1)), uuid(t.get(2)),
                instante(t.get(3)), instante(t.get(4)), instante(t.get(5)));
    }

    private Fila fila(Tuple t) {
        return new Fila(uuid(t.get(0)), uuid(t.get(1)), texto(t.get(2)), texto(t.get(3)),
                texto(t.get(4)), texto(t.get(5)), texto(t.get(6)), texto(t.get(7)),
                texto(t.get(8)), texto(t.get(9)), texto(t.get(10)), texto(t.get(11)),
                instante(t.get(12)));
    }

    /** Postgres da {@code UUID}; H2, en una consulta nativa, los 16 bytes crudos. */
    private UUID uuid(Object v) {
        if (v instanceof byte[] b && b.length == 16) {
            java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(b);
            return new UUID(bytes.getLong(), bytes.getLong());
        }
        return v == null ? null : v instanceof UUID u ? u : UUID.fromString(v.toString());
    }

    private String texto(Object v) {
        return v == null ? null : v.toString();
    }

    /** El driver devuelve {@code timestamptz} como {@link OffsetDateTime} o {@link Instant}. */
    private Instant instante(Object v) {
        return switch (v) {
            case null -> null;
            case Instant i -> i;
            case OffsetDateTime o -> o.toInstant();
            case java.sql.Timestamp ts -> ts.toInstant();
            default -> null;
        };
    }
}
