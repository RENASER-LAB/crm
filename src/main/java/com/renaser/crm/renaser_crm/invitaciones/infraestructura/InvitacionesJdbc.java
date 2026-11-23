package com.renaser.crm.renaser_crm.invitaciones.infraestructura;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL de {@code invitacion} (V66) y lo que este módulo lee de otros por SQL, sin importarlos: el evento, su día, su
 * campaña, sus números, los inscritos y las bajas. Sin reglas: solo leer y escribir.
 */
@Repository
public class InvitacionesJdbc {

    public record EventoDatos(UUID id, String nombre, ZoneId zona) {
    }

    /** {@code precio} es nulo si la campaña es gratuita. */
    public record CampanaDatos(String codigo, BigDecimal precio, String moneda) {
    }

    public record NumeroDatos(UUID cuentaId, String numeroVisible) {
    }

    /** @param creadoEn fijo para siempre: es el {@code aceptado_en} de la evidencia, así el reintento pesa igual en el bot */
    public record Pendiente(UUID id, UUID eventoId, String telefono, String nombre, UUID cuentaId, String campanaCodigo,
                            Instant creadoEn) {
    }

    public record Conteo(int enviadas, int yaConversaban, int fuera, int dijeronSi, int pendientes) {
        public int total() {
            return enviadas + yaConversaban + fuera + pendientes;
        }
    }

    public record DeLaRespuesta(UUID eventoId, String telefono, Long version) {
    }

    private final JdbcClient jdbc;
    private final boolean postgres;

    public InvitacionesJdbc(JdbcClient jdbc, javax.sql.DataSource origen) throws java.sql.SQLException {
        this.jdbc = jdbc;
        try (var con = origen.getConnection()) {
            postgres = con.getMetaData().getDatabaseProductName().equals("PostgreSQL");
        }
    }

    // ------------------------------------------------------------------ el evento

    public Optional<EventoDatos> evento(UUID eventoId) {
        return jdbc.sql("select id, nombre, zona_horaria from crm.evento where id = :e").param("e", eventoId)
                .query((rs, n) -> new EventoDatos(rs.getObject("id", UUID.class), rs.getString("nombre"),
                        ZoneId.of(rs.getString("zona_horaria")))).optional();
    }

    /** La campaña ACTIVA con código por la que se invita: la más antigua. */
    public Optional<CampanaDatos> campanaActiva(UUID eventoId) {
        return jdbc.sql("""
                select codigo, acceso, precio, moneda from crm.campana
                where evento_id = :e and estado = 'ACTIVA' and codigo is not null and codigo <> ''
                order by creado_en limit 1
                """).param("e", eventoId).query(this::campana).optional();
    }

    /** La campaña con ese código si sigue ACTIVA y es del evento. */
    public Optional<CampanaDatos> campanaActivaPorCodigo(UUID eventoId, String codigo) {
        return jdbc.sql("select codigo, acceso, precio, moneda from crm.campana where evento_id = :e and codigo = :c and estado = 'ACTIVA'")
                .param("e", eventoId).param("c", codigo).query(this::campana).optional();
    }

    private CampanaDatos campana(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new CampanaDatos(rs.getString("codigo"),
                "PAGO".equals(rs.getString("acceso")) ? rs.getBigDecimal("precio") : null, rs.getString("moneda"));
    }

    /** El primer día del evento que todavía no empezó. */
    public Optional<LocalDateTime> proximoDia(EventoDatos evento, Instant ahora) {
        return jdbc.sql("select fecha, inicio from crm.dia_evento where evento_id = :e order by fecha")
                .param("e", evento.id())
                .query((rs, n) -> LocalDateTime.of(rs.getObject("fecha", LocalDate.class), rs.getObject("inicio", LocalTime.class)))
                .list().stream().filter(d -> d.atZone(evento.zona()).toInstant().isAfter(ahora)).findFirst();
    }

    /** Los números del evento en su orden; vacío = el principal. */
    public List<NumeroDatos> numeros(UUID eventoId) {
        return jdbc.sql("select cuenta_id, numero_visible from crm.evento_numero where evento_id = :e order by orden")
                .param("e", eventoId)
                .query((rs, n) -> new NumeroDatos(rs.getObject("cuenta_id", UUID.class), rs.getString("numero_visible")))
                .list();
    }

    // ------------------------------------------------------------------ quién queda fuera

    public Set<String> inscritos(UUID eventoId) {
        return new HashSet<>(jdbc.sql("select telefono_normalizado from crm.asistente where evento_id = :e")
                .param("e", eventoId).query(String.class).list());
    }

    /** Baja en el CRM: en cualquier evento ({@code asistente.estado = BAJA}) o la lista global. */
    public Set<String> bajas() {
        Set<String> bajas = new HashSet<>(jdbc.sql("select telefono_normalizado from crm.asistente where estado = 'BAJA'")
                .query(String.class).list());
        bajas.addAll(jdbc.sql("select telefono_normalizado from crm.supresion_global").query(String.class).list());
        return bajas;
    }

    public boolean tieneBaja(String telefono) {
        return jdbc.sql("select count(*) from crm.supresion_global where telefono_normalizado = :t").param("t", telefono)
                .query(Long.class).single() > 0
                || jdbc.sql("select count(*) from crm.asistente where telefono_normalizado = :t and estado = 'BAJA'")
                .param("t", telefono).query(Long.class).single() > 0;
    }

    public boolean estaInscrito(UUID eventoId, String telefono) {
        return jdbc.sql("select count(*) from crm.asistente where evento_id = :e and telefono_normalizado = :t")
                .param("e", eventoId).param("t", telefono).query(Long.class).single() > 0;
    }

    public Set<String> invitados(UUID eventoId) {
        return new HashSet<>(jdbc.sql("select telefono_normalizado from crm.invitacion where evento_id = :e")
                .param("e", eventoId).query(String.class).list());
    }

    // ------------------------------------------------------------------ invitaciones

    /**
     * {@code ON CONFLICT DO NOTHING} en PostgreSQL: un repetido no aborta nada. H2 (las pruebas) no lo entiende: ahí se
     * inserta solo si no existe, que basta sin concurrencia (la restricción UNIQUE sigue protegiendo en producción).
     *
     * @return {@code true} si la fila se escribió; {@code false} si esa persona ya tenía invitación a ese evento
     */
    public boolean insertar(UUID id, UUID eventoId, String telefono, String nombre, UUID cuentaId, String campana,
                            Instant ahora) {
        if (postgres) {
            return jdbc.sql("""
                    insert into crm.invitacion (id, evento_id, telefono_normalizado, nombre, cuenta_id, campana_codigo,
                      estado, creado_en, actualizado_en)
                    values (?, ?, ?, ?, ?, ?, 'PENDIENTE', ?, ?)
                    on conflict (evento_id, telefono_normalizado) do nothing
                    """).params(id, eventoId, telefono, nombre, cuentaId, campana, ts(ahora), ts(ahora)).update() > 0;
        }
        return jdbc.sql("""
                insert into crm.invitacion (id, evento_id, telefono_normalizado, nombre, cuenta_id, campana_codigo,
                  estado, creado_en, actualizado_en)
                select ?, ?, ?, ?, ?, ?, 'PENDIENTE', ?, ? where not exists
                  (select 1 from crm.invitacion where evento_id = ? and telefono_normalizado = ?)
                """).params(id, eventoId, telefono, nombre, cuentaId, campana, ts(ahora), ts(ahora), eventoId, telefono)
                .update() > 0;
    }

    /** Las PENDIENTE a las que ya les toca (sin fecha de reintento o vencida), las más antiguas primero. */
    public List<Pendiente> pendientes(Instant ahora, int limite) {
        return jdbc.sql("""
                select id, evento_id, telefono_normalizado, nombre, cuenta_id, campana_codigo, creado_en from crm.invitacion
                where estado = 'PENDIENTE' and (reintentar_desde is null or reintentar_desde <= :ahora)
                order by creado_en, id limit :limite
                """).param("ahora", ts(ahora)).param("limite", limite)
                .query((rs, n) -> new Pendiente(rs.getObject("id", UUID.class), rs.getObject("evento_id", UUID.class),
                        rs.getString("telefono_normalizado"), rs.getString("nombre"), rs.getObject("cuenta_id", UUID.class),
                        rs.getString("campana_codigo"), rs.getTimestamp("creado_en").toInstant())).list();
    }

    public void enviada(UUID id, String resultado, String envioId, Instant ahora) {
        jdbc.sql("""
                update crm.invitacion set estado = 'ENVIADA', resultado = :r, motivo = null, envio_id = :s,
                  reintentar_desde = null, actualizado_en = :a where id = :id
                """).param("r", resultado).param("s", envioId).param("a", ts(ahora)).param("id", id).update();
    }

    public void noEnviada(UUID id, String resultado, String motivo, Instant ahora) {
        jdbc.sql("""
                update crm.invitacion set estado = 'NO_ENVIADA', resultado = :r, motivo = :m, reintentar_desde = null,
                  actualizado_en = :a where id = :id
                """).param("r", resultado).param("m", motivo).param("a", ts(ahora)).param("id", id).update();
    }

    /** Sigue PENDIENTE pero no antes de {@code desde} (calendario de contacto del bot). */
    public void reprogramar(UUID id, Instant desde, String motivo, Instant ahora) {
        jdbc.sql("update crm.invitacion set reintentar_desde = :d, motivo = :m, actualizado_en = :a where id = :id")
                .param("d", ts(desde)).param("m", motivo).param("a", ts(ahora)).param("id", id).update();
    }

    public Conteo conteo(UUID eventoId) {
        return jdbc.sql("""
                select
                  coalesce(sum(case when estado = 'ENVIADA' then 1 else 0 end), 0) as enviadas,
                  coalesce(sum(case when estado = 'NO_ENVIADA' and resultado = 'OMITIDO_YA_CONVERSA' then 1 else 0 end), 0) as ya,
                  coalesce(sum(case when estado = 'NO_ENVIADA' and (resultado is null or resultado <> 'OMITIDO_YA_CONVERSA')
                                    then 1 else 0 end), 0) as fuera,
                  coalesce(sum(case when respondio = 'SI' then 1 else 0 end), 0) as si,
                  coalesce(sum(case when estado = 'PENDIENTE' then 1 else 0 end), 0) as pendientes
                from crm.invitacion where evento_id = :e
                """).param("e", eventoId)
                .query((rs, n) -> new Conteo(rs.getInt("enviadas"), rs.getInt("ya"), rs.getInt("fuera"), rs.getInt("si"),
                        rs.getInt("pendientes"))).single();
    }

    // ------------------------------------------------------------------ la respuesta de la persona

    public Optional<DeLaRespuesta> paraResponder(UUID id) {
        return jdbc.sql("select evento_id, telefono_normalizado, respuesta_version from crm.invitacion where id = :id")
                .param("id", id).query((rs, n) -> new DeLaRespuesta(rs.getObject("evento_id", UUID.class),
                        rs.getString("telefono_normalizado"), (Long) rs.getObject("respuesta_version"))).optional();
    }

    public void anotarRespuesta(UUID id, String respuesta, long version, Instant ahora) {
        jdbc.sql("update crm.invitacion set respondio = :r, respuesta_version = :v, actualizado_en = :a where id = :id")
                .param("r", respuesta).param("v", version).param("a", ts(ahora)).param("id", id).update();
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
