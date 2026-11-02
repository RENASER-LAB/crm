package com.renaser.crm.renaser_crm.interesados.infra;

import com.renaser.crm.renaser_crm.interesados.dominio.Consentimiento;
import com.renaser.crm.renaser_crm.interesados.dominio.Etapa;
import com.renaser.crm.renaser_crm.interesados.dominio.EstadoInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.EstadoMensaje;
import com.renaser.crm.renaser_crm.interesados.dominio.InteresMensaje;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** SQL de {@code interesado_landing} e {@code interes_mensaje} (V52). Sin reglas: solo leer y escribir. */
@Repository
public class RepositorioInteresados {

    /** Un celular con interesados esperando y la última vez que tocó cualquier landing. */
    public record Candidato(String telefono, Instant ultimaActividad) {
    }

    private static final String COLUMNAS = """
            id, telefono_normalizado, evento_id, nombre, etapa, dia, clave, campana_codigo, consentimiento_version,
            consentimiento_texto, consentimiento_en, consentimiento_ip, utm_source, utm_campaign, utm_content,
            ctwa_clid, estado, motivo, ultima_actividad, interes_mensaje_id, creado_en""";

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public RepositorioInteresados(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // ---------------------------------------------------------------- interesados

    public Optional<Interesado> porTelefonoYEvento(String telefono, UUID eventoId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.interesado_landing where telefono_normalizado = :t and evento_id = :e")
                .param("t", telefono).param("e", eventoId).query(this::interesado).optional();
    }

    public List<Interesado> porClave(String clave) {
        return jdbc.sql("select " + COLUMNAS + " from crm.interesado_landing where clave = :c")
                .param("c", clave).query(this::interesado).list();
    }

    public List<Interesado> esperandoSinMensaje(String telefono) {
        return jdbc.sql("select " + COLUMNAS + " from crm.interesado_landing where telefono_normalizado = :t"
                + " and estado = 'ESPERANDO' and interes_mensaje_id is null order by creado_en, id")
                .param("t", telefono).query(this::interesado).list();
    }

    public List<Interesado> delMensaje(UUID mensajeId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.interesado_landing where interes_mensaje_id = :m order by creado_en, id")
                .param("m", mensajeId).query(this::interesado).list();
    }

    public void insertar(Interesado i, Instant ahora) {
        jdbc.sql("""
                insert into crm.interesado_landing (id, telefono_normalizado, evento_id, nombre, etapa, dia, clave,
                  campana_codigo, consentimiento_version, consentimiento_texto, consentimiento_en, consentimiento_ip,
                  utm_source, utm_campaign, utm_content, ctwa_clid, estado, motivo, ultima_actividad,
                  interes_mensaje_id, creado_en, actualizado_en)
                values (:id, :t, :e, :nombre, :etapa, :dia, :clave, :campana, :cv, :ct, :ce, :ci, :us, :uc, :uco, :ctwa,
                  :estado, :motivo, :actividad, :mensaje, :creado, :ahora)
                """).param("id", i.id()).param("t", i.telefono()).param("e", i.eventoId()).param("nombre", i.nombre())
                .param("etapa", i.etapa().name()).param("dia", i.dia()).param("clave", i.clave())
                .param("campana", i.campanaCodigo()).param("cv", i.consentimiento().version())
                .param("ct", i.consentimiento().texto()).param("ce", ts(i.consentimiento().en()))
                .param("ci", i.consentimiento().ip()).param("us", i.origen().utmSource())
                .param("uc", i.origen().utmCampaign()).param("uco", i.origen().utmContent())
                .param("ctwa", i.origen().ctwaClid()).param("estado", i.estado().name()).param("motivo", i.motivo())
                .param("actividad", ts(i.ultimaActividad())).param("mensaje", i.interesMensajeId())
                .param("creado", ts(i.creadoEn())).param("ahora", ts(ahora)).update();
    }

    public void actualizar(Interesado i, Instant ahora) {
        jdbc.sql("""
                update crm.interesado_landing set nombre = :nombre, etapa = :etapa, dia = :dia, clave = :clave,
                  campana_codigo = :campana, consentimiento_version = :cv, consentimiento_texto = :ct,
                  consentimiento_en = :ce, consentimiento_ip = :ci, utm_source = :us, utm_campaign = :uc,
                  utm_content = :uco, ctwa_clid = :ctwa, estado = :estado, motivo = :motivo,
                  ultima_actividad = :actividad, interes_mensaje_id = :mensaje, actualizado_en = :ahora
                where id = :id
                """).param("id", i.id()).param("nombre", i.nombre()).param("etapa", i.etapa().name())
                .param("dia", i.dia()).param("clave", i.clave()).param("campana", i.campanaCodigo())
                .param("cv", i.consentimiento().version()).param("ct", i.consentimiento().texto())
                .param("ce", ts(i.consentimiento().en())).param("ci", i.consentimiento().ip())
                .param("us", i.origen().utmSource()).param("uc", i.origen().utmCampaign())
                .param("uco", i.origen().utmContent()).param("ctwa", i.origen().ctwaClid())
                .param("estado", i.estado().name()).param("motivo", i.motivo())
                .param("actividad", ts(i.ultimaActividad())).param("mensaje", i.interesMensajeId())
                .param("ahora", ts(ahora)).update();
    }

    /** Pasa de {@code desde} a {@code hacia} solo a los que siguen en {@code desde}; devuelve cuántos cambió. */
    public int cambiar(Collection<UUID> ids, EstadoInteresado desde, EstadoInteresado hacia, String motivo, Instant ahora) {
        if (ids.isEmpty()) {
            return 0;
        }
        return jdbc.sql("update crm.interesado_landing set estado = :hacia, motivo = :motivo, actualizado_en = :ahora"
                + " where id in (:ids) and estado = :desde")
                .param("hacia", hacia.name()).param("motivo", motivo).param("ahora", ts(ahora)).param("ids", ids)
                .param("desde", desde.name()).update();
    }

    public void asignarMensaje(Collection<UUID> ids, UUID mensajeId, Instant ahora) {
        jdbc.sql("update crm.interesado_landing set interes_mensaje_id = :m, actualizado_en = :ahora where id in (:ids)")
                .param("m", mensajeId).param("ahora", ts(ahora)).param("ids", ids).update();
    }

    public List<Candidato> candidatos(int lote) {
        return jdbc.sql("""
                select telefono_normalizado, max(ultima_actividad) as ultima from crm.interesado_landing
                group by telefono_normalizado
                having sum(case when estado = 'ESPERANDO' and interes_mensaje_id is null then 1 else 0 end) > 0
                order by max(ultima_actividad) limit :lote
                """).param("lote", lote)
                .query((rs, n) -> new Candidato(rs.getString(1), instante(rs, "ultima"))).list();
    }

    // ---------------------------------------------------------------- mensajes

    public void insertarMensaje(InteresMensaje m, Instant ahora) {
        jdbc.sql("""
                insert into crm.interes_mensaje (id, telefono_normalizado, nombre, cuenta_id, eventos, plantilla,
                  solicitud, estado, intentos, debido_en, proximo_intento_en, creado_en, actualizado_en)
                values (:id, :t, :nombre, :cuenta, :eventos, :plantilla, :solicitud, :estado, :intentos, :debido,
                  :proximo, :ahora, :ahora)
                """).param("id", m.id()).param("t", m.telefono()).param("nombre", m.nombre())
                .param("cuenta", m.cuentaId()).param("eventos", json.writeValueAsString(m.eventos()))
                .param("plantilla", m.plantilla()).param("solicitud", json.writeValueAsString(m.solicitud()))
                .param("estado", m.estado().name()).param("intentos", m.intentos()).param("debido", ts(m.debidoEn()))
                .param("proximo", ts(m.proximoIntentoEn())).param("ahora", ts(ahora)).update();
    }

    public Optional<InteresMensaje> mensaje(UUID id) {
        return jdbc.sql("select id, telefono_normalizado, nombre, cuenta_id, eventos, solicitud, estado, intentos,"
                + " debido_en, proximo_intento_en from crm.interes_mensaje where id = :id")
                .param("id", id).query(this::filaMensaje).optional();
    }

    public List<InteresMensaje> pendientes(Instant ahora, int lote) {
        return jdbc.sql("select id, telefono_normalizado, nombre, cuenta_id, eventos, solicitud, estado, intentos,"
                + " debido_en, proximo_intento_en from crm.interes_mensaje where estado = 'PENDIENTE'"
                + " and proximo_intento_en <= :ahora order by debido_en limit :lote")
                .param("ahora", ts(ahora)).param("lote", lote).query(this::filaMensaje).list();
    }

    /** Hay un mensaje (pedido o enviado) de esta persona por este número desde {@code desde}. */
    public boolean hayMensajeDesde(String telefono, UUID cuentaId, Instant desde) {
        String filtro = cuentaId == null ? "cuenta_id is null" : "cuenta_id = :c";
        var consulta = jdbc.sql("select count(*) from crm.interes_mensaje where telefono_normalizado = :t and "
                + filtro + " and creado_en > :desde and estado in ('PENDIENTE', 'ENVIADO')")
                .param("t", telefono).param("desde", ts(desde));
        if (cuentaId != null) {
            consulta = consulta.param("c", cuentaId);
        }
        return consulta.query(Long.class).single() > 0;
    }

    public void resolverMensaje(UUID id, EstadoMensaje estado, String resultado, String motivo, String envioId, Instant ahora) {
        jdbc.sql("update crm.interes_mensaje set estado = :estado, resultado = :resultado, motivo = :motivo,"
                + " envio_id = :envio, actualizado_en = :ahora where id = :id")
                .param("estado", estado.name()).param("resultado", resultado).param("motivo", motivo)
                .param("envio", envioId).param("ahora", ts(ahora)).param("id", id).update();
    }

    public void reintentar(UUID id, int intentos, Instant proximo, Instant ahora) {
        jdbc.sql("update crm.interes_mensaje set intentos = :n, proximo_intento_en = :p, actualizado_en = :ahora where id = :id")
                .param("n", intentos).param("p", ts(proximo)).param("ahora", ts(ahora)).param("id", id).update();
    }

    /** El calendario de contacto no lo deja salir ahora: queda pendiente y se reintenta desde {@code desde}. */
    public void reprogramar(UUID id, Instant desde, String motivo, Instant ahora) {
        jdbc.sql("update crm.interes_mensaje set debido_en = :d, proximo_intento_en = :d, motivo = :motivo,"
                + " actualizado_en = :ahora where id = :id")
                .param("d", ts(desde)).param("motivo", motivo).param("ahora", ts(ahora)).param("id", id).update();
    }

    /** La {@code entity_version} de la última respuesta aplicada; 0 si aún no contestó. */
    public long versionDeRespuesta(UUID id) {
        return jdbc.sql("select coalesce(respuesta_version, 0) from crm.interes_mensaje where id = :id")
                .param("id", id).query(Long.class).optional().orElse(0L);
    }

    public void anotarRespuesta(UUID id, String respuesta, long version, Instant ahora) {
        jdbc.sql("update crm.interes_mensaje set respuesta = :r, respuesta_version = :v, actualizado_en = :ahora where id = :id")
                .param("r", respuesta).param("v", version).param("ahora", ts(ahora)).param("id", id).update();
    }

    /** Un evento salió del mensaje antes de reintentar: la petición se rearma con los que quedan. */
    public void reemplazarSolicitud(UUID id, List<UUID> eventos, InteresAlBot.Solicitud solicitud, Instant ahora) {
        jdbc.sql("update crm.interes_mensaje set eventos = :e, plantilla = :p, solicitud = :s, actualizado_en = :ahora where id = :id")
                .param("e", json.writeValueAsString(eventos)).param("p", solicitud.plantilla().nombre())
                .param("s", json.writeValueAsString(solicitud)).param("ahora", ts(ahora)).param("id", id).update();
    }

    // ---------------------------------------------------------------- filas

    private Interesado interesado(ResultSet rs, int n) throws SQLException {
        return new Interesado(rs.getObject("id", UUID.class), rs.getString("telefono_normalizado"),
                rs.getObject("evento_id", UUID.class), rs.getString("nombre"), Etapa.valueOf(rs.getString("etapa")),
                rs.getObject("dia", LocalDate.class), rs.getString("clave"), rs.getString("campana_codigo"),
                new Consentimiento(rs.getString("consentimiento_version"), rs.getString("consentimiento_texto"),
                        instante(rs, "consentimiento_en"), rs.getString("consentimiento_ip")),
                new Interesado.Origen(rs.getString("utm_source"), rs.getString("utm_campaign"),
                        rs.getString("utm_content"), rs.getString("ctwa_clid")),
                EstadoInteresado.valueOf(rs.getString("estado")), rs.getString("motivo"),
                instante(rs, "ultima_actividad"), rs.getObject("interes_mensaje_id", UUID.class),
                instante(rs, "creado_en"));
    }

    private InteresMensaje filaMensaje(ResultSet rs, int n) throws SQLException {
        List<UUID> eventos = json.readValue(rs.getString("eventos"),
                json.getTypeFactory().constructCollectionType(List.class, UUID.class));
        return new InteresMensaje(rs.getObject("id", UUID.class), rs.getString("telefono_normalizado"),
                rs.getString("nombre"), rs.getObject("cuenta_id", UUID.class), eventos,
                json.readValue(rs.getString("solicitud"), InteresAlBot.Solicitud.class),
                EstadoMensaje.valueOf(rs.getString("estado")), rs.getInt("intentos"), instante(rs, "debido_en"),
                instante(rs, "proximo_intento_en"));
    }

    private static Instant instante(ResultSet rs, String columna) throws SQLException {
        OffsetDateTime valor = rs.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }

    private static OffsetDateTime ts(Instant instante) {
        // La base guarda microsegundos y redondea hacia arriba: truncar evita que «ahora» quede antes de lo que acaba de escribir.
        return instante == null ? null : instante.truncatedTo(java.time.temporal.ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
    }
}
