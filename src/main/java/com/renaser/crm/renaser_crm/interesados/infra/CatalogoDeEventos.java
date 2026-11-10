package com.renaser.crm.renaser_crm.interesados.infra;

import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Lo que este módulo necesita saber de otros por SQL, sin importarlos: el evento, sus días abiertos, su campaña y su
 * precio, el número que lo atiende (spec 025), si la persona ya es asistente o pidió la baja.
 */
@Repository
public class CatalogoDeEventos {

    private static final Logger log = LoggerFactory.getLogger(CatalogoDeEventos.class);

    public record EventoInfo(UUID id, String slug, String nombre, boolean publicado, ZoneId zona, int cierreRegistroMin) {
    }

    public record DiaInfo(LocalDate fecha, LocalTime inicio) {
        public LocalDateTime inicioLocal() {
            return LocalDateTime.of(fecha, inicio);
        }
    }

    /** {@code precio} es nulo si la campaña es gratuita. */
    public record CampanaInfo(String codigo, BigDecimal precio, String moneda) {
    }

    private final JdbcClient jdbc;
    private final EventConfigSource configuracion;

    public CatalogoDeEventos(JdbcClient jdbc, EventConfigSource configuracion) {
        this.jdbc = jdbc;
        this.configuracion = configuracion;
    }

    public Optional<EventoInfo> porSlug(String slug) {
        return jdbc.sql(SELECT_EVENTO + " where slug = :s").param("s", slug).query(this::evento).optional();
    }

    public Optional<EventoInfo> porId(UUID id) {
        return jdbc.sql(SELECT_EVENTO + " where id = :i").param("i", id).query(this::evento).optional();
    }

    /** El evento de la campaña (o variante) con ese código: sirve de respaldo cuando el evento pedido ya no tiene días. */
    public Optional<UUID> eventoDeLaCampana(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            return Optional.empty();
        }
        return jdbc.sql("select evento_id from crm.campana where codigo = :c union "
                + "select c.evento_id from crm.campana_variante v join crm.campana c on c.id = v.campana_id where v.codigo = :c")
                .param("c", codigo).query(UUID.class).list().stream().findFirst();
    }

    public List<DiaInfo> dias(UUID eventoId) {
        return jdbc.sql("select fecha, inicio from crm.dia_evento where evento_id = :e order by fecha")
                .param("e", eventoId)
                .query((rs, n) -> new DiaInfo(rs.getObject("fecha", LocalDate.class), rs.getObject("inicio", LocalTime.class)))
                .list();
    }

    /** Días con el registro abierto: ahora es antes del inicio menos {@code cierre_registro_min}, como en el intake. */
    public List<DiaInfo> diasAbiertos(EventoInfo evento, Instant ahora) {
        long cierre = 60L * cierreRegistroMin(evento);
        return dias(evento.id()).stream()
                .filter(d -> ahora.isBefore(d.inicioLocal().atZone(evento.zona()).toInstant().minusSeconds(cierre)))
                .toList();
    }

    /** La campaña activa por la que se ofrece el evento: la del código de la landing y, si no, la más antigua. */
    public Optional<CampanaInfo> campana(UUID eventoId, String codigoPreferido) {
        String preferido = eventoDeLaCampana(codigoPreferido).filter(eventoId::equals).isPresent() ? codigoPreferido : "";
        return jdbc.sql("""
                select c.codigo, c.acceso, c.precio, c.moneda from crm.campana c
                where c.evento_id = :e and c.estado = 'ACTIVA'
                order by case when c.codigo = :p or exists (select 1 from crm.campana_variante v
                                 where v.campana_id = c.id and v.codigo = :p) then 0 else 1 end, c.creado_en
                limit 1
                """).param("e", eventoId).param("p", preferido)
                .query((rs, n) -> new CampanaInfo(rs.getString("codigo"),
                        "PAGO".equals(rs.getString("acceso")) ? rs.getBigDecimal("precio") : null, rs.getString("moneda")))
                .optional();
    }

    /** El número del evento (spec 025, orden 0); vacío = el principal. */
    public Optional<UUID> cuentaDelEvento(UUID eventoId) {
        return jdbc.sql("select cuenta_id from crm.evento_numero where evento_id = :e and orden = 0")
                .param("e", eventoId).query(UUID.class).optional();
    }

    public boolean esAsistente(String telefono, UUID eventoId) {
        return jdbc.sql("select count(*) from crm.asistente where telefono_normalizado = :t and evento_id = :e")
                .param("t", telefono).param("e", eventoId).query(Long.class).single() > 0;
    }

    public boolean asistenteEnBaja(String telefono, UUID eventoId) {
        return jdbc.sql("select count(*) from crm.asistente where telefono_normalizado = :t and evento_id = :e and estado = 'BAJA'")
                .param("t", telefono).param("e", eventoId).query(Long.class).single() > 0;
    }

    public boolean telefonoSuprimido(String telefono) {
        return jdbc.sql("select count(*) from crm.supresion_global where telefono_normalizado = :t")
                .param("t", telefono).query(Long.class).single() > 0;
    }

    public Optional<AsistenteInfo> asistente(UUID asistenteId) {
        return jdbc.sql("select telefono_normalizado, evento_id from crm.asistente where id = :a").param("a", asistenteId)
                .query((rs, n) -> new AsistenteInfo(rs.getString(1), rs.getObject(2, UUID.class))).optional();
    }

    public record AsistenteInfo(String telefono, UUID eventoId) {
    }

    private static final String SELECT_EVENTO =
            "select id, slug, nombre, (publicado and archivado_en is null) as publicado, zona_horaria, cierre_registro_min from crm.evento";

    private EventoInfo evento(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new EventoInfo(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("nombre"),
                rs.getBoolean("publicado"), ZoneId.of(rs.getString("zona_horaria")), rs.getInt("cierre_registro_min"));
    }

    /** El vault manda; si la nota no se puede leer, vale lo que quedó en la fila del evento (igual que el intake). */
    private int cierreRegistroMin(EventoInfo evento) {
        try {
            return configuracion.load(evento.slug()).cierreRegistroMin();
        } catch (RuntimeException e) {
            log.debug("Sin nota de vault para {}: uso el valor de la base", evento.slug());
            return evento.cierreRegistroMin();
        }
    }
}
