package com.renaser.crm.renaser_crm.testimonios.infraestructura;

import com.renaser.crm.renaser_crm.shared.JdbcFechas;
import com.renaser.crm.renaser_crm.testimonios.dominio.EstadoDeTestimonio;
import com.renaser.crm.renaser_crm.testimonios.dominio.PermisoDeTestimonio;
import com.renaser.crm.renaser_crm.testimonios.dominio.Testimonio;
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

/** {@code crm.testimonio} por SQL (spec 044, G8). Nunca lee ni escribe teléfonos: la tabla no los tiene. */
@Repository
public class TestimoniosJdbc {

    private static final String COLUMNAS = """
            id, marca_id, campana_id, programa, asistente_id, conversacion_ref, nombre_publico, permiso, permiso_evidencia, permiso_en,
            estado, resumen, archivo_clave, archivo_mime, archivo_bytes, transcripcion, transcripcion_origen, creado_en, actualizado_en,
            revoca_en, borrar_archivo_antes_de, revision""";

    /** Los filtros del banco; los nulos no filtran. {@code permisos} vacío = cualquiera. */
    public record Filtro(UUID marcaId, List<String> permisos, String programa, UUID campanaId, String estado) {
    }

    private final JdbcClient jdbc;

    public TestimoniosJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Testimonio> buscar(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.testimonio where id = ?").param(id).query((rs, i) -> leer(rs)).optional();
    }

    public Optional<Testimonio> buscarBloqueando(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.testimonio where id = ? for update").param(id).query((rs, i) -> leer(rs)).optional();
    }

    /** Uno por conversación y campaña; sin campaña, uno por conversación. */
    public Optional<Testimonio> buscarDeLaConversacion(String conversacionRef, UUID campanaId) {
        String sql = "select " + COLUMNAS + " from crm.testimonio where conversacion_ref = ? and "
                + (campanaId == null ? "campana_id is null" : "campana_id = ?") + " for update";
        var consulta = campanaId == null ? jdbc.sql(sql).param(conversacionRef) : jdbc.sql(sql).params(conversacionRef, campanaId);
        return consulta.query((rs, i) -> leer(rs)).optional();
    }

    public void insertar(Testimonio t) {
        jdbc.sql("insert into crm.testimonio (" + COLUMNAS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(t.id(), t.marcaId(), t.campanaId(), t.programa(), t.asistenteId(), t.conversacionRef(), t.nombrePublico(),
                        t.permiso() == null ? null : t.permiso().name(), t.permisoEvidencia(), fecha(t.permisoEn()), t.estado().name(),
                        t.resumen(), t.archivoClave(), t.archivoMime(), t.archivoBytes(), t.transcripcion(), t.transcripcionOrigen(),
                        fecha(t.creadoEn()), fecha(t.actualizadoEn()), fecha(t.revocaEn()), fecha(t.borrarArchivoAntesDe()), t.revision())
                .update();
    }

    public boolean actualizar(Testimonio t, long revisionVista) {
        return jdbc.sql("""
                update crm.testimonio set programa = ?, nombre_publico = ?, permiso = ?, permiso_evidencia = ?, permiso_en = ?, estado = ?,
                resumen = ?, archivo_clave = ?, archivo_mime = ?, archivo_bytes = ?, transcripcion = ?, transcripcion_origen = ?,
                actualizado_en = ?, revoca_en = ?, borrar_archivo_antes_de = ?, revision = ? where id = ? and revision = ?""")
                .params(t.programa(), t.nombrePublico(), t.permiso() == null ? null : t.permiso().name(), t.permisoEvidencia(),
                        fecha(t.permisoEn()), t.estado().name(), t.resumen(), t.archivoClave(), t.archivoMime(), t.archivoBytes(),
                        t.transcripcion(), t.transcripcionOrigen(), fecha(t.actualizadoEn()), fecha(t.revocaEn()),
                        fecha(t.borrarArchivoAntesDe()), t.revision(), t.id(), revisionVista)
                .update() == 1;
    }

    public List<Testimonio> listar(Filtro f) {
        StringBuilder sql = new StringBuilder("select " + COLUMNAS + " from crm.testimonio where 1 = 1");
        List<Object> p = new ArrayList<>();
        if (f.marcaId() != null) {
            sql.append(" and marca_id = ?");
            p.add(f.marcaId());
        }
        if (!f.permisos().isEmpty()) {
            sql.append(" and permiso in (").append(String.join(",", java.util.Collections.nCopies(f.permisos().size(), "?"))).append(")");
            p.addAll(f.permisos());
        }
        if (f.programa() != null) {
            sql.append(" and programa = ?");
            p.add(f.programa());
        }
        if (f.campanaId() != null) {
            sql.append(" and campana_id = ?");
            p.add(f.campanaId());
        }
        if (f.estado() != null) {
            sql.append(" and estado = ?");
            p.add(f.estado());
        }
        sql.append(" order by creado_en desc, id");
        return jdbc.sql(sql.toString()).params(p).query((rs, i) -> leer(rs)).list();
    }

    /** Los revocados cuyo archivo ya debe borrarse. */
    public List<Testimonio> conArchivoPorBorrar(Instant ahora) {
        return jdbc.sql("select " + COLUMNAS + " from crm.testimonio where estado = 'REVOCADO' and archivo_clave is not null"
                + " and borrar_archivo_antes_de <= ?").param(fecha(ahora)).query((rs, i) -> leer(rs)).list();
    }

    /** Reclama el borrado: solo uno de dos que corren a la vez logra vaciar la clave. */
    public boolean soltarArchivo(UUID id, String clave, Instant ahora) {
        return jdbc.sql("update crm.testimonio set archivo_clave = null, archivo_mime = null, archivo_bytes = null, actualizado_en = ?,"
                + " revision = revision + 1 where id = ? and archivo_clave = ?").params(fecha(ahora), id, clave).update() == 1;
    }

    public boolean marcaExiste(UUID marcaId) {
        return jdbc.sql("select count(*) from crm.marca where id = ?").param(marcaId).query(Long.class).single() > 0;
    }

    public Optional<String> nombreDeMarca(UUID marcaId) {
        return jdbc.sql("select nombre from crm.marca where id = ?").param(marcaId).query(String.class).optional();
    }

    public Optional<String> nombreDeCampana(UUID campanaId) {
        return jdbc.sql("select nombre from crm.campana where id = ?").param(campanaId).query(String.class).optional();
    }

    private static Testimonio leer(ResultSet rs) throws SQLException {
        String permiso = rs.getString("permiso");
        Long bytes = rs.getObject("archivo_bytes") == null ? null : rs.getLong("archivo_bytes");
        return new Testimonio(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getObject("campana_id", UUID.class),
                rs.getString("programa"), rs.getObject("asistente_id", UUID.class), rs.getString("conversacion_ref"),
                rs.getString("nombre_publico"), permiso == null ? null : PermisoDeTestimonio.valueOf(permiso),
                rs.getString("permiso_evidencia"), JdbcFechas.instante(rs, "permiso_en"), EstadoDeTestimonio.valueOf(rs.getString("estado")),
                rs.getString("resumen"), rs.getString("archivo_clave"), rs.getString("archivo_mime"), bytes, rs.getString("transcripcion"),
                rs.getString("transcripcion_origen"), JdbcFechas.instante(rs, "creado_en"), JdbcFechas.instante(rs, "actualizado_en"),
                JdbcFechas.instante(rs, "revoca_en"), JdbcFechas.instante(rs, "borrar_archivo_antes_de"), rs.getLong("revision"));
    }

    private static Timestamp fecha(Instant instante) {
        return instante == null ? null : Timestamp.from(instante);
    }
}
