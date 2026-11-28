package com.renaser.crm.renaser_crm.material.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.material.aplicacion.RepositorioDeMaterial;
import com.renaser.crm.renaser_crm.material.dominio.Material;
import com.renaser.crm.renaser_crm.material.dominio.TipoDeMaterial;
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

/** SQL de {@code material} y {@code biblioteca_ajuste} (V70). Sin reglas de negocio. */
@Repository
public class MaterialJdbc implements RepositorioDeMaterial {

    private static final String COLUMNAS = "id, marca_id, tipo, nombre, descripcion, palabras, archivo_clave, archivo_nombre, archivo_mime,"
            + " archivo_bytes, enlace_url, activo, creada_en, actualizada_en";

    private final JdbcClient jdbc;

    public MaterialJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Material material(ResultSet rs, int n) throws SQLException {
        String clave = rs.getString("archivo_clave");
        Material.Archivo archivo = clave == null ? null
                : new Material.Archivo(clave, rs.getString("archivo_nombre"), rs.getString("archivo_mime"), rs.getLong("archivo_bytes"));
        return new Material(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class),
                TipoDeMaterial.valueOf(rs.getString("tipo")), rs.getString("nombre"), rs.getString("descripcion"),
                palabras(rs.getArray("palabras")), archivo, rs.getString("enlace_url"), rs.getBoolean("activo"),
                instante(rs, "creada_en"), instante(rs, "actualizada_en"));
    }

    private static List<String> palabras(Array arreglo) throws SQLException {
        List<String> lista = new ArrayList<>();
        if (arreglo != null) {
            for (Object o : (Object[]) arreglo.getArray()) if (o != null) lista.add(o.toString());
        }
        return lista;
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    @Override
    public List<Material> deLaMarca(UUID marcaId, TipoDeMaterial tipo, Boolean activo) {
        StringBuilder sql = new StringBuilder("select " + COLUMNAS + " from crm.material where marca_id = :marca");
        if (tipo != null) sql.append(" and tipo = :tipo");
        if (activo != null) sql.append(" and activo = :activo");
        sql.append(" order by lower(nombre), id");
        var consulta = jdbc.sql(sql.toString()).param("marca", marcaId);
        if (tipo != null) consulta = consulta.param("tipo", tipo.name());
        if (activo != null) consulta = consulta.param("activo", activo);
        return consulta.query(MaterialJdbc::material).list();
    }

    @Override
    public Optional<Material> material(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.material where id = ?").param(id).query(MaterialJdbc::material).optional();
    }

    @Override
    public void insertar(Material m) {
        jdbc.sql("insert into crm.material (" + COLUMNAS + ") values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
                .params(m.id(), m.marcaId(), m.tipo().name(), m.nombre(), m.descripcion(), m.palabras().toArray(String[]::new),
                        m.archivo() == null ? null : m.archivo().clave(), m.archivo() == null ? null : m.archivo().nombre(),
                        m.archivo() == null ? null : m.archivo().mime(), m.archivo() == null ? null : m.archivo().bytes(),
                        m.enlaceUrl(), m.activo(), ts(m.creadaEn()), ts(m.actualizadaEn()))
                .update();
    }

    @Override
    public void actualizar(Material m) {
        jdbc.sql("update crm.material set nombre = ?, descripcion = ?, palabras = ?, archivo_clave = ?, archivo_nombre = ?,"
                + " archivo_mime = ?, archivo_bytes = ?, enlace_url = ?, actualizada_en = ? where id = ?")
                .params(m.nombre(), m.descripcion(), m.palabras().toArray(String[]::new),
                        m.archivo() == null ? null : m.archivo().clave(), m.archivo() == null ? null : m.archivo().nombre(),
                        m.archivo() == null ? null : m.archivo().mime(), m.archivo() == null ? null : m.archivo().bytes(),
                        m.enlaceUrl(), ts(m.actualizadaEn()), m.id())
                .update();
    }

    @Override
    public void cambiarActivo(UUID id, boolean activo, Instant ahora) {
        jdbc.sql("update crm.material set activo = ?, actualizada_en = ? where id = ?").params(activo, ts(ahora), id).update();
    }

    @Override
    public Optional<Ajustes> ajustes(UUID marcaId) {
        return jdbc.sql("select max_imagen_mb, max_audio_mb, max_video_mb, max_pdf_mb, texto_envio from crm.biblioteca_ajuste"
                + " where marca_id = ?").param(marcaId)
                .query((rs, n) -> new Ajustes(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getString(5))).optional();
    }

    @Override
    public void guardarAjustes(UUID marcaId, Ajustes a, Instant ahora) {
        if (jdbc.sql("update crm.biblioteca_ajuste set max_imagen_mb = ?, max_audio_mb = ?, max_video_mb = ?, max_pdf_mb = ?,"
                + " texto_envio = ?, actualizada_en = ? where marca_id = ?")
                .params(a.maxImagenMb(), a.maxAudioMb(), a.maxVideoMb(), a.maxPdfMb(), a.textoEnvio(), ts(ahora), marcaId)
                .update() == 0) {
            jdbc.sql("insert into crm.biblioteca_ajuste (marca_id, max_imagen_mb, max_audio_mb, max_video_mb, max_pdf_mb, texto_envio,"
                    + " actualizada_en) values (?,?,?,?,?,?,?)")
                    .params(marcaId, a.maxImagenMb(), a.maxAudioMb(), a.maxVideoMb(), a.maxPdfMb(), a.textoEnvio(), ts(ahora)).update();
        }
    }
}
