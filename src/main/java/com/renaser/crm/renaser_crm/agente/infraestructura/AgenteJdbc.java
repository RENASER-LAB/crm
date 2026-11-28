package com.renaser.crm.renaser_crm.agente.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.agente.aplicacion.RepositorioDeAgente;
import com.renaser.crm.renaser_crm.agente.dominio.TextosDelAgente;
import com.renaser.crm.renaser_crm.agente.dominio.VersionDelAgente;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** SQL de {@code marca_agente_version} y de {@code marca.agente_version} (V72). Sin reglas de negocio. */
@Repository
public class AgenteJdbc implements RepositorioDeAgente {

    private static final String COLUMNAS = "id, marca_id, version, instrucciones, textos, restaurada_de, creada_por, creada_en";

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public AgenteJdbc(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private VersionDelAgente version(ResultSet rs, int n) throws SQLException {
        Map<String, String> textos = TextosDelAgente.vacios();
        JsonNode guardados = json.readTree(rs.getString("textos"));
        for (String clave : TextosDelAgente.CLAVES) {
            if (guardados.path(clave).isString()) textos.put(clave, guardados.path(clave).asString());
        }
        int restaurada = rs.getInt("restaurada_de");
        return new VersionDelAgente(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getInt("version"),
                rs.getString("instrucciones"), new LinkedHashMap<>(textos), rs.wasNull() ? null : restaurada, rs.getString("creada_por"),
                instante(rs, "creada_en"));
    }

    @Override
    public Optional<Integer> versionVigente(UUID marcaId) {
        return jdbc.sql("select agente_version from crm.marca where id = ?").param(marcaId).query(Integer.class).optional();
    }

    @Override
    public Optional<VersionDelAgente> version(UUID marcaId, int version) {
        return jdbc.sql("select " + COLUMNAS + " from crm.marca_agente_version where marca_id = ? and version = ?")
                .params(marcaId, version).query(this::version).optional();
    }

    @Override
    public List<VersionDelAgente> versiones(UUID marcaId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.marca_agente_version where marca_id = ? order by version desc")
                .param(marcaId).query(this::version).list();
    }

    @Override
    public void insertarVersion(VersionDelAgente v) {
        jdbc.sql("insert into crm.marca_agente_version (" + COLUMNAS + ") values (?,?,?,?,?,?,?,?)")
                .params(v.id(), v.marcaId(), v.version(), v.instrucciones(), json.writeValueAsString(v.textos()), v.restauradaDe(),
                        v.creadaPor(), Timestamp.from(v.creadaEn()))
                .update();
        jdbc.sql("update crm.marca set agente_version = ? where id = ?").params(v.version(), v.marcaId()).update();
    }
}
