package com.renaser.crm.renaser_crm.archivosdechat.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code crm.chat_archivo} por SQL (spec 053). Cada cambio de estado es una sola sentencia con su condición: dos a la vez no pasan las dos. */
@Repository
public class ArchivosDeChatJdbc {

    private static final String COLUMNAS = """
            id, conversacion_id, clave, clase, nota_de_voz, nombre, mime, bytes, ancho, alto, segundos, estado, envio_clave, enlace_vence,
            enviado_en, creado_en, sticker_id""";

    private final JdbcClient jdbc;

    public ArchivosDeChatJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ArchivoDeChat> buscar(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.chat_archivo where id = ?").param(id).query((rs, i) -> leer(rs)).optional();
    }

    public List<ArchivoDeChat> buscar(Collection<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("select " + COLUMNAS + " from crm.chat_archivo where id in (:ids)").param("ids", ids).query((rs, i) -> leer(rs)).list();
    }

    public void insertar(ArchivoDeChat a) {
        jdbc.sql("insert into crm.chat_archivo (" + COLUMNAS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(a.id(), a.conversacionId(), a.clave(), a.clase(), a.notaDeVoz(), a.nombre(), a.mime(), a.bytes(), a.ancho(), a.alto(),
                        a.segundos(), a.estado(), a.envioClave(), fecha(a.enlaceVence()), fecha(a.enviadoEn()), fecha(a.creadoEn()), a.stickerId())
                .update();
    }

    /** De SUBIENDO a LISTO. Falso si mientras tanto se canceló. */
    public boolean listo(UUID id, Integer ancho, Integer alto) {
        return jdbc.sql("""
                update crm.chat_archivo set estado = 'LISTO', ancho = coalesce(cast(? as integer), ancho), alto = coalesce(cast(? as integer), alto)
                where id = ? and estado = 'SUBIENDO'""").params(ancho, alto, id).update() == 1;
    }

    /** Ata el archivo a este envío. Falso si otro pedido lo cambió primero. */
    public boolean atar(ArchivoDeChat antes, String clave, Instant vence, Instant ahora) {
        return jdbc.sql("""
                update crm.chat_archivo set envio_clave = ?, enlace_vence = ?, enviado_en = coalesce(enviado_en, ?)
                where id = ? and estado = 'LISTO' and coalesce(envio_clave, '') = ?""")
                .params(clave, fecha(vence), fecha(ahora), antes.id(), antes.envioClave() == null ? "" : antes.envioClave()).update() == 1;
    }

    /** El bot no aceptó ese envío: el archivo vuelve a como estaba. */
    public void soltar(ArchivoDeChat antes, String clave) {
        jdbc.sql("update crm.chat_archivo set envio_clave = ?, enlace_vence = ?, enviado_en = ? where id = ? and envio_clave = ?")
                .params(antes.envioClave(), fecha(antes.enlaceVence()), fecha(antes.enviadoEn()), antes.id(), clave).update();
    }

    /** Lo que no se mandó se puede borrar; desde aquí ya no se puede mandar. */
    public boolean porBorrar(UUID id) {
        return jdbc.sql("update crm.chat_archivo set estado = 'BORRANDO' where id = ? and enviado_en is null").param(id).update() == 1;
    }

    public void quitar(UUID id) {
        jdbc.sql("delete from crm.chat_archivo where id = ?").param(id).update();
    }

    /** Subidos o a medio subir y nunca mandados, o cancelados que no se terminaron de borrar. */
    public List<ArchivoDeChat> sinMandar(Instant antesDe, Instant canceladosAntesDe, int tope) {
        return jdbc.sql("select " + COLUMNAS + " from crm.chat_archivo where enviado_en is null"
                        + " and (creado_en < ? or (estado = 'BORRANDO' and creado_en < ?)) order by creado_en limit ?")
                .params(fecha(antesDe), fecha(canceladosAntesDe), tope).query((rs, i) -> leer(rs)).list();
    }

    /** Chats con archivos mandados que toca volver a comprobar, los más atrasados primero. */
    public List<UUID> chatsPorRevisar(Instant antesDe, int tope) {
        return jdbc.sql("""
                select conversacion_id from crm.chat_archivo where enviado_en is not null and (revisado_en is null or revisado_en < ?)
                group by conversacion_id order by min(coalesce(revisado_en, creado_en)) limit ?""")
                .params(fecha(antesDe), tope).query(UUID.class).list();
    }

    public void siguen(Collection<UUID> chats, Instant ahora) {
        if (chats.isEmpty()) return;
        jdbc.sql("update crm.chat_archivo set revisado_en = :ahora, ausente_desde = null where conversacion_id in (:chats)")
                .param("ahora", fecha(ahora)).param("chats", chats).update();
    }

    public void faltan(Collection<UUID> chats, Instant ahora) {
        if (chats.isEmpty()) return;
        jdbc.sql("""
                update crm.chat_archivo set revisado_en = :ahora, ausente_desde = coalesce(ausente_desde, :ahora)
                where conversacion_id in (:chats)""").param("ahora", fecha(ahora)).param("chats", chats).update();
    }

    /** De chats que ya no existían en una comprobación anterior y siguen sin existir en la última. */
    public List<ArchivoDeChat> deChatsBorrados(Instant ausentesDesdeAntesDe, int tope) {
        return jdbc.sql("select " + COLUMNAS
                        + " from crm.chat_archivo where ausente_desde < ? and revisado_en > ausente_desde order by creado_en limit ?")
                .params(fecha(ausentesDesdeAntesDe), tope).query((rs, i) -> leer(rs)).list();
    }

    private static Timestamp fecha(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static Integer entero(ResultSet rs, String columna) throws SQLException {
        int n = rs.getInt(columna);
        return rs.wasNull() ? null : n;
    }

    private static ArchivoDeChat leer(ResultSet rs) throws SQLException {
        return new ArchivoDeChat(rs.getObject("id", UUID.class), rs.getObject("conversacion_id", UUID.class), rs.getString("clave"),
                rs.getString("clase"), rs.getBoolean("nota_de_voz"), rs.getString("nombre"), rs.getString("mime"), rs.getLong("bytes"),
                entero(rs, "ancho"), entero(rs, "alto"), entero(rs, "segundos"), rs.getString("estado"), rs.getString("envio_clave"),
                instante(rs, "enlace_vence"), instante(rs, "enviado_en"), instante(rs, "creado_en"), rs.getObject("sticker_id", UUID.class));
    }
}
