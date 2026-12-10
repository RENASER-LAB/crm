package com.renaser.crm.renaser_crm.citas.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.citas.aplicacion.RepositorioDeCitas;
import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.Bloqueo;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.EstadoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.ModoDeCobro;
import com.renaser.crm.renaser_crm.citas.dominio.OrigenDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.TipoDeAviso;
import com.renaser.crm.renaser_crm.citas.dominio.Tramo;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** SQL de agendas, tramos, bloqueos, citas y avisos (V70). Sin reglas de negocio. */
@Repository
public class CitasJdbc implements RepositorioDeCitas {

    private static final String AGENDA = """
            select id, marca_id, evento_id, nombre, responsable, duracion_min, enlace_videollamada, cuenta_id, zona,
            anticipacion_horas, dias_adelante, aviso_largo_min, aviso_corto_min, texto_preparacion, preparacion_min_antes, frases,
            plantillas, textos, cobro_modo, precio, cobro_campana_id, google_calendario_id, activa, archivada_en, creada_en, actualizada_en, agente_solo_tras_evento
            from crm.agenda""";
    private static final String CITA = """
            select id, agenda_id, telefono_normalizado, nombre, inicio, fin, estado, origen, reagendada_de, clave_idempotencia,
            google_evento_id, creada_por, creada_en, actualizada_en, pago_pendiente from crm.cita""";
    private static final String AVISO = "select id, cita_id, tipo, enviar_en, estado, motivo, intentos, enviado_en from crm.cita_aviso";

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public CitasJdbc(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private Map<String, String> mapa(String texto) {
        Map<String, String> m = new LinkedHashMap<>();
        if (texto == null || texto.isBlank()) return m;
        JsonNode n = json.readTree(texto);
        n.properties().forEach(e -> {
            if (e.getValue().isString()) m.put(e.getKey(), e.getValue().asString());
        });
        return m;
    }

    private String texto(Map<String, String> m) {
        return json.writeValueAsString(m == null ? Map.of() : m);
    }

    private Agenda filaAgenda(ResultSet rs, int n) throws SQLException {
        Array arreglo = rs.getArray("frases");
        List<String> frases = new ArrayList<>();
        if (arreglo != null) for (Object o : (Object[]) arreglo.getArray()) if (o != null) frases.add(o.toString());
        int prep = rs.getInt("preparacion_min_antes");
        Integer preparacion = rs.wasNull() ? null : prep;
        return new Agenda(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getObject("evento_id", UUID.class),
                rs.getString("nombre"), rs.getString("responsable"), rs.getInt("duracion_min"), rs.getString("enlace_videollamada"),
                rs.getObject("cuenta_id", UUID.class), rs.getString("zona"), rs.getInt("anticipacion_horas"), rs.getInt("dias_adelante"),
                rs.getInt("aviso_largo_min"), rs.getInt("aviso_corto_min"), rs.getString("texto_preparacion"), preparacion, frases,
                mapa(rs.getString("plantillas")), mapa(rs.getString("textos")), ModoDeCobro.valueOf(rs.getString("cobro_modo")), rs.getBigDecimal("precio"),
                rs.getObject("cobro_campana_id", UUID.class), rs.getString("google_calendario_id"), rs.getBoolean("activa"),
                instante(rs, "archivada_en"), instante(rs, "creada_en"), instante(rs, "actualizada_en"), rs.getBoolean("agente_solo_tras_evento"));
    }

    private static Cita cita(ResultSet rs, int n) throws SQLException {
        return new Cita(rs.getObject("id", UUID.class), rs.getObject("agenda_id", UUID.class), rs.getString("telefono_normalizado"),
                rs.getString("nombre"), instante(rs, "inicio"), instante(rs, "fin"), EstadoDeCita.valueOf(rs.getString("estado")),
                OrigenDeCita.valueOf(rs.getString("origen")), rs.getObject("reagendada_de", UUID.class),
                rs.getString("clave_idempotencia"), rs.getString("google_evento_id"), rs.getString("creada_por"),
                instante(rs, "creada_en"), instante(rs, "actualizada_en"), rs.getBoolean("pago_pendiente"));
    }

    private static AvisoDeCita aviso(ResultSet rs, int n) throws SQLException {
        return new AvisoDeCita(rs.getObject("id", UUID.class), rs.getObject("cita_id", UUID.class),
                TipoDeAviso.valueOf(rs.getString("tipo")), instante(rs, "enviar_en"), AvisoDeCita.Estado.valueOf(rs.getString("estado")),
                rs.getString("motivo"), rs.getInt("intentos"), instante(rs, "enviado_en"));
    }

    // ------------------------------------------------------------------ agendas

    @Override
    public void insertarAgenda(Agenda a) {
        jdbc.sql("""
                insert into crm.agenda (id, marca_id, evento_id, nombre, responsable, duracion_min, enlace_videollamada, cuenta_id, zona,
                anticipacion_horas, dias_adelante, aviso_largo_min, aviso_corto_min, texto_preparacion, preparacion_min_antes, frases,
                plantillas, textos, cobro_modo, precio, cobro_campana_id, google_calendario_id, activa, archivada_en, creada_en, actualizada_en, agente_solo_tras_evento)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""")
                .params(a.id(), a.marcaId(), a.eventoId(), a.nombre(), a.responsable(), a.duracionMin(), a.enlaceVideollamada(),
                        a.cuentaId(), a.zona(), a.anticipacionHoras(), a.diasAdelante(), a.avisoLargoMin(), a.avisoCortoMin(),
                        a.textoPreparacion(), a.preparacionMinAntes(), a.frases().toArray(String[]::new), texto(a.plantillas()),
                        texto(a.textos()), a.cobroModo().name(), a.precio(), a.cobroCampanaId(), a.googleCalendarioId(), a.activa(),
                        ts(a.archivadaEn()), ts(a.creadaEn()), ts(a.actualizadaEn()), a.agenteSoloTrasEvento())
                .update();
    }

    @Override
    public void actualizarAgenda(Agenda a) {
        jdbc.sql("""
                update crm.agenda set evento_id = ?, nombre = ?, responsable = ?, duracion_min = ?, enlace_videollamada = ?, cuenta_id = ?,
                zona = ?, anticipacion_horas = ?, dias_adelante = ?, aviso_largo_min = ?, aviso_corto_min = ?, texto_preparacion = ?,
                preparacion_min_antes = ?, frases = ?, plantillas = ?, textos = ?, cobro_modo = ?, precio = ?, cobro_campana_id = ?,
                activa = ?, archivada_en = ?, actualizada_en = ?, agente_solo_tras_evento = ? where id = ?""")
                .params(a.eventoId(), a.nombre(), a.responsable(), a.duracionMin(), a.enlaceVideollamada(), a.cuentaId(), a.zona(),
                        a.anticipacionHoras(), a.diasAdelante(), a.avisoLargoMin(), a.avisoCortoMin(), a.textoPreparacion(),
                        a.preparacionMinAntes(), a.frases().toArray(String[]::new), texto(a.plantillas()), texto(a.textos()),
                        a.cobroModo().name(), a.precio(), a.cobroCampanaId(), a.activa(), ts(a.archivadaEn()), ts(a.actualizadaEn()),
                        a.agenteSoloTrasEvento(), a.id())
                .update();
    }

    @Override
    public Optional<Agenda> agenda(UUID id) {
        return jdbc.sql(AGENDA + " where id = ?").param(id).query(this::filaAgenda).optional();
    }

    @Override
    public List<Agenda> agendasDeMarca(UUID marcaId, boolean conArchivadas) {
        return jdbc.sql(AGENDA + " where marca_id = ?" + (conArchivadas ? "" : " and archivada_en is null") + " order by lower(nombre), id")
                .param(marcaId).query(this::filaAgenda).list();
    }

    @Override
    public List<Tramo> tramos(UUID agendaId) {
        return jdbc.sql("select id, dia_semana, desde, hasta from crm.agenda_tramo where agenda_id = ? order by dia_semana, desde")
                .param(agendaId).query((rs, n) -> new Tramo(rs.getObject("id", UUID.class), rs.getInt("dia_semana"),
                        rs.getObject("desde", LocalTime.class), rs.getObject("hasta", LocalTime.class))).list();
    }

    @Override
    public void reemplazarTramos(UUID agendaId, List<Tramo> tramos) {
        jdbc.sql("delete from crm.agenda_tramo where agenda_id = ?").param(agendaId).update();
        for (Tramo t : tramos) {
            jdbc.sql("insert into crm.agenda_tramo (id, agenda_id, dia_semana, desde, hasta) values (?,?,?,?,?)")
                    .params(t.id(), agendaId, t.diaSemana(), t.desde(), t.hasta()).update();
        }
    }

    @Override
    public List<Bloqueo> bloqueos(UUID agendaId) {
        return jdbc.sql("select id, desde, hasta, motivo from crm.agenda_bloqueo where agenda_id = ? order by desde")
                .param(agendaId).query((rs, n) -> new Bloqueo(rs.getObject("id", UUID.class), instante(rs, "desde"),
                        instante(rs, "hasta"), rs.getString("motivo"))).list();
    }

    @Override
    public void insertarBloqueo(UUID agendaId, Bloqueo b) {
        jdbc.sql("insert into crm.agenda_bloqueo (id, agenda_id, desde, hasta, motivo) values (?,?,?,?,?)")
                .params(b.id(), agendaId, ts(b.desde()), ts(b.hasta()), b.motivo()).update();
    }

    @Override
    public boolean quitarBloqueo(UUID agendaId, UUID bloqueoId) {
        return jdbc.sql("delete from crm.agenda_bloqueo where id = ? and agenda_id = ?").params(bloqueoId, agendaId).update() > 0;
    }

    @Override
    public void guardarGoogle(UUID agendaId, String calendarioId, String refrescoCifrado, Instant ahora) {
        jdbc.sql("update crm.agenda set google_calendario_id = ?, google_refresco_cifrado = ?, google_conectado_en = ?,"
                + " actualizada_en = ? where id = ?")
                .params(calendarioId, refrescoCifrado, calendarioId == null ? null : ts(ahora), ts(ahora), agendaId).update();
    }

    @Override
    public Optional<String> refrescoCifrado(UUID agendaId) {
        return jdbc.sql("select google_refresco_cifrado from crm.agenda where id = ?").param(agendaId).query(String.class).optional()
                .filter(s -> !s.isBlank());
    }

    // ------------------------------------------------------------------ citas

    @Override
    public void insertarCita(Cita c) {
        jdbc.sql("""
                insert into crm.cita (id, agenda_id, telefono_normalizado, nombre, inicio, fin, estado, origen, reagendada_de,
                clave_idempotencia, google_evento_id, horario_clave, creada_por, creada_en, actualizada_en, pago_pendiente)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""")
                .params(c.id(), c.agendaId(), c.telefono(), c.nombre(), ts(c.inicio()), ts(c.fin()), c.estado().name(),
                        c.origen().name(), c.reagendadaDe(), c.claveIdempotencia(), c.googleEventoId(),
                        c.estado() == EstadoDeCita.AGENDADA ? Cita.horarioClave(c.agendaId(), c.inicio()) : null, c.creadaPor(),
                        ts(c.creadaEn()), ts(c.actualizadaEn()), c.pagoPendiente())
                .update();
    }

    @Override
    public Optional<Cita> cita(UUID id) {
        return jdbc.sql(CITA + " where id = ?").param(id).query(CitasJdbc::cita).optional();
    }

    @Override
    public Optional<Cita> citaPorClave(String clave) {
        return jdbc.sql(CITA + " where clave_idempotencia = ?").param(clave).query(CitasJdbc::cita).optional();
    }

    @Override
    public List<Cita> agendadasDesde(UUID agendaId, Instant desde) {
        return jdbc.sql(CITA + " where agenda_id = ? and estado = 'AGENDADA' and fin > ?").params(agendaId, ts(desde))
                .query(CitasJdbc::cita).list();
    }

    @Override
    public Optional<Cita> futuraAgendada(UUID agendaId, String telefono, Instant ahora) {
        return jdbc.sql(CITA + " where agenda_id = ? and telefono_normalizado = ? and estado = 'AGENDADA' and inicio > ? order by inicio")
                .params(agendaId, telefono, ts(ahora)).query(CitasJdbc::cita).list().stream().findFirst();
    }

    @Override
    public List<Cita> deAgenda(UUID agendaId, Instant desde, Instant hasta, EstadoDeCita estado) {
        StringBuilder sql = new StringBuilder(CITA + " where agenda_id = :agenda");
        if (desde != null) sql.append(" and inicio >= :desde");
        if (hasta != null) sql.append(" and inicio < :hasta");
        if (estado != null) sql.append(" and estado = :estado");
        sql.append(" order by inicio, id");
        var q = jdbc.sql(sql.toString()).param("agenda", agendaId);
        if (desde != null) q = q.param("desde", ts(desde));
        if (hasta != null) q = q.param("hasta", ts(hasta));
        if (estado != null) q = q.param("estado", estado.name());
        return q.query(CitasJdbc::cita).list();
    }

    @Override
    public List<Cita> dePersona(String telefono) {
        return jdbc.sql(CITA + " where telefono_normalizado = ? order by inicio desc").param(telefono).query(CitasJdbc::cita).list();
    }

    @Override
    public void cambiarEstado(UUID citaId, EstadoDeCita estado, Instant ahora) {
        jdbc.sql("update crm.cita set estado = ?, horario_clave = case when ? = 'AGENDADA' then horario_clave else null end,"
                + " actualizada_en = ? where id = ?").params(estado.name(), estado.name(), ts(ahora), citaId).update();
    }

    @Override
    public void guardarGoogleEvento(UUID citaId, String eventoId) {
        jdbc.sql("update crm.cita set google_evento_id = ? where id = ?").params(eventoId, citaId).update();
    }

    // ------------------------------------------------------------------ avisos

    @Override
    public boolean insertarAviso(AvisoDeCita a) {
        if (jdbc.sql("select count(*) from crm.cita_aviso where cita_id = ? and tipo = ?").params(a.citaId(), a.tipo().name())
                .query(Long.class).single() > 0) return false;
        jdbc.sql("insert into crm.cita_aviso (id, cita_id, tipo, enviar_en, estado, motivo, intentos, enviado_en) values (?,?,?,?,?,?,?,?)")
                .params(a.id(), a.citaId(), a.tipo().name(), ts(a.enviarEn()), a.estado().name(), a.motivo(), a.intentos(),
                        ts(a.enviadoEn())).update();
        return true;
    }

    @Override
    public List<AvisoDeCita> avisosDeCita(UUID citaId) {
        return jdbc.sql(AVISO + " where cita_id = ? order by enviar_en, tipo").param(citaId).query(CitasJdbc::aviso).list();
    }

    @Override
    public Optional<AvisoDeCita> aviso(UUID id) {
        return jdbc.sql(AVISO + " where id = ?").param(id).query(CitasJdbc::aviso).optional();
    }

    @Override
    public List<AvisoDeCita> pendientesHasta(Instant ahora, int limite) {
        return jdbc.sql(AVISO + " where estado = 'PENDIENTE' and enviar_en <= ? order by enviar_en, id limit " + limite)
                .param(ts(ahora)).query(CitasJdbc::aviso).list();
    }

    @Override
    public void cancelarPendientes(UUID citaId, String motivo) {
        jdbc.sql("update crm.cita_aviso set estado = 'CANCELADO', motivo = ? where cita_id = ? and estado = 'PENDIENTE'")
                .params(motivo, citaId).update();
    }

    @Override
    public void marcarAviso(UUID avisoId, AvisoDeCita.Estado estado, String motivo, int intentos, Instant enviadoEn, Instant enviarEn) {
        jdbc.sql("update crm.cita_aviso set estado = ?, motivo = ?, intentos = ?, enviado_en = ?, enviar_en = ? where id = ?")
                .params(estado.name(), motivo, intentos, ts(enviadoEn), ts(enviarEn), avisoId).update();
    }
}
