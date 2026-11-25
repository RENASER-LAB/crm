package com.renaser.crm.renaser_crm.conversationclient;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lo que la publicación {@code marca:<id>} suma desde la spec 040: {@code facts.material} (las piezas activas de la biblioteca),
 * {@code facts.texto_envio_material}, {@code facts.agendas} y {@code facts.mensaje_cliente}. Se lee por SQL, como el resto de la
 * publicación: {@code material}, {@code citas} y {@code clientes} no se importan desde aquí.
 *
 * <p><b>Cada campo solo se escribe si hay algo</b>: una marca sin biblioteca, agendas ni mensaje publica exactamente lo de antes y su
 * hash no cambia (FR-49). Nunca lleva claves del almacén, enlaces ni teléfonos.
 */
@Component
public class FactsDeMarca {

    private final JdbcClient jdbc;

    public FactsDeMarca(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Agrega a {@code facts} lo que la marca tenga; sin nada, no toca nada. */
    void completar(UUID marcaId, ObjectNode facts) {
        material(marcaId, facts);
    }

    private void material(UUID marcaId, ObjectNode facts) {
        var piezas = jdbc.sql("""
                select id, tipo, nombre, descripcion, palabras, archivo_mime, archivo_bytes from crm.material
                where marca_id = ? and activo = true order by id""").param(marcaId).query((rs, i) -> {
            ObjectNode pieza = facts.objectNode().put("id", rs.getObject("id", UUID.class).toString()).put("tipo", rs.getString("tipo"))
                    .put("nombre", rs.getString("nombre"));
            String descripcion = rs.getString("descripcion");
            if (descripcion == null) pieza.putNull("descripcion"); else pieza.put("descripcion", descripcion);
            ArrayNode palabras = pieza.putArray("palabras");
            java.sql.Array arreglo = rs.getArray("palabras");
            if (arreglo != null) for (Object o : (Object[]) arreglo.getArray()) if (o != null) palabras.add(o.toString());
            String mime = rs.getString("archivo_mime");
            if (mime == null) pieza.putNull("mime"); else pieza.put("mime", mime);
            long bytes = rs.getLong("archivo_bytes");
            if (rs.wasNull()) pieza.putNull("bytes"); else pieza.put("bytes", bytes);
            return pieza;
        }).list();
        if (piezas.isEmpty()) return;
        ArrayNode lista = facts.putArray("material");
        piezas.forEach(lista::add);
        jdbc.sql("select texto_envio from crm.biblioteca_ajuste where marca_id = ?").param(marcaId).query(String.class).optional()
                .filter(t -> !t.isBlank()).ifPresent(t -> facts.put("texto_envio_material", t));
    }
}
