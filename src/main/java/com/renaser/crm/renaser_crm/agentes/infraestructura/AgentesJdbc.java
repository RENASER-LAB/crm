package com.renaser.crm.renaser_crm.agentes.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.agentes.aplicacion.RepositorioDeAgentes;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ReporteVista;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ReporteVista.DecisionVista;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ReporteVista.PropuestaVista;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ReporteVista.ValidacionVista;
import com.renaser.crm.renaser_crm.agentes.dominio.EstadoTarea;
import com.renaser.crm.renaser_crm.agentes.dominio.Regla;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.agentes.dominio.Tarea;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL de las tablas de agentes (V56). Sin reglas de negocio: eso vive en {@code dominio} y {@code aplicacion}. */
@Repository
public class AgentesJdbc implements RepositorioDeAgentes {

    private static final String TAREA = "select t.id, t.alcance_tipo, t.alcance_id, t.desde, t.hasta, t.estado, t.motivo,"
            + " t.intentos, t.regenerar, t.creada_en, t.actualizada_en from crm.agente_tarea t";

    private final JdbcClient jdbc;

    public AgentesJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime ts(Instant i) {
        return i == null ? null : OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    // ------------------------------------------------------------------ tareas

    private Tarea mapearTarea(ResultSet rs, int n) throws SQLException {
        return new Tarea(rs.getObject("id", UUID.class), rs.getString("alcance_tipo"), rs.getObject("alcance_id", UUID.class),
                rs.getObject("desde", LocalDate.class), rs.getObject("hasta", LocalDate.class),
                EstadoTarea.valueOf(rs.getString("estado")), rs.getString("motivo"), rs.getInt("intentos"),
                rs.getBoolean("regenerar"), instante(rs, "creada_en"), instante(rs, "actualizada_en"));
    }

    @Override
    public Optional<Tarea> tarea(UUID id) {
        return jdbc.sql(TAREA + " where t.id = :id").param("id", id).query(this::mapearTarea).optional();
    }

    @Override
    public Optional<Tarea> tareaPorClave(String alcanceTipo, UUID alcanceId, LocalDate desde) {
        return jdbc.sql(TAREA + " where t.tipo = 'PROYECTO' and t.alcance_tipo = :tipo and t.alcance_id = :id"
                + " and t.desde = :desde").param("tipo", alcanceTipo).param("id", alcanceId).param("desde", desde)
                .query(this::mapearTarea).optional();
    }

    @Override
    public Creada crearTarea(Tarea n) {
        // «No existe» en vez de capturar la violación de la clave única: en PostgreSQL esa excepción aborta la
        // transacción de quien llama.
        int filas = jdbc.sql("""
                insert into crm.agente_tarea (id, tipo, alcance_tipo, alcance_id, desde, hasta, estado, motivo, intentos,
                  regenerar, creada_en, actualizada_en)
                select :id, 'PROYECTO', :tipo, :alcance, :desde, :hasta, :estado, :motivo, 0, false, :ahora, :ahora
                where not exists (select 1 from crm.agente_tarea where tipo = 'PROYECTO' and alcance_tipo = :tipo
                  and alcance_id = :alcance and desde = :desde)
                """).param("id", n.id()).param("tipo", n.alcanceTipo()).param("alcance", n.alcanceId())
                .param("desde", n.desde()).param("hasta", n.hasta()).param("estado", n.estado().name())
                .param("motivo", n.motivo()).param("ahora", ts(n.creadaEn())).update();
        Tarea guardada = tareaPorClave(n.alcanceTipo(), n.alcanceId(), n.desde()).orElseThrow();
        return new Creada(guardada, filas == 1);
    }

    @Override
    public List<Tarea> tareasDelAlcance(String alcanceTipo, UUID alcanceId) {
        return jdbc.sql(TAREA + " where t.alcance_tipo = :tipo and t.alcance_id = :id order by t.desde desc")
                .param("tipo", alcanceTipo).param("id", alcanceId).query(this::mapearTarea).list();
    }

    @Override
    public Optional<Tarea> siguientePendiente() {
        return jdbc.sql(TAREA + " where t.estado = 'PENDIENTE' order by t.actualizada_en, t.id limit 1")
                .query(this::mapearTarea).optional();
    }

    @Override
    public boolean reclamar(UUID id, Instant ahora) {
        return jdbc.sql("update crm.agente_tarea set estado = 'EN_CURSO', intentos = intentos + 1, motivo = null,"
                + " actualizada_en = :ahora where id = :id and estado = 'PENDIENTE'")
                .param("id", id).param("ahora", ts(ahora)).update() == 1;
    }

    @Override
    public boolean cambiarEstado(UUID id, EstadoTarea desde, EstadoTarea hacia, String motivo, Instant ahora) {
        desde.pasarA(hacia);
        return jdbc.sql("update crm.agente_tarea set estado = :hacia, motivo = :motivo, actualizada_en = :ahora,"
                + " regenerar = case when :limpiar then false else regenerar end where id = :id and estado = :desde")
                .param("id", id).param("hacia", hacia.name()).param("motivo", motivo).param("ahora", ts(ahora))
                .param("limpiar", hacia == EstadoTarea.LISTA).param("desde", desde.name()).update() == 1;
    }

    @Override
    public boolean reencolar(UUID id, boolean regenerar, Instant ahora) {
        return jdbc.sql("update crm.agente_tarea set estado = 'PENDIENTE', motivo = null, actualizada_en = :ahora,"
                + " regenerar = case when :regenerar then true else regenerar end"
                + " where id = :id and estado in ('LISTA', 'FALLIDA', 'PAUSADA_POR_TOPE')")
                .param("id", id).param("regenerar", regenerar).param("ahora", ts(ahora)).update() == 1;
    }

    @Override
    public List<Tarea> enCursoDesde(Instant antes) {
        return jdbc.sql(TAREA + " where t.estado = 'EN_CURSO' and t.actualizada_en < :antes")
                .param("antes", ts(antes)).query(this::mapearTarea).list();
    }

    // ------------------------------------------------------------------ contexto y propuestas

    @Override
    public void guardarContexto(UUID id, UUID tareaId, String contenido, String huella, String versionInstrucciones,
                                Instant ahora) {
        jdbc.sql("insert into crm.agente_contexto (id, tarea_id, contenido, huella, instrucciones_version, creado_en)"
                + " values (:id, :tarea, :contenido, :huella, :version, :ahora)")
                .param("id", id).param("tarea", tareaId).param("contenido", contenido).param("huella", huella)
                .param("version", versionInstrucciones).param("ahora", ts(ahora)).update();
    }

    @Override
    public Optional<String> huellaDeLaUltimaPropuesta(UUID tareaId) {
        return jdbc.sql("select c.huella from crm.agente_propuesta p join crm.agente_contexto c on c.id = p.contexto_id"
                + " where p.tarea_id = :t order by p.creada_en desc limit 1")
                .param("t", tareaId).query(String.class).optional();
    }

    @Override
    public void guardarPropuesta(NuevaPropuesta p) {
        jdbc.sql("""
                insert into crm.agente_propuesta (id, tarea_id, contexto_id, texto, proveedor, modelo, esfuerzo,
                  tokens_entrada, tokens_salida, costo_usd, creada_en)
                values (:id, :tarea, :contexto, :texto, :proveedor, :modelo, :esfuerzo, :te, :ts, :costo, :ahora)
                """).param("id", p.id()).param("tarea", p.tareaId()).param("contexto", p.contextoId())
                .param("texto", p.texto()).param("proveedor", p.proveedor()).param("modelo", p.modelo())
                .param("esfuerzo", p.esfuerzo()).param("te", p.tokensEntrada()).param("ts", p.tokensSalida())
                .param("costo", p.costoUsd()).param("ahora", ts(p.creadaEn())).update();
    }

    @Override
    public void guardarValidacion(UUID id, UUID propuestaId, ResultadoValidacion resultado, String regla, String detalle,
                                  Instant ahora) {
        jdbc.sql("insert into crm.agente_validacion (id, propuesta_id, resultado, regla, detalle, creada_en)"
                + " values (:id, :p, :resultado, :regla, :detalle, :ahora)")
                .param("id", id).param("p", propuestaId).param("resultado", resultado.name()).param("regla", regla)
                .param("detalle", detalle).param("ahora", ts(ahora)).update();
    }

    @Override
    public void guardarDecision(UUID id, UUID propuestaId, String quien, String accion, String textoFinal, String huella,
                                Instant ahora) {
        jdbc.sql("insert into crm.agente_decision (id, propuesta_id, quien, accion, texto_final, huella, decidida_en)"
                + " values (:id, :p, :quien, :accion, :texto, :huella, :ahora)")
                .param("id", id).param("p", propuestaId).param("quien", quien).param("accion", accion)
                .param("texto", textoFinal).param("huella", huella).param("ahora", ts(ahora)).update();
    }

    @Override
    public BigDecimal gastoDesde(Instant desde) {
        return jdbc.sql("select coalesce(sum(costo_usd), 0) from crm.agente_propuesta where creada_en >= :d")
                .param("d", ts(desde)).query(BigDecimal.class).single();
    }

    // ------------------------------------------------------------------ lectura

    @Override
    public Optional<ReporteVista> reporte(UUID tareaId) {
        return tarea(tareaId).map(this::vista);
    }

    @Override
    public List<ReporteVista> reportesDelAlcance(String alcanceTipo, UUID alcanceId) {
        return tareasDelAlcance(alcanceTipo, alcanceId).stream().map(this::vista).toList();
    }

    private ReporteVista vista(Tarea t) {
        boolean marca = Tarea.MARCA.equals(t.alcanceTipo());
        String nombre = jdbc.sql("select nombre from crm." + (marca ? "marca" : "evento") + " where id = :id")
                .param("id", t.alcanceId()).query(String.class).optional()
                .orElse(marca ? "Marca eliminada" : "Evento eliminado");
        PropuestaVista propuesta = jdbc.sql("select id from crm.agente_propuesta where tarea_id = :t"
                + " order by creada_en desc limit 1").param("t", t.id()).query(UUID.class).optional()
                .flatMap(this::propuesta).orElse(null);
        return new ReporteVista(t.id(), t.alcanceTipo(), t.alcanceId(), nombre, t.desde(), t.hasta(), t.estado(),
                t.motivo(), t.intentos(), t.creadaEn(), t.actualizadaEn(), propuesta);
    }

    private record FilaPropuesta(UUID id, UUID tareaId, String texto, String proveedor, String modelo, String esfuerzo,
                                 Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd, Instant creadaEn) {
    }

    @Override
    public Optional<PropuestaVista> propuesta(UUID propuestaId) {
        Optional<FilaPropuesta> fila = jdbc.sql("select id, tarea_id, texto, proveedor, modelo, esfuerzo, tokens_entrada,"
                + " tokens_salida, costo_usd, creada_en from crm.agente_propuesta where id = :id")
                .param("id", propuestaId)
                .query((rs, n) -> new FilaPropuesta(rs.getObject("id", UUID.class), rs.getObject("tarea_id", UUID.class),
                        rs.getString("texto"), rs.getString("proveedor"), rs.getString("modelo"),
                        rs.getString("esfuerzo"), (Integer) rs.getObject("tokens_entrada"),
                        (Integer) rs.getObject("tokens_salida"), rs.getBigDecimal("costo_usd"),
                        instante(rs, "creada_en")))
                .optional();
        if (fila.isEmpty()) {
            return Optional.empty();
        }
        FilaPropuesta f = fila.get();
        ValidacionVista validacion = jdbc.sql("select resultado, regla, detalle from crm.agente_validacion"
                + " where propuesta_id = :p order by creada_en desc limit 1").param("p", propuestaId)
                .query((v, m) -> new ValidacionVista(ResultadoValidacion.valueOf(v.getString("resultado")),
                        Regla.valueOf(v.getString("regla")), v.getString("detalle")))
                .optional().orElse(null);
        DecisionVista decision = jdbc.sql("select quien, accion, decidida_en from crm.agente_decision"
                + " where propuesta_id = :p order by decidida_en desc limit 1").param("p", propuestaId)
                .query((d, m) -> new DecisionVista(d.getString("quien"), d.getString("accion"),
                        instante(d, "decidida_en")))
                .optional().orElse(null);
        return Optional.of(new PropuestaVista(f.id(), f.tareaId(), f.texto(), f.proveedor(), f.modelo(), f.esfuerzo(),
                f.tokensEntrada(), f.tokensSalida(), f.costoUsd(), f.creadaEn(), validacion, decision));
    }
}
