package com.renaser.crm.renaser_crm.leccion.infraestructura;

import com.renaser.crm.renaser_crm.leccion.dominio.Leccion;
import com.renaser.crm.renaser_crm.leccion.dominio.TipoDeLeccion;
import com.renaser.crm.renaser_crm.shared.JdbcFechas;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code crm.leccion} y {@code crm.leccion_pendiente} por SQL (spec 044, G5). Las listas son {@code text ARRAY}. */
@Repository
public class LeccionesJdbc {

    private static final String COLUMNAS = """
            id, campana_id, orden, dias_despues, hora, tipo, titulo, redacciones, pregunta, material_id, plantilla_respaldo, activa,
            creada_en, revision""";

    public record CampanaRef(UUID id, UUID marcaId, boolean leccionesActivas) {
    }

    /** El archivo de una pieza de la biblioteca. */
    public record Pieza(String tipo, String archivoClave, String archivoNombre, String archivoMime) {
    }

    private final JdbcClient jdbc;

    public LeccionesJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Leccion> listar(UUID campanaId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.leccion where campana_id = ? order by orden").param(campanaId)
                .query((rs, i) -> leer(rs)).list();
    }

    public Optional<Leccion> buscar(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.leccion where id = ?").param(id).query((rs, i) -> leer(rs)).optional();
    }

    public Optional<Leccion> buscarPorOrden(UUID campanaId, int orden) {
        return jdbc.sql("select " + COLUMNAS + " from crm.leccion where campana_id = ? and orden = ?").params(campanaId, orden)
                .query((rs, i) -> leer(rs)).optional();
    }

    public void insertar(Leccion l) {
        jdbc.sql("insert into crm.leccion (" + COLUMNAS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(l.id(), l.campanaId(), l.orden(), l.diasDespues(), Time.valueOf(l.hora()), l.tipo().name(), l.titulo(),
                        l.redacciones().toArray(String[]::new), l.pregunta(), l.materialId(), l.plantillaRespaldo(), l.activa(),
                        Timestamp.from(l.creadaEn()), l.revision())
                .update();
    }

    public boolean actualizar(Leccion l, long revisionVista) {
        return jdbc.sql("""
                update crm.leccion set orden = ?, dias_despues = ?, hora = ?, tipo = ?, titulo = ?, redacciones = ?, pregunta = ?,
                material_id = ?, plantilla_respaldo = ?, activa = ?, revision = ? where id = ? and revision = ?""")
                .params(l.orden(), l.diasDespues(), Time.valueOf(l.hora()), l.tipo().name(), l.titulo(), l.redacciones().toArray(String[]::new),
                        l.pregunta(), l.materialId(), l.plantillaRespaldo(), l.activa(), l.revision(), l.id(), revisionVista)
                .update() == 1;
    }

    public void borrar(UUID id) {
        jdbc.sql("delete from crm.leccion_pendiente where leccion_id = ?").param(id).update();
        jdbc.sql("delete from crm.leccion where id = ?").param(id).update();
    }

    public Optional<CampanaRef> campana(UUID id) {
        return jdbc.sql("select c.id, e.marca_id, c.lecciones_activas from crm.campana c join crm.evento e on e.id = c.evento_id where c.id = ?")
                .param(id).query((rs, i) -> new CampanaRef(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getBoolean(3))).optional();
    }

    public void fijarActivas(UUID campanaId, boolean activas) {
        jdbc.sql("update crm.campana set lecciones_activas = ? where id = ?").params(activas, campanaId).update();
    }

    /** La pieza si es de esa marca y está activa. */
    public Optional<Pieza> pieza(UUID materialId, UUID marcaId) {
        return jdbc.sql("select tipo, archivo_clave, archivo_nombre, archivo_mime from crm.material where id = ? and marca_id = ? and activo = true")
                .params(materialId, marcaId)
                .query((rs, i) -> new Pieza(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4))).optional();
    }

    /** La pieza por su id, sin comprobar la marca: ya se comprobó al crear la lección. */
    public Optional<Pieza> piezaPorId(UUID materialId) {
        return jdbc.sql("select tipo, archivo_clave, archivo_nombre, archivo_mime from crm.material where id = ? and archivo_clave is not null")
                .param(materialId).query((rs, i) -> new Pieza(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4))).optional();
    }

    /** Las inscripciones de esa persona (puede estar en varios eventos). */
    public List<UUID> asistentesDe(String telefonoE164) {
        return jdbc.sql("select id from crm.asistente where telefono_normalizado = ?").param(telefonoE164).query(UUID.class).list();
    }

    // ------------------------------------------------------------------ pendientes (lecciones de audio que esperan respuesta)

    /** @return si es nueva: dos avisos del mismo envío no dejan dos filas. */
    public boolean dejarPendiente(UUID asistenteId, UUID leccionId, Instant desde) {
        return jdbc.sql("""
                insert into crm.leccion_pendiente (asistente_id, leccion_id, desde) select ?, ?, ?
                where not exists (select 1 from crm.leccion_pendiente where asistente_id = ? and leccion_id = ?)""")
                .params(asistenteId, leccionId, Timestamp.from(desde), asistenteId, leccionId).update() == 1;
    }

    /** Las que esperan a esta persona, en orden de lección, bloqueadas mientras se entregan. */
    public List<Leccion> pendientesDe(UUID asistenteId) {
        return jdbc.sql("select " + prefijado("l") + """
                 from crm.leccion l join crm.leccion_pendiente p on p.leccion_id = l.id
                 where p.asistente_id = ? and p.entregada_en is null order by l.orden for update""")
                .param(asistenteId).query((rs, i) -> leer(rs)).list();
    }

    public void marcarEntregada(UUID asistenteId, UUID leccionId, Instant cuando) {
        jdbc.sql("update crm.leccion_pendiente set entregada_en = ? where asistente_id = ? and leccion_id = ? and entregada_en is null")
                .params(Timestamp.from(cuando), asistenteId, leccionId).update();
    }

    private static String prefijado(String alias) {
        List<String> columnas = new ArrayList<>();
        for (String c : COLUMNAS.split(",")) {
            columnas.add(alias + "." + c.strip());
        }
        return String.join(", ", columnas) + " ";
    }

    private static Leccion leer(ResultSet rs) throws SQLException {
        return new Leccion(rs.getObject("id", UUID.class), rs.getObject("campana_id", UUID.class), rs.getInt("orden"),
                rs.getInt("dias_despues"), rs.getTime("hora").toLocalTime(), TipoDeLeccion.valueOf(rs.getString("tipo")),
                rs.getString("titulo"), lista(rs.getArray("redacciones")), rs.getString("pregunta"),
                rs.getObject("material_id", UUID.class), rs.getString("plantilla_respaldo"), rs.getBoolean("activa"),
                JdbcFechas.instante(rs, "creada_en"), rs.getLong("revision"));
    }

    private static List<String> lista(Array arreglo) throws SQLException {
        List<String> lista = new ArrayList<>();
        for (Object v : (Object[]) arreglo.getArray()) {
            if (v != null) {
                lista.add(v.toString());
            }
        }
        return lista;
    }
}
