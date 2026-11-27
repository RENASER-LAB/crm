package com.renaser.crm.renaser_crm.experimentos.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.experimentos.aplicacion.RepositorioDeExperimentos;
import com.renaser.crm.renaser_crm.shared.ports.ExperimentosDeLaMarca.Resumen;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL de {@code experimento} y {@code experimento_envio} (V74). Sin reglas de negocio. */
@Repository
class ExperimentosJdbc implements RepositorioDeExperimentos {

    private static final String RESUMEN = """
            select e.id, e.marca_id, e.campana_id, e.clave, e.flujo, e.paso, e.variante_a, e.variante_b, e.estado, e.ganadora,
              coalesce(sum(case when v.variante = 0 then 1 else 0 end), 0) envios_a,
              coalesce(sum(case when v.variante = 1 then 1 else 0 end), 0) envios_b,
              coalesce(sum(case when v.variante = 0 and v.medido_en is not null then 1 else 0 end), 0) medidos_a,
              coalesce(sum(case when v.variante = 1 and v.medido_en is not null then 1 else 0 end), 0) medidos_b,
              coalesce(sum(case when v.variante = 0 and v.avanzo then 1 else 0 end), 0) avanzaron_a,
              coalesce(sum(case when v.variante = 1 and v.avanzo then 1 else 0 end), 0) avanzaron_b
            from crm.experimento e left join crm.experimento_envio v on v.experimento_id = e.id
            """;
    private static final String AGRUPADO = " group by e.id, e.marca_id, e.campana_id, e.clave, e.flujo, e.paso, e.variante_a, e.variante_b,"
            + " e.estado, e.ganadora";

    private final JdbcClient jdbc;

    ExperimentosJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Resumen resumen(ResultSet rs, int n) throws SQLException {
        int indice = rs.getInt("ganadora");
        Integer ganadora = rs.wasNull() ? null : indice;
        return new Resumen(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getObject("campana_id", UUID.class),
                rs.getString("clave"), rs.getString("flujo"), rs.getString("paso"), rs.getString("variante_a"), rs.getString("variante_b"),
                rs.getString("estado"), ganadora, null, 0, rs.getInt("envios_a"), rs.getInt("envios_b"),
                rs.getInt("medidos_a"), rs.getInt("medidos_b"), rs.getInt("avanzaron_a"), rs.getInt("avanzaron_b"));
    }

    @Override
    public Optional<UUID> idPorClave(String clave) {
        return jdbc.sql("select id from crm.experimento where clave = ?").param(clave).query(UUID.class).optional();
    }

    @Override
    public boolean insertarExperimento(NuevoExperimento e) {
        try {
            jdbc.sql("insert into crm.experimento (id, marca_id, campana_id, clave, flujo, paso, variante_a, variante_b, estado, creado_en)"
                    + " values (?, ?, ?, ?, ?, ?, ?, ?, 'EN_CURSO', ?)")
                    .params(e.id(), e.marcaId(), e.campanaId(), e.clave(), e.flujo(), e.paso(), e.varianteA(), e.varianteB(),
                            Timestamp.from(e.creadoEn())).update();
            return true;
        } catch (DuplicateKeyException carrera) {
            return false;
        }
    }

    @Override
    public boolean insertarEnvio(UUID id, UUID experimentoId, String telefono, int variante, Instant enviadoEn, String etapaAlEnviar) {
        try {
            jdbc.sql("insert into crm.experimento_envio (id, experimento_id, telefono_normalizado, variante, enviado_en, etapa_al_enviar)"
                    + " values (?, ?, ?, ?, ?, ?)").params(id, experimentoId, telefono, variante, Timestamp.from(enviadoEn), etapaAlEnviar).update();
            return true;
        } catch (DuplicateKeyException repetido) {
            return false;
        }
    }

    @Override
    public List<Pendiente> pendientesDeMedir(Instant enviadosAntesDe, int tope) {
        return jdbc.sql("select v.id, v.experimento_id, e.marca_id, v.telefono_normalizado, v.etapa_al_enviar from crm.experimento_envio v"
                + " join crm.experimento e on e.id = v.experimento_id where v.medido_en is null and v.enviado_en <= ?"
                + " order by v.enviado_en, v.id limit " + tope).param(Timestamp.from(enviadosAntesDe))
                .query((rs, n) -> new Pendiente(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
                        rs.getString(4), rs.getString(5))).list();
    }

    @Override
    public void guardarMedicion(UUID envioId, String etapaA48h, boolean avanzo, Instant ahora) {
        jdbc.sql("update crm.experimento_envio set etapa_a_48h = ?, avanzo = ?, medido_en = ? where id = ? and medido_en is null")
                .params(etapaA48h, avanzo, Timestamp.from(ahora), envioId).update();
    }

    @Override
    public void declararGanadora(UUID experimentoId, int ganadora, Instant ahora) {
        jdbc.sql("update crm.experimento set estado = 'GANADORA', ganadora = ?, cerrado_en = ? where id = ? and estado = 'EN_CURSO'")
                .params(ganadora, Timestamp.from(ahora), experimentoId).update();
    }

    @Override
    public List<Resumen> deLaMarca(UUID marcaId) {
        return jdbc.sql(RESUMEN + " where e.marca_id = ?" + AGRUPADO + " order by e.creado_en desc, e.id").param(marcaId)
                .query(ExperimentosJdbc::resumen).list();
    }

    @Override
    public List<Resumen> todos() {
        return jdbc.sql(RESUMEN + AGRUPADO + " order by e.creado_en desc, e.id").query(ExperimentosJdbc::resumen).list();
    }

    @Override
    public Optional<Resumen> experimento(UUID id) {
        return jdbc.sql(RESUMEN + " where e.id = ?" + AGRUPADO).param(id).query(ExperimentosJdbc::resumen).optional();
    }
}
