package com.renaser.crm.renaser_crm.agente.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.agente.aplicacion.RepositorioDeDocumentos;
import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro;
import com.renaser.crm.renaser_crm.agente.dominio.VersionDeDocumento;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL de {@code conocimiento_doc} (V72). Sin reglas de negocio. */
@Repository
public class DocumentosJdbc implements RepositorioDeDocumentos {

    private static final String COLUMNAS = "id, marca_id, tipo, titulo, texto, palabras, siempre, activo, revision, creada_en, actualizada_en";

    private final JdbcClient jdbc;

    public DocumentosJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static List<String> palabras(ResultSet rs) throws SQLException {
        List<String> palabras = new ArrayList<>();
        Array arreglo = rs.getArray("palabras");
        if (arreglo != null) for (Object o : (Object[]) arreglo.getArray()) if (o != null) palabras.add(o.toString());
        return palabras;
    }

    private static VersionDeDocumento version(ResultSet rs, int n) throws SQLException {
        int restaurada = rs.getInt("restaurada_de");
        Integer restauradaDe = rs.wasNull() ? null : restaurada;
        return new VersionDeDocumento(rs.getObject("id", UUID.class), rs.getObject("doc_id", UUID.class), rs.getInt("version"), rs.getString("titulo"),
                rs.getString("texto"), palabras(rs), rs.getBoolean("siempre"), rs.getBoolean("activo"), restauradaDe, rs.getString("creada_por"),
                instante(rs, "creada_en"));
    }

    private static DocumentoDelCerebro doc(ResultSet rs, int n) throws SQLException {
        List<String> palabras = palabras(rs);
        return new DocumentoDelCerebro(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class),
                DocumentoDelCerebro.Tipo.valueOf(rs.getString("tipo")), rs.getString("titulo"), rs.getString("texto"), palabras,
                rs.getBoolean("siempre"), rs.getBoolean("activo"), rs.getInt("revision"), instante(rs, "creada_en"),
                instante(rs, "actualizada_en"));
    }

    @Override
    public List<DocumentoDelCerebro> deLaMarca(UUID marcaId, DocumentoDelCerebro.Tipo tipo, Boolean activo) {
        StringBuilder sql = new StringBuilder("select " + COLUMNAS + " from crm.conocimiento_doc where marca_id = :marca");
        if (tipo != null) sql.append(" and tipo = :tipo");
        if (activo != null) sql.append(" and activo = :activo");
        sql.append(" order by lower(titulo), id");
        var consulta = jdbc.sql(sql.toString()).param("marca", marcaId);
        if (tipo != null) consulta = consulta.param("tipo", tipo.name());
        if (activo != null) consulta = consulta.param("activo", activo);
        return consulta.query(DocumentosJdbc::doc).list();
    }

    @Override
    public Optional<DocumentoDelCerebro> documento(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.conocimiento_doc where id = ?").param(id).query(DocumentosJdbc::doc).optional();
    }

    @Override
    public long activos(UUID marcaId) {
        return jdbc.sql("select count(*) from crm.conocimiento_doc where marca_id = ? and activo = true").param(marcaId)
                .query(Long.class).single();
    }

    @Override
    public void insertar(DocumentoDelCerebro d) {
        jdbc.sql("insert into crm.conocimiento_doc (" + COLUMNAS + ") values (?,?,?,?,?,?,?,?,?,?,?)")
                .params(d.id(), d.marcaId(), d.tipo().name(), d.titulo(), d.texto(), d.palabras().toArray(String[]::new), d.siempre(),
                        d.activo(), d.revision(), Timestamp.from(d.creadaEn()), Timestamp.from(d.actualizadaEn()))
                .update();
    }

    @Override
    public void actualizar(DocumentoDelCerebro d) {
        jdbc.sql("update crm.conocimiento_doc set tipo = ?, titulo = ?, texto = ?, palabras = ?, siempre = ?, activo = ?, revision = ?,"
                + " actualizada_en = ? where id = ?")
                .params(d.tipo().name(), d.titulo(), d.texto(), d.palabras().toArray(String[]::new), d.siempre(), d.activo(), d.revision(),
                        Timestamp.from(d.actualizadaEn()), d.id())
                .update();
    }

    private static final String COLUMNAS_VERSION = "id, doc_id, version, titulo, texto, palabras, siempre, activo, restaurada_de, creada_por, creada_en";

    @Override
    public List<VersionDeDocumento> versiones(UUID docId) {
        return jdbc.sql("select " + COLUMNAS_VERSION + " from crm.conocimiento_doc_version where doc_id = ? order by version desc").param(docId)
                .query(DocumentosJdbc::version).list();
    }

    @Override
    public Optional<VersionDeDocumento> version(UUID docId, int version) {
        return jdbc.sql("select " + COLUMNAS_VERSION + " from crm.conocimiento_doc_version where doc_id = ? and version = ?").params(docId, version)
                .query(DocumentosJdbc::version).optional();
    }

    @Override
    public void insertarVersion(VersionDeDocumento v) {
        jdbc.sql("insert into crm.conocimiento_doc_version (" + COLUMNAS_VERSION + ") values (?,?,?,?,?,?,?,?,?,?,?)")
                .params(v.id(), v.docId(), v.version(), v.titulo(), v.texto(), v.palabras().toArray(String[]::new), v.siempre(), v.activo(),
                        v.restauradaDe(), v.creadaPor(), Timestamp.from(v.creadaEn()))
                .update();
    }
}
