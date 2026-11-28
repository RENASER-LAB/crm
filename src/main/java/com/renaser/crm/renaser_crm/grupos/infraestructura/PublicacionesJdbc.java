package com.renaser.crm.renaser_crm.grupos.infraestructura;

import com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion;
import com.renaser.crm.renaser_crm.grupos.dominio.PublicacionDeGrupo;
import com.renaser.crm.renaser_crm.grupos.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.shared.JdbcFechas;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code crm.publicacion_grupo} y {@code crm.grupo_whatsapp_admin} por SQL (spec 044, G1). Las listas son {@code text ARRAY}. */
@Repository
public class PublicacionesJdbc {

    private static final String COLUMNAS = """
            id, campana_id, grupo_id, programada_para, tipo, redacciones, material_id, estado, entregada_en, recordada_en,
            avisada_jefe_en, publicada_en, publicada_por, creada_por, revision""";

    /** La campaña tal como la necesita el calendario: de qué marca es (por su evento) y si el publicador está encendido. */
    public record CampanaRef(UUID id, UUID marcaId, boolean publicadorActivo) {
    }

    public record Admin(int puesto, String nombre, String telefono, boolean activo) {
    }

    private final JdbcClient jdbc;

    public PublicacionesJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ publicaciones

    public Optional<PublicacionDeGrupo> buscar(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.publicacion_grupo where id = ?").param(id)
                .query((rs, i) -> leer(rs)).optional();
    }

    /** Lo mismo, bloqueando la fila: dos avisos del bot a la vez no se pisan. */
    public Optional<PublicacionDeGrupo> buscarBloqueando(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.publicacion_grupo where id = ? for update").param(id)
                .query((rs, i) -> leer(rs)).optional();
    }

    /** Por campaña, con el rango y el grupo solo si se pidieron (la condición se arma aquí: un parámetro nulo no tiene tipo en Postgres). */
    public List<PublicacionDeGrupo> listar(UUID campanaId, Instant desde, Instant hasta, UUID grupoId) {
        StringBuilder sql = new StringBuilder("select " + COLUMNAS + " from crm.publicacion_grupo where campana_id = ?");
        List<Object> parametros = new ArrayList<>(List.of(campanaId));
        if (desde != null) {
            sql.append(" and programada_para >= ?");
            parametros.add(fecha(desde));
        }
        if (hasta != null) {
            sql.append(" and programada_para < ?");
            parametros.add(fecha(hasta));
        }
        if (grupoId != null) {
            sql.append(" and grupo_id = ?");
            parametros.add(grupoId);
        }
        sql.append(" order by programada_para, id");
        return jdbc.sql(sql.toString()).params(parametros).query((rs, i) -> leer(rs)).list();
    }

    public void insertar(PublicacionDeGrupo p) {
        jdbc.sql("insert into crm.publicacion_grupo (" + COLUMNAS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(p.id(), p.campanaId(), p.grupoId(), fecha(p.programadaPara()), p.tipo().name(),
                        p.redacciones().toArray(String[]::new), p.materialId(), p.estado().name(), fecha(p.entregadaEn()),
                        fecha(p.recordadaEn()), fecha(p.avisadaJefeEn()), fecha(p.publicadaEn()), p.publicadaPor(), p.creadaPor(),
                        p.revision())
                .update();
    }

    /** Guarda lo que cambia, solo si la revisión sigue siendo la que se vio. */
    public boolean actualizar(PublicacionDeGrupo p, long revisionVista) {
        return jdbc.sql("""
                update crm.publicacion_grupo set grupo_id = ?, programada_para = ?, tipo = ?, redacciones = ?, material_id = ?,
                estado = ?, entregada_en = ?, recordada_en = ?, avisada_jefe_en = ?, publicada_en = ?, publicada_por = ?,
                revision = ? where id = ? and revision = ?""")
                .params(p.grupoId(), fecha(p.programadaPara()), p.tipo().name(), p.redacciones().toArray(String[]::new),
                        p.materialId(), p.estado().name(), fecha(p.entregadaEn()), fecha(p.recordadaEn()), fecha(p.avisadaJefeEn()),
                        fecha(p.publicadaEn()), p.publicadaPor(), p.revision(), p.id(), revisionVista)
                .update() == 1;
    }

    /** Las que el publicador atiende: programadas vencidas y entregadas sin marcar, de campañas con el publicador encendido. */
    public List<PublicacionDeGrupo> vencidas(Instant hasta) {
        return jdbc.sql("select " + prefijado("p") + " " + """
                 from crm.publicacion_grupo p join crm.campana c on c.id = p.campana_id
                 where c.publicador_asistido = true and (p.estado = 'ENTREGADA' or (p.estado = 'PROGRAMADA' and p.programada_para <= ?))
                 order by p.programada_para, p.id""")
                .param(fecha(hasta)).query((rs, i) -> leer(rs)).list();
    }

    /** Las que esperan administradora en este grupo. */
    public List<PublicacionDeGrupo> sinAdministradoraDelGrupo(UUID grupoId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.publicacion_grupo where grupo_id = ? and estado = 'SIN_ADMIN' for update")
                .param(grupoId).query((rs, i) -> leer(rs)).list();
    }

    // ------------------------------------------------------------------ campaña, grupo y pieza (por SQL: no se importan esos módulos)

    public Optional<CampanaRef> campana(UUID id) {
        return jdbc.sql("select c.id, e.marca_id, c.publicador_asistido from crm.campana c join crm.evento e on e.id = c.evento_id"
                + " where c.id = ?").param(id)
                .query((rs, i) -> new CampanaRef(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getBoolean(3))).optional();
    }

    public String nombreDelGrupo(UUID grupoId) {
        return jdbc.sql("select nombre from crm.grupo_whatsapp where id = ?").param(grupoId).query(String.class).optional().orElse("");
    }

    public boolean grupoActivo(UUID grupoId) {
        return jdbc.sql("select count(*) from crm.grupo_whatsapp where id = ? and activo = true").param(grupoId)
                .query(Long.class).single() > 0;
    }

    public boolean grupoExiste(UUID grupoId) {
        return jdbc.sql("select count(*) from crm.grupo_whatsapp where id = ?").param(grupoId).query(Long.class).single() > 0;
    }

    /** El tipo de la pieza si es de esa marca y está activa. */
    public Optional<String> tipoDeMaterial(UUID materialId, UUID marcaId) {
        return jdbc.sql("select tipo from crm.material where id = ? and marca_id = ? and activo = true")
                .params(materialId, marcaId).query(String.class).optional();
    }

    /** Archivo de la pieza (clave y tipo MIME) para firmar su enlace. */
    public Optional<String[]> archivoDeMaterial(UUID materialId) {
        return jdbc.sql("select archivo_clave, archivo_mime from crm.material where id = ? and archivo_clave is not null")
                .param(materialId).query((rs, i) -> new String[]{rs.getString(1), rs.getString(2)}).optional();
    }

    public void fijarPublicador(UUID campanaId, boolean activo) {
        jdbc.sql("update crm.campana set publicador_asistido = ? where id = ?").params(activo, campanaId).update();
    }

    /** Los grupos del calendario de la campaña que no tienen administradora activa. */
    public List<UUID> gruposSinAdministradora(UUID campanaId) {
        return jdbc.sql("""
                select distinct p.grupo_id from crm.publicacion_grupo p where p.campana_id = ? and p.estado in ('PROGRAMADA', 'SIN_ADMIN')
                and not exists (select 1 from crm.grupo_whatsapp_admin a where a.grupo_id = p.grupo_id and a.puesto = 1 and a.activo = true)
                """).param(campanaId).query(UUID.class).list();
    }

    /** Minutos del recordatorio y del aviso al jefe que la marca eligió. */
    public int[] minutosDeLaMarca(UUID marcaId) {
        return jdbc.sql("select publicador_minutos_recordatorio, publicador_minutos_jefe from crm.marca where id = ?").param(marcaId)
                .query((rs, i) -> new int[]{rs.getInt(1), rs.getInt(2)}).optional().orElse(new int[]{30, 60});
    }

    // ------------------------------------------------------------------ administradoras

    public List<Admin> administradores(UUID grupoId) {
        return jdbc.sql("select puesto, nombre, telefono, activo from crm.grupo_whatsapp_admin where grupo_id = ? order by puesto")
                .param(grupoId).query((rs, i) -> new Admin(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getBoolean(4))).list();
    }

    public void reemplazarAdministradores(UUID grupoId, List<Admin> nuevos) {
        jdbc.sql("delete from crm.grupo_whatsapp_admin where grupo_id = ?").param(grupoId).update();
        for (Admin a : nuevos) {
            jdbc.sql("insert into crm.grupo_whatsapp_admin (id, grupo_id, puesto, nombre, telefono, activo) values (?, ?, ?, ?, ?, ?)")
                    .params(UUID.randomUUID(), grupoId, a.puesto(), a.nombre(), a.telefono(), a.activo()).update();
        }
    }

    public boolean tieneAdministradora(UUID grupoId) {
        return jdbc.sql("select count(*) from crm.grupo_whatsapp_admin where grupo_id = ? and puesto = 1 and activo = true")
                .param(grupoId).query(Long.class).single() > 0;
    }

    // ------------------------------------------------------------------ lectura

    private static String prefijado(String alias) {
        List<String> columnas = new ArrayList<>();
        for (String c : COLUMNAS.replace("\n", " ").split(",")) {
            columnas.add(alias + "." + c.strip());
        }
        return String.join(", ", columnas);
    }

    private static PublicacionDeGrupo leer(ResultSet rs) throws SQLException {
        return new PublicacionDeGrupo(rs.getObject("id", UUID.class), rs.getObject("campana_id", UUID.class),
                rs.getObject("grupo_id", UUID.class), JdbcFechas.instante(rs, "programada_para"),
                TipoDePublicacion.valueOf(rs.getString("tipo")), lista(rs.getArray("redacciones")),
                rs.getObject("material_id", UUID.class), EstadoDePublicacion.valueOf(rs.getString("estado")),
                JdbcFechas.instante(rs, "entregada_en"), JdbcFechas.instante(rs, "recordada_en"),
                JdbcFechas.instante(rs, "avisada_jefe_en"), JdbcFechas.instante(rs, "publicada_en"), rs.getString("publicada_por"),
                rs.getString("creada_por"), rs.getLong("revision"));
    }

    private static List<String> lista(Array arreglo) throws SQLException {
        if (arreglo == null) {
            return List.of();
        }
        Object[] valores = (Object[]) arreglo.getArray();
        List<String> lista = new ArrayList<>(valores.length);
        for (Object v : valores) {
            if (v != null) {
                lista.add(v.toString());
            }
        }
        return lista;
    }

    private static Timestamp fecha(Instant instante) {
        return instante == null ? null : Timestamp.from(instante);
    }
}
