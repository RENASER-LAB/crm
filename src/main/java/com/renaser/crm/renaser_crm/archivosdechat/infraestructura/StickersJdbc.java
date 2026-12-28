package com.renaser.crm.renaser_crm.archivosdechat.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.Sticker;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code crm.sticker} por SQL (spec 055). Sin huella, un sticker ya se está borrando: no se encuentra ni se recupera. */
@Repository
public class StickersJdbc {

    private static final String COLUMNAS = "id, huella, clave, bytes, animado, guardado_en, quitado_en";

    private final JdbcClient jdbc;

    public StickersJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Los del equipo, el último guardado primero. */
    public List<Sticker> todos() {
        return jdbc.sql("select " + COLUMNAS + " from crm.sticker where quitado_en is null order by guardado_en desc, id desc")
                .query((rs, i) -> leer(rs)).list();
    }

    /** Dentro de una transacción: quien quiera sumar otro espera aquí a que termine el que ya lo está haciendo, y cuenta con el suyo. */
    public void enFila() {
        jdbc.sql("select id from crm.sticker where quitado_en is null order by id for update").query(UUID.class).list();
    }

    public long cuantos() {
        return jdbc.sql("select count(*) from crm.sticker where quitado_en is null").query(Long.class).single();
    }

    /** También uno recién quitado. */
    public Optional<Sticker> buscar(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.sticker where id = ? and huella is not null").param(id).query((rs, i) -> leer(rs)).optional();
    }

    public Optional<Sticker> porHuella(String huella) {
        return jdbc.sql("select " + COLUMNAS + " from crm.sticker where huella = ?").param(huella).query((rs, i) -> leer(rs)).optional();
    }

    public void insertar(Sticker s) {
        jdbc.sql("insert into crm.sticker (" + COLUMNAS + ") values (?, ?, ?, ?, ?, ?, ?)")
                .params(s.id(), s.huella(), s.clave(), s.bytes(), s.animado(), Timestamp.from(s.guardadoEn()), null).update();
    }

    public void quitar(UUID id, Instant ahora) {
        jdbc.sql("update crm.sticker set quitado_en = ? where id = ? and quitado_en is null").params(Timestamp.from(ahora), id).update();
    }

    /** Falso si ya se está borrando. */
    public boolean recuperar(UUID id, Instant guardadoEn) {
        return jdbc.sql("update crm.sticker set quitado_en = null, guardado_en = ? where id = ? and huella is not null")
                .params(Timestamp.from(guardadoEn), id).update() == 1;
    }

    /** Los que se quitaron antes de esa hora dejan de poder recuperarse. */
    public List<Sticker> porBorrar(Instant antesDe, int tope) {
        jdbc.sql("update crm.sticker set huella = null where quitado_en < ?").param(Timestamp.from(antesDe)).update();
        return jdbc.sql("select " + COLUMNAS + " from crm.sticker where huella is null limit ?").param(tope).query((rs, i) -> leer(rs)).list();
    }

    public void borrar(UUID id) {
        jdbc.sql("delete from crm.sticker where id = ? and huella is null").param(id).update();
    }

    private static Sticker leer(ResultSet rs) throws SQLException {
        return new Sticker(rs.getObject("id", UUID.class), rs.getString("huella"), rs.getString("clave"), rs.getLong("bytes"), rs.getBoolean("animado"),
                instante(rs, "guardado_en"), instante(rs, "quitado_en"));
    }
}
