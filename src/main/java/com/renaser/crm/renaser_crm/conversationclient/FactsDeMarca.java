package com.renaser.crm.renaser_crm.conversationclient;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lo que la publicación {@code marca:<id>} suma desde la spec 040: {@code facts.material} (las piezas activas de la biblioteca),
 * {@code facts.material_linea}, {@code facts.agendas} y {@code facts.mensaje_cliente}. Se lee por SQL, como el resto de la
 * publicación: {@code material}, {@code citas} y {@code clientes} no se importan desde aquí.
 *
 * <p><b>Cada campo solo se escribe si hay algo</b>: una marca sin biblioteca, agendas ni mensaje publica exactamente lo de antes y su
 * hash no cambia (FR-49). Nunca lleva claves del almacén, enlaces ni teléfonos.
 *
 * <p>Spec 041: {@code facts.agente} (las instrucciones y los textos vigentes) solo si la marca tiene una versión de instrucciones, y los documentos
 * del segundo cerebro de esas marcas como {@code doc:<id>} ({@link #documentos()}). Una marca sin agente publica exactamente lo de antes.
 */
@Component
public class FactsDeMarca {

    private final JdbcClient jdbc;
    private final JsonContrato c;

    public FactsDeMarca(JdbcClient jdbc, JsonContrato c) {
        this.jdbc = jdbc;
        this.c = c;
    }

    /** Un documento del segundo cerebro ya listo para el feed: {@code doc:<id>}. */
    record Documento(String entidad, ObjectNode contenido) {
    }

    /** Agrega a {@code facts} lo que la marca tenga; sin nada, no toca nada. */
    void completar(UUID marcaId, ObjectNode facts) {
        material(marcaId, facts);
        agendas(marcaId, facts);
        mensajeCliente(marcaId, facts);
        agente(marcaId, facts);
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
                .filter(t -> !t.isBlank()).ifPresent(t -> facts.put("material_linea", t));
    }

    /** Solo las agendas activas con número (las demás no se ofrecen); sin teléfonos ni datos de personas. */
    private void agendas(UUID marcaId, ObjectNode facts) {
        var agendas = jdbc.sql("""
                select id, nombre, frases, cobro_modo, cuenta_id, agente_solo_tras_evento from crm.agenda where marca_id = ? and activa = true and archivada_en is null
                and cuenta_id is not null order by id""").param(marcaId).query((rs, i) -> {
            ObjectNode agenda = facts.objectNode().put("id", rs.getObject("id", UUID.class).toString()).put("nombre", rs.getString("nombre"));
            ArrayNode frases = agenda.putArray("frases");
            java.sql.Array arreglo = rs.getArray("frases");
            if (arreglo != null) for (Object o : (Object[]) arreglo.getArray()) if (o != null) frases.add(o.toString());
            agenda.put("activa", true).put("cuenta_id", rs.getObject("cuenta_id", UUID.class).toString());
            // Spec 041: solo si la agenda dejó el valor por defecto (true); así una agenda ya publicada no cambia su hash.
            if (!rs.getBoolean("agente_solo_tras_evento")) agenda.put("agente_solo_tras_evento", false);
            // El bot habla de PAGO_ANTES y PAGO_DESPUES; sin cobro el campo no se escribe (la agenda publica lo mismo que sin esta opción).
            switch (rs.getString("cobro_modo")) {
                case "PAGAR_ANTES_DE_ELEGIR" -> agenda.put("cobro", "PAGO_ANTES");
                case "RESERVAR_Y_PAGAR" -> agenda.put("cobro", "PAGO_DESPUES");
                default -> { }
            }
            return agenda;
        }).list();
        if (agendas.isEmpty()) return;
        ArrayNode lista = facts.putArray("agendas");
        agendas.forEach(lista::add);
    }

    private void mensajeCliente(UUID marcaId, ObjectNode facts) {
        jdbc.sql("select mensaje_cliente from crm.marca where id = ?").param(marcaId).query(String.class).optional()
                .filter(m -> !m.isBlank()).ifPresent(m -> facts.put("mensaje_cliente", m));
    }

    /** {@code facts.agente = {version, instrucciones, textos}} solo si la marca tiene una versión vigente; sin ella no se escribe nada. */
    private void agente(UUID marcaId, ObjectNode facts) {
        jdbc.sql("""
                select v.version, v.instrucciones, v.textos from crm.marca m join crm.marca_agente_version v
                on v.marca_id = m.id and v.version = m.agente_version where m.id = ?""").param(marcaId).query((rs, i) -> {
            ObjectNode agente = facts.putObject("agente").put("version", rs.getInt("version")).put("instrucciones", rs.getString("instrucciones"));
            ObjectNode textos = agente.putObject("textos");
            var guardados = c.json.readTree(rs.getString("textos"));
            for (String clave : new String[] {"es_asistente", "pase_humano", "sin_dato", "captura_recibida", "respaldo"}) {
                textos.put(clave, guardados.path(clave).asString(""));
            }
            return Boolean.TRUE;
        }).optional();
    }

    /**
     * Los documentos activos del segundo cerebro de las marcas con agente, uno por publicación {@code doc:<id>} (tipo {@code DOCUMENTO}, sin
     * caducidad). Editar uno sube su {@code doc_revision} y cambia solo su hash. Sin agente en la marca no se publica ninguno: así un bot que aún
     * no conoce el tipo no recibe nada nuevo. Nunca lleva secretos, teléfonos ni enlaces firmados.
     */
    List<Documento> documentos() {
        return jdbc.sql("""
                select d.id, d.marca_id, d.tipo, d.titulo, d.texto, d.palabras, d.siempre, d.revision from crm.conocimiento_doc d
                join crm.marca m on m.id = d.marca_id where d.activo = true and m.agente_version is not null and m.archivada_en is null
                order by d.id""").query((rs, i) -> {
            UUID id = rs.getObject("id", UUID.class);
            ObjectNode contenido = c.json.createObjectNode().put("type", "DOCUMENTO");
            ArrayNode palabras = contenido.putArray("palabras");
            java.sql.Array arreglo = rs.getArray("palabras");
            if (arreglo != null) for (Object o : (Object[]) arreglo.getArray()) if (o != null) palabras.add(o.toString());
            contenido.put("respuesta", rs.getString("texto"));
            contenido.putObject("facts").put("doc_id", id.toString()).put("marca_id", rs.getObject("marca_id", UUID.class).toString())
                    .put("tipo", rs.getString("tipo")).put("titulo", rs.getString("titulo")).put("siempre", rs.getBoolean("siempre"))
                    .put("doc_revision", rs.getInt("revision"));
            return new Documento("doc:" + id, contenido);
        }).list();
    }
}
