package com.renaser.crm.renaser_crm.coach.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.coach.aplicacion.RepositorioDelCoach;
import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import com.renaser.crm.renaser_crm.coach.dominio.Informe;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL del coach (V74). Sin reglas de negocio: las transiciones son actualizaciones con guarda, para que dos pedidos a la vez no apliquen dos veces. */
@Repository
class CoachJdbc implements RepositorioDelCoach {

    private static final String INFORME = "select id, marca_id, desde, hasta, estado, motivo, contexto, huella, resumen, proveedor, modelo,"
            + " tokens_entrada, tokens_salida, costo_usd, creado_en, actualizado_en from crm.coach_informe";
    private static final String CAMBIO = "select id, informe_id, orden, tipo, objetivo, titulo, antes, despues, dato_cifra, dato_valor, resultado_esperado,"
            + " validacion, regla, detalle, estado, version_base, version_creada, version_previa, decidido_por, decidido_en, revertido_por, revertido_en"
            + " from crm.coach_cambio";

    private final JdbcClient jdbc;

    CoachJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Integer entero(ResultSet rs, String columna) throws SQLException {
        int v = rs.getInt(columna);
        return rs.wasNull() ? null : v;
    }

    private static Informe informe(ResultSet rs, int n) throws SQLException {
        return new Informe(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getObject("desde", LocalDate.class),
                rs.getObject("hasta", LocalDate.class), Informe.Estado.valueOf(rs.getString("estado")), rs.getString("motivo"), rs.getString("contexto"),
                rs.getString("huella"), rs.getString("resumen"), rs.getString("proveedor"), rs.getString("modelo"), entero(rs, "tokens_entrada"),
                entero(rs, "tokens_salida"), rs.getBigDecimal("costo_usd"), instante(rs, "creado_en"), instante(rs, "actualizado_en"), List.of());
    }

    private static Cambio cambio(ResultSet rs, int n) throws SQLException {
        return new Cambio(rs.getObject("id", UUID.class), rs.getObject("informe_id", UUID.class), rs.getInt("orden"), rs.getString("tipo"),
                rs.getString("objetivo"), rs.getString("titulo"), rs.getString("antes"), rs.getString("despues"), rs.getString("dato_cifra"),
                rs.getBigDecimal("dato_valor"), rs.getString("resultado_esperado"), rs.getString("validacion"), rs.getString("regla"),
                rs.getString("detalle"), Cambio.Estado.valueOf(rs.getString("estado")), entero(rs, "version_base"), entero(rs, "version_creada"),
                entero(rs, "version_previa"), rs.getString("decidido_por"), instante(rs, "decidido_en"), rs.getString("revertido_por"),
                instante(rs, "revertido_en"));
    }

    private Informe conCambios(Informe i) {
        return i.conCambios(jdbc.sql(CAMBIO + " where informe_id = ? order by orden").param(i.id()).query(CoachJdbc::cambio).list());
    }

    @Override
    public Interruptores interruptores(UUID marcaId) {
        return jdbc.sql("select califica, informe from crm.coach_marca where marca_id = ?").param(marcaId)
                .query((rs, n) -> new Interruptores(rs.getBoolean(1), rs.getBoolean(2))).optional().orElse(new Interruptores(false, false));
    }

    @Override
    public void guardarInterruptores(UUID marcaId, Interruptores v, String actor, Instant ahora) {
        int filas = jdbc.sql("update crm.coach_marca set califica = ?, informe = ?, actualizada_en = ?, actualizada_por = ? where marca_id = ?")
                .params(v.califica(), v.informe(), Timestamp.from(ahora), actor, marcaId).update();
        if (filas == 0) {
            jdbc.sql("insert into crm.coach_marca (marca_id, califica, informe, actualizada_en, actualizada_por) values (?, ?, ?, ?, ?)")
                    .params(marcaId, v.califica(), v.informe(), Timestamp.from(ahora), actor).update();
        }
    }

    @Override
    public List<UUID> marcasConInforme() {
        return jdbc.sql("select m.marca_id from crm.coach_marca m join crm.marca k on k.id = m.marca_id where m.informe = true and k.archivada_en is null order by m.marca_id")
                .query(UUID.class).list();
    }

    @Override
    public Optional<Informe> informe(UUID id) {
        return jdbc.sql(INFORME + " where id = ?").param(id).query(CoachJdbc::informe).optional().map(this::conCambios);
    }

    @Override
    public List<Informe> informes(UUID marcaId, int limite) {
        var consulta = marcaId == null ? jdbc.sql(INFORME + " order by creado_en desc, id limit " + limite)
                : jdbc.sql(INFORME + " where marca_id = ? order by creado_en desc, id limit " + limite).param(marcaId);
        return consulta.query(CoachJdbc::informe).list().stream().map(this::conCambios).toList();
    }

    @Override
    public Optional<Informe> informeDeLaSemana(UUID marcaId, LocalDate desde) {
        return jdbc.sql(INFORME + " where marca_id = ? and desde = ? order by creado_en desc, id limit 1").params(marcaId, Date.valueOf(desde))
                .query(CoachJdbc::informe).optional().map(this::conCambios);
    }

    @Override
    public boolean insertarInforme(Informe i) {
        try {
            jdbc.sql("insert into crm.coach_informe (id, marca_id, desde, hasta, estado, motivo, contexto, huella, costo_usd, creado_en, actualizado_en)"
                    + " values (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)").params(i.id(), i.marcaId(), Date.valueOf(i.desde()), Date.valueOf(i.hasta()),
                    i.estado().name(), i.motivo(), i.contexto(), i.huella(), Timestamp.from(i.creadoEn()), Timestamp.from(i.actualizadoEn())).update();
            return true;
        } catch (DuplicateKeyException repetido) {
            return false;
        }
    }

    @Override
    public void guardarContexto(UUID id, String contexto, String huella, Instant ahora) {
        try {
            jdbc.sql("update crm.coach_informe set contexto = ?, huella = ?, actualizado_en = ? where id = ?")
                    .params(contexto, huella, Timestamp.from(ahora), id).update();
        } catch (DuplicateKeyException igual) {
            jdbc.sql("update crm.coach_informe set contexto = ?, actualizado_en = ? where id = ?").params(contexto, Timestamp.from(ahora), id).update();
        }
    }

    @Override
    public Optional<Informe> siguientePendiente() {
        return jdbc.sql(INFORME + " where estado = 'PENDIENTE' order by creado_en, id limit 1").query(CoachJdbc::informe).optional();
    }

    @Override
    public boolean reclamar(UUID id, Instant ahora) {
        return jdbc.sql("update crm.coach_informe set estado = 'EN_CURSO', actualizado_en = ? where id = ? and estado = 'PENDIENTE'")
                .params(Timestamp.from(ahora), id).update() == 1;
    }

    @Override
    public int cerrarInterrumpidos(Instant antes, String motivo, Instant ahora) {
        return jdbc.sql("update crm.coach_informe set estado = 'FALLIDO', motivo = ?, actualizado_en = ? where estado = 'EN_CURSO' and actualizado_en < ?")
                .params(motivo, Timestamp.from(ahora), Timestamp.from(antes)).update();
    }

    @Override
    public void guardarResultado(UUID id, Resultado r, Instant ahora) {
        jdbc.sql("update crm.coach_informe set estado = ?, motivo = ?, resumen = ?, proveedor = ?, modelo = ?, tokens_entrada = ?, tokens_salida = ?,"
                + " costo_usd = ?, actualizado_en = ? where id = ?").params(r.estado().name(), r.motivo(), r.resumen(), r.proveedor(), r.modelo(),
                r.tokensEntrada(), r.tokensSalida(), r.costoUsd() == null ? BigDecimal.ZERO : r.costoUsd(), Timestamp.from(ahora), id).update();
    }

    @Override
    public void insertarCambio(Cambio c) {
        jdbc.sql("insert into crm.coach_cambio (id, informe_id, orden, tipo, objetivo, titulo, antes, despues, dato_cifra, dato_valor, resultado_esperado,"
                + " validacion, regla, detalle, estado, version_base) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
                .params(c.id(), c.informeId(), c.orden(), c.tipo(), c.objetivo(), c.titulo(), c.antes(), c.despues(), c.datoCifra(), c.datoValor(),
                        c.resultadoEsperado(), c.validacion(), c.regla(), c.detalle(), c.estado().name(), c.versionBase()).update();
    }

    @Override
    public Optional<Cambio> cambio(UUID id) {
        return jdbc.sql(CAMBIO + " where id = ?").param(id).query(CoachJdbc::cambio).optional();
    }

    @Override
    public boolean marcarAplicado(UUID id, Integer versionCreada, Integer versionPrevia, String objetivo, String por, Instant ahora) {
        return jdbc.sql("update crm.coach_cambio set estado = 'APLICADO', version_creada = ?, version_previa = ?, objetivo = coalesce(?, objetivo),"
                + " decidido_por = ?, decidido_en = ? where id = ? and estado = 'PENDIENTE'")
                .params(versionCreada, versionPrevia, objetivo, por, Timestamp.from(ahora), id).update() == 1;
    }

    @Override
    public boolean marcarDescartado(UUID id, String por, Instant ahora) {
        return jdbc.sql("update crm.coach_cambio set estado = 'DESCARTADO', decidido_por = ?, decidido_en = ? where id = ? and estado = 'PENDIENTE'")
                .params(por, Timestamp.from(ahora), id).update() == 1;
    }

    @Override
    public boolean marcarRevertido(UUID id, String por, Instant ahora) {
        return jdbc.sql("update crm.coach_cambio set estado = 'REVERTIDO', revertido_por = ?, revertido_en = ? where id = ? and estado = 'APLICADO'")
                .params(por, Timestamp.from(ahora), id).update() == 1;
    }

    @Override
    public List<Cambio> cambiosDecididos(UUID marcaId, int limite) {
        return jdbc.sql(CAMBIO.replace("from crm.coach_cambio", "from crm.coach_cambio where estado in ('APLICADO','REVERTIDO') and informe_id in"
                + " (select id from crm.coach_informe where marca_id = ?) order by decidido_en desc limit " + limite)).param(marcaId)
                .query(CoachJdbc::cambio).list();
    }

    @Override
    public java.util.Set<UUID> sinVer(java.util.Collection<UUID> ids) {
        if (ids.isEmpty()) return java.util.Set.of();
        return new java.util.HashSet<>(jdbc.sql("select id from crm.coach_informe where visto_en is null and id in (:ids)").param("ids", ids)
                .query(UUID.class).list());
    }

    @Override
    public void marcarVisto(UUID id, Instant ahora) {
        jdbc.sql("update crm.coach_informe set visto_en = ? where id = ? and visto_en is null").params(Timestamp.from(ahora), id).update();
    }

    @Override
    public java.util.Map<UUID, String> nombresDeMarcas(java.util.Collection<UUID> ids) {
        java.util.Map<UUID, String> nombres = new java.util.HashMap<>();
        if (ids.isEmpty()) return nombres;
        jdbc.sql("select id, nombre from crm.marca where id in (:ids)").param("ids", ids).query((rs, n) -> {
            nombres.put(rs.getObject(1, UUID.class), rs.getString(2));
            return 0;
        }).list();
        return nombres;
    }

    @Override
    public BigDecimal gastoDesde(Instant desde) {
        return jdbc.sql("select coalesce(sum(costo_usd), 0) from crm.coach_informe where creado_en >= ?").param(Timestamp.from(desde))
                .query(BigDecimal.class).single();
    }
}
